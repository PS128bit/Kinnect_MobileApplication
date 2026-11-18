<?php
/*
  Shared setup for every endpoint: config, database connection, JSON replies, reading the request,
  the signed-in user (from the X-Auth-Token header) and the "don't run the same action twice" check.
 */

declare(strict_types=1);

header('Content-Type: application/json; charset=utf-8');
error_reporting(E_ALL);
ini_set('display_errors', '0');

$configFile = __DIR__ . '/../config.php';
if (!file_exists($configFile)) {
    http_response_code(500);
    echo json_encode(['ok' => false, 'error' => 'missing_config', 'message' => 'Copy config.sample.php to config.php']);
    exit;
}
$GLOBALS['CONFIG'] = require $configFile;

// PHP warnings become exceptions, and every exception becomes a JSON error instead of an HTML page
set_error_handler(function (int $severity, string $message, string $file, int $line): bool {
    // Errors silenced with @ are ignored
    if (!(error_reporting() & $severity)) return false;
    throw new ErrorException($message, 0, $severity, $file, $line);
});
set_exception_handler(function (Throwable $e): void {
    error_log('[kinnect] ' . $e->getMessage() . ' @ ' . $e->getFile() . ':' . $e->getLine());
    if (!headers_sent()) http_response_code(500);
    echo json_encode(['ok' => false, 'error' => 'server_error', 'message' => $e->getMessage()]);
    exit;
});

require_once __DIR__ . '/users.php';

function config(string $key)
{
    return $GLOBALS['CONFIG'][$key] ?? null;
}

function db(): PDO
{
    static $pdo = null;
    if ($pdo === null) {
        $dsn = sprintf(
            'mysql:host=%s;port=%d;dbname=%s;charset=utf8mb4',
            config('db_host'), (int) config('db_port'), config('db_name')
        );
        $pdo = new PDO($dsn, (string) config('db_user'), (string) config('db_pass'), [
            PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
            PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
            PDO::ATTR_EMULATE_PREPARES => false,
        ]);
    }
    return $pdo;
}

// Runs a query with ? placeholders and returns the statement
function q(string $sql, array $params = []): PDOStatement
{
    $statement = db()->prepare($sql);
    $statement->execute(array_values($params));
    return $statement;
}

// "?, ?, ?" for an IN (...) list
function placeholders(array $items): string
{
    return implode(', ', array_fill(0, max(1, count($items)), '?'));
}

// ---------------------------------------------------------------- replies

// Success: {"ok": true, ...data}. If this request is a queued action, the reply is remembered (see begin_action).
// Work queued with after_reply() (e.g. push notifications) runs once the phone already has its answer.
function reply(array $data = [], int $status = 200): void
{
    $body = json_encode(['ok' => true] + $data, JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE);
    if (!empty($GLOBALS['ACTION_ID'])) {
        q('INSERT IGNORE INTO processed_actions (action_id, user_id, response, created_at) VALUES (?, ?, ?, ?)',
            [$GLOBALS['ACTION_ID'], $GLOBALS['ACTION_USER'], $body, now_ms()]);
    }
    http_response_code($status);
    $later = $GLOBALS['AFTER_REPLY'] ?? [];
    if ($later) {
        // Tell the phone the answer is complete, so it doesn't wait for the work below
        ignore_user_abort(true);
        header('Connection: close');
        header('Content-Length: ' . strlen($body));
    }
    echo $body;
    if ($later) {
        while (ob_get_level() > 0) ob_end_flush();
        flush();
        foreach ($later as $task) {
            try {
                $task();
            } catch (Throwable $e) {
                error_log('[kinnect] after reply: ' . $e->getMessage());
            }
        }
    }
    exit;
}

// Runs $task after the reply has been sent (slow extras like push notifications)
function after_reply(callable $task): void
{
    $GLOBALS['AFTER_REPLY'][] = $task;
}

// Failure: {"ok": false, "error": "code"}. 4xx = the request itself is wrong (the phone won't retry it).
function fail(string $error, int $status = 400, ?string $message = null): void
{
    http_response_code($status);
    $body = ['ok' => false, 'error' => $error];
    if ($message !== null) $body['message'] = $message;
    echo json_encode($body, JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE);
    exit;
}

function require_method(string $method): void
{
    if (($_SERVER['REQUEST_METHOD'] ?? 'GET') !== $method) fail('method_not_allowed', 405);
}

// ---------------------------------------------------------------- reading the request

// JSON body (Volley) or form / multipart fields, plus the query string
function input(): array
{
    static $data = null;
    if ($data !== null) return $data;
    $data = $_POST;
    $type = $_SERVER['CONTENT_TYPE'] ?? '';
    if (stripos($type, 'application/json') !== false) {
        $raw = file_get_contents('php://input');
        if ($raw !== '' && $raw !== false) {
            $json = json_decode($raw, true);
            if (!is_array($json)) fail('bad_json');
            $data = $json + $data;
        }
    }
    $data = $data + $_GET;
    return $data;
}

// One field, trimmed (unless $trim is false, e.g. passwords). Missing → $default.
function param(string $key, $default = null, bool $trim = true)
{
    $value = input()[$key] ?? $default;
    if (is_string($value) && $trim) $value = trim($value);
    return $value;
}

// Fails with "missing_<field>" if any of the fields is empty
function required(string ...$keys): array
{
    $values = [];
    foreach ($keys as $key) {
        $value = param($key);
        if ($value === null || $value === '') fail('missing_' . $key);
        $values[] = $value;
    }
    return $values;
}

function now_ms(): int
{
    return (int) round(microtime(true) * 1000);
}

function uuid4(): string
{
    $bytes = random_bytes(16);
    $bytes[6] = chr((ord($bytes[6]) & 0x0f) | 0x40);
    $bytes[8] = chr((ord($bytes[8]) & 0x3f) | 0x80);
    return vsprintf('%s%s-%s-%s-%s-%s%s%s', str_split(bin2hex($bytes), 4));
}

function is_uuid($value): bool
{
    return is_string($value) && preg_match('/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i', $value) === 1;
}

// An id sent by the phone (new post, comment, message...). Must be a UUID.
function client_id(string $key = 'id'): string
{
    $id = strtolower((string) param($key, ''));
    if (!is_uuid($id)) fail('bad_' . $key);
    return $id;
}

// When the phone says something happened (it may have been queued offline). Never in the future.
function client_time(string $key = 'created_at'): int
{
    $now = now_ms();
    $time = (int) param($key, 0);
    if ($time <= 0 || $time > $now) return $now;
    // Anything older than a week is treated as "now" (wrong phone clock)
    if ($now - $time > 7 * 24 * 3600 * 1000) return $now;
    return $time;
}

// ---------------------------------------------------------------- sessions

function auth_token(): ?string
{
    $token = $_SERVER['HTTP_X_AUTH_TOKEN'] ?? null;
    if ($token === null && function_exists('getallheaders')) {
        foreach (getallheaders() as $name => $value) {
            if (strcasecmp($name, 'X-Auth-Token') === 0) $token = $value;
        }
    }
    $token = $token !== null ? trim($token) : '';
    return $token === '' ? null : $token;
}

// Creates a session and returns the token. Only its SHA-256 is stored.
function new_session(string $userId): string
{
    $token = bin2hex(random_bytes(32));
    $now = now_ms();
    q('INSERT INTO sessions (token_hash, user_id, created_at, last_used) VALUES (?, ?, ?, ?)',
        [hash('sha256', $token), $userId, $now, $now]);
    return $token;
}

// The signed-in user's row, or a 401 reply
function current_user(): array
{
    static $user = null;
    if ($user !== null) return $user;
    $token = auth_token();
    if ($token === null) fail('not_signed_in', 401);
    $hash = hash('sha256', $token);
    $row = q('SELECT u.* FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.token_hash = ? AND s.revoked = 0',
        [$hash])->fetch();
    if (!$row) fail('session_expired', 401);
    q('UPDATE sessions SET last_used = ? WHERE token_hash = ?', [now_ms(), $hash]);
    $user = $row;
    return $user;
}

// ---------------------------------------------------------------- queued actions (offline sync)

/*
  Every action the phone queues while offline carries a UUID "action_id". The first successful reply is saved
  in processed_actions; if the same action arrives again (the phone never got the reply), that saved reply
  is sent back and nothing runs twice.
 */
function begin_action(array $user): void
{
    $actionId = strtolower((string) param('action_id', ''));
    if ($actionId === '') return;
    if (!is_uuid($actionId)) fail('bad_action_id');
    $saved = q('SELECT response FROM processed_actions WHERE action_id = ? AND user_id = ?', [$actionId, $user['id']])
        ->fetchColumn();
    if ($saved !== false) {
        header('X-Replayed: 1');
        echo $saved;
        exit;
    }
    $GLOBALS['ACTION_ID'] = $actionId;
    $GLOBALS['ACTION_USER'] = $user['id'];
}
