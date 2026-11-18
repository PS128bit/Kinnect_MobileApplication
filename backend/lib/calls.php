<?php
/*
  Voice / video call signalling and the call log. The audio and video go through Agora; the server only keeps
  who called whom, the status and how long it lasted:
    ringing → accepted → ended        (answered, with a duration)
    ringing → declined                (the person called said no)
    ringing → missed                  (the caller gave up, or nobody answered within RING_TIMEOUT_MS)
  When a call finishes, a line ("voice:ended:151", "video:missed:0") is added to the two people's chat,
  so both see "Voice call · 02:31" / "Missed video call".
 */
require_once __DIR__ . '/chats.php';
require_once __DIR__ . '/push.php';

const RING_TIMEOUT_MS = 45 * 1000;
const FINAL_CALL_STATUSES = ['ended', 'declined', 'missed'];

function call_json(array $row, string $forMe): array
{
    return [
        'id' => $row['id'],
        'caller_id' => $row['caller_id'],
        'callee_id' => $row['callee_id'],
        'other_id' => $row['caller_id'] === $forMe ? $row['callee_id'] : $row['caller_id'],
        'direction' => $row['caller_id'] === $forMe ? 'outgoing' : 'incoming',
        'video' => (int) $row['video'] === 1,
        'status' => $row['status'],
        'created_at' => (int) $row['created_at'],
        'answered_at' => $row['answered_at'] === null ? null : (int) $row['answered_at'],
        'ended_at' => $row['ended_at'] === null ? null : (int) $row['ended_at'],
        'duration' => (int) $row['duration'],
    ];
}

function find_call(string $id): ?array
{
    $row = q('SELECT * FROM calls WHERE id = ?', [$id])->fetch();
    return $row ?: null;
}

// The call must exist and be yours (as caller or callee)
function my_call(string $id, array $me): array
{
    $call = find_call($id);
    if (!$call) fail('call_not_found', 404);
    if ($call['caller_id'] !== $me['id'] && $call['callee_id'] !== $me['id']) fail('not_your_call', 403);
    return $call;
}

/*
  Moves a call to its final status (once): sets the end time and duration, adds the call line to the chat
  and tells the person being called to stop ringing. Returns the updated row.
 */
function finish_call(array $call, string $status): array
{
    if (in_array($call['status'], FINAL_CALL_STATUSES, true)) return $call;
    $now = now_ms();
    $duration = ($status === 'ended' && $call['answered_at'] !== null)
        ? max(0, intdiv($now - (int) $call['answered_at'], 1000)) : 0;
    // Only one request may finish it (both phones may hang up at the same moment)
    $changed = q('UPDATE calls SET status = ?, ended_at = ?, duration = ?, updated_at = ? WHERE id = ? AND status = ?',
        [$status, $now, $duration, $now, $call['id'], $call['status']])->rowCount();
    if (!$changed) return find_call($call['id']);

    // "voice:ended:151" in their chat, from the caller (no push: the call already rang)
    $chatId = chat_id($call['caller_id'], $call['callee_id']);
    ensure_chat($chatId, $call['caller_id'], $call['callee_id']);
    $kind = (int) $call['video'] === 1 ? 'video' : 'voice';
    $logStatus = $status === 'ended' ? 'ended' : 'missed';
    q('INSERT INTO messages (id, chat_id, sender_id, type, text, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)',
        [uuid4(), $chatId, $call['caller_id'], 'call', "$kind:$logStatus:$duration", $now, $now]);

    // The callee's phone may still show the ringing notification
    if ($call['status'] === 'ringing') {
        push_later($call['callee_id'], ['type' => 'call_ended', 'callId' => $call['id'], 'fromUid' => $call['caller_id']]);
    }
    return find_call($call['id']);
}

// Calls nobody answered in time become missed
function expire_ringing_calls(): void
{
    $old = q('SELECT * FROM calls WHERE status = ? AND created_at < ?', ['ringing', now_ms() - RING_TIMEOUT_MS])->fetchAll();
    foreach ($old as $call) finish_call($call, 'missed');
}
