<?php
/*
  POST chats/read.php — {"with"}: you've read your chat with them (unread back to 0; they see the seen dot).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/chats.php';
require_method('POST');

$me = current_user();
[$with] = required('with');
$chatId = chat_id($me['id'], $with);
q('UPDATE chat_members SET last_read = ? WHERE chat_id = ? AND user_id = ?', [now_ms(), $chatId, $me['id']]);
reply();
