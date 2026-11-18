<?php
/*
  POST calls/start.php — {"id" (UUID from the phone, also the Agora channel name), "to", "video": true | false}.
  Saves the call as ringing and sends the person being called an incoming-call push notification.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/calls.php';
require_method('POST');

$me = current_user();
$id = client_id('id');
[$to] = required('to');
if ($to === $me['id']) fail('cannot_call_yourself');
$callee = find_user($to);
if (!$callee) fail('user_not_found', 404);
$video = filter_var(param('video', false), FILTER_VALIDATE_BOOLEAN);

$existing = find_call($id);
if ($existing) {
    if ($existing['caller_id'] !== $me['id']) fail('id_taken', 409);
    reply(['call' => call_json($existing, $me['id']), 'other' => public_user($callee)]);
}

$now = now_ms();
q('INSERT INTO calls (id, caller_id, callee_id, video, status, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)',
    [$id, $me['id'], $to, $video ? 1 : 0, 'ringing', $now, $now]);

push_later($to, [
    'type' => 'call',
    'callId' => $id,
    'fromUid' => $me['id'],
    'video' => $video ? '1' : '0',
    'title' => display_name($me),
    'body' => $video ? 'Incoming video call' : 'Incoming voice call',
]);
reply(['call' => call_json(find_call($id), $me['id']), 'other' => public_user($callee)], 201);
