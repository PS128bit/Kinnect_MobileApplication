<?php
/*
  Push notifications with Firebase Cloud Messaging (HTTP v1), sent by the server.
  The server signs a JWT with the Firebase service-account key (keys/fcm_service_account.json, never in git),
  swaps it for an access token (kept for an hour in keys/), then sends a data message to every phone of the user.
  Data messages let the app build the notification itself (and refresh the open screen).
 */

const FCM_SCOPE = 'https://www.googleapis.com/auth/firebase.messaging';
const FCM_TOKEN_URL = 'https://oauth2.googleapis.com/token';

/*
  $data: type (message | screenshot | friend_request | friend_accepted), fromUid, title, body, + extras (chatId, …).
  Never fails the request: problems only go to the PHP error log.
 */
function push_to_user(string $userId, array $data): void
{
    $tokens = q('SELECT token FROM fcm_tokens WHERE user_id = ?', [$userId])->fetchAll(PDO::FETCH_COLUMN);
    if (!$tokens) return;
    $key = fcm_service_account();
    if ($key === null) return;
    $access = fcm_access_token($key);
    if ($access === null) return;

    // FCM data values must all be strings
    $data = array_map(fn($v) => (string) $v, $data);
    $url = 'https://fcm.googleapis.com/v1/projects/' . $key['project_id'] . '/messages:send';
    foreach ($tokens as $token) {
        $message = ['message' => ['token' => $token, 'data' => $data, 'android' => ['priority' => 'high']]];
        [$status, $answer] = http_post($url, json_encode($message), [
            'Authorization: Bearer ' . $access,
            'Content-Type: application/json; charset=UTF-8',
        ]);
        if ($status === 404 || ($status === 400 && strpos($answer, 'INVALID_ARGUMENT') !== false && strpos($answer, 'token') !== false)) {
            // The app was uninstalled or the token changed: forget this phone
            q('DELETE FROM fcm_tokens WHERE token = ?', [$token]);
        } elseif ($status !== 200) {
            error_log("[kinnect] FCM send failed ($status): $answer");
        }
    }
}

// Sends after the reply, so the phone that made the request doesn't wait for Google
function push_later(string $userId, array $data): void
{
    after_reply(function () use ($userId, $data) {
        push_to_user($userId, $data);
    });
}

function fcm_service_account(): ?array
{
    $file = (string) config('fcm_service_account');
    if ($file === '' || !is_file($file)) {
        error_log('[kinnect] No Firebase service-account key at ' . $file . ': push notifications are off');
        return null;
    }
    $key = json_decode((string) file_get_contents($file), true);
    if (!is_array($key) || empty($key['private_key']) || empty($key['client_email']) || empty($key['project_id'])) {
        error_log('[kinnect] Firebase service-account key is not valid');
        return null;
    }
    return $key;
}

// OAuth: a JWT signed with the service account's private key → an access token valid for one hour (cached)
function fcm_access_token(array $key): ?string
{
    $cacheFile = __DIR__ . '/../keys/.fcm_access_token.json';
    if (is_file($cacheFile)) {
        $cached = json_decode((string) file_get_contents($cacheFile), true);
        if (is_array($cached) && ($cached['expires'] ?? 0) > time() + 60) return $cached['token'];
    }

    $now = time();
    $header = base64url(json_encode(['alg' => 'RS256', 'typ' => 'JWT']));
    $claims = base64url(json_encode([
        'iss' => $key['client_email'],
        'scope' => FCM_SCOPE,
        'aud' => FCM_TOKEN_URL,
        'iat' => $now,
        'exp' => $now + 3600,
    ]));
    $unsigned = "$header.$claims";
    $privateKey = openssl_pkey_get_private($key['private_key']);
    if ($privateKey === false || !openssl_sign($unsigned, $signature, $privateKey, OPENSSL_ALGO_SHA256)) {
        error_log('[kinnect] Could not sign the FCM token request (is the openssl extension on?)');
        return null;
    }
    $jwt = $unsigned . '.' . base64url($signature);

    [$status, $answer] = http_post(FCM_TOKEN_URL, http_build_query([
        'grant_type' => 'urn:ietf:params:oauth:grant-type:jwt-bearer',
        'assertion' => $jwt,
    ]), ['Content-Type: application/x-www-form-urlencoded']);
    $json = json_decode($answer, true);
    if ($status !== 200 || empty($json['access_token'])) {
        error_log("[kinnect] FCM access token failed ($status): $answer");
        return null;
    }
    @file_put_contents($cacheFile, json_encode([
        'token' => $json['access_token'],
        'expires' => $now + (int) ($json['expires_in'] ?? 3600),
    ]));
    return $json['access_token'];
}

function base64url(string $bytes): string
{
    return rtrim(strtr(base64_encode($bytes), '+/', '-_'), '=');
}

// POST with curl when available (XAMPP has it), otherwise PHP's own HTTPS streams. Returns [status, body].
function http_post(string $url, string $body, array $headers): array
{
    if (function_exists('curl_init')) {
        $curl = curl_init($url);
        curl_setopt_array($curl, [
            CURLOPT_POST => true,
            CURLOPT_POSTFIELDS => $body,
            CURLOPT_HTTPHEADER => $headers,
            CURLOPT_RETURNTRANSFER => true,
            CURLOPT_TIMEOUT => 15,
        ]);
        $answer = curl_exec($curl);
        $status = (int) curl_getinfo($curl, CURLINFO_HTTP_CODE);
        if ($answer === false) error_log('[kinnect] HTTP error: ' . curl_error($curl));
        curl_close($curl);
        return [$status, (string) $answer];
    }
    $context = stream_context_create(['http' => [
        'method' => 'POST',
        'header' => implode("\r\n", $headers),
        'content' => $body,
        'timeout' => 15,
        'ignore_errors' => true,
    ]]);
    $answer = @file_get_contents($url, false, $context);
    $status = 0;
    foreach ($http_response_header ?? [] as $line) {
        if (preg_match('#^HTTP/\S+\s+(\d{3})#', $line, $m)) $status = (int) $m[1];
    }
    return [$status, (string) $answer];
}
