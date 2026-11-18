<?php
/*
  POST chats/edit.php — {"id", "text", "at"}: new text for your message. Refused after 5 minutes (too_late).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/chats.php';
require_method('POST');

$me = current_user();
begin_action($me);
[$id, $text] = required('id', 'text');
$message = changeable_message($id, $me);
if ($message['type'] !== 'text') fail('not_allowed', 403);
q('UPDATE messages SET text = ?, edited = 1, updated_at = ? WHERE id = ?', [$text, now_ms(), $id]);
reply(['message' => message_json($id)]);
