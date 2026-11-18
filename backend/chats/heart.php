<?php
/*
  POST chats/heart.php — {"id", "heart": true | false}: the heart reaction on a message in one of your chats.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/chats.php';
require_method('POST');

$me = current_user();
begin_action($me);
[$id] = required('id');
$heart = filter_var(param('heart', true), FILTER_VALIDATE_BOOLEAN);
$chatId = q('SELECT chat_id FROM messages WHERE id = ?', [$id])->fetchColumn();
if ($chatId === false) fail('message_not_found', 404);
if (!in_array($me['id'], explode('_', $chatId), true)) fail('not_allowed', 403);

if ($heart) {
    q('INSERT IGNORE INTO message_hearts (message_id, user_id, created_at) VALUES (?, ?, ?)', [$id, $me['id'], now_ms()]);
} else {
    q('DELETE FROM message_hearts WHERE message_id = ? AND user_id = ?', [$id, $me['id']]);
}
q('UPDATE messages SET updated_at = ? WHERE id = ?', [now_ms(), $id]);
reply(['message' => message_json($id)]);
