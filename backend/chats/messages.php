<?php
/*
  GET chats/messages.php?with=<user id>&since=<ms> — messages of your chat with someone.
  Without "since": the newest 300. With "since": only messages sent or changed (edited, deleted, hearted) after it,
  so the open Chat screen can ask every couple of seconds. Also: the other person (online / last seen),
  when they last read the chat (seen dot) and the server time to use as the next "since".
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/chats.php';
require_method('GET');

$me = current_user();
[$with] = required('with');
$other = find_user($with);
if (!$other) fail('user_not_found', 404);
$chatId = chat_id($me['id'], $with);
$since = (int) param('since', 0);
$serverTime = now_ms();

if ($since > 0) {
    $rows = q('SELECT * FROM messages WHERE chat_id = ? AND updated_at > ? ORDER BY created_at ASC', [$chatId, $since])->fetchAll();
} else {
    $rows = array_reverse(q('SELECT * FROM messages WHERE chat_id = ? ORDER BY created_at DESC LIMIT 300', [$chatId])->fetchAll());
}
$theirRead = (int) q('SELECT last_read FROM chat_members WHERE chat_id = ? AND user_id = ?', [$chatId, $with])->fetchColumn();

reply([
    'chat_id' => $chatId,
    'messages' => messages_json($rows),
    'other' => public_user($other),
    'their_last_read' => $theirRead,
    'server_time' => $serverTime,
]);
