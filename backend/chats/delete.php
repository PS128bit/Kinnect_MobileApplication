<?php
/*
  POST chats/delete.php — {"id", "at"}: your message becomes "Message deleted" (its text and file are removed).
  Refused after 5 minutes (too_late).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/upload.php';
require_once __DIR__ . '/../lib/chats.php';
require_method('POST');

$me = current_user();
begin_action($me);
[$id] = required('id');
$message = changeable_message($id, $me);
q("UPDATE messages SET deleted = 1, text = '', media = NULL, thumb = NULL, post_id = NULL, updated_at = ? WHERE id = ?",
    [now_ms(), $id]);
delete_upload($message['media']);
delete_upload($message['thumb']);
reply(['message' => message_json($id)]);
