<?php
/*
  GET chats/list.php — your conversations, newest first: the other person (with online status), the last message,
  how many messages you haven't read, and when they last read the chat.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/chats.php';
require_method('GET');

$me = current_user();
$members = q('SELECT m.chat_id, m.other_id, m.last_read, t.last_read AS their_last_read
                FROM chat_members m LEFT JOIN chat_members t ON t.chat_id = m.chat_id AND t.user_id = m.other_id
               WHERE m.user_id = ?', [$me['id']])->fetchAll();

$chats = [];
foreach ($members as $member) {
    $last = q('SELECT * FROM messages WHERE chat_id = ? ORDER BY created_at DESC LIMIT 1', [$member['chat_id']])->fetch();
    if (!$last) continue;
    $unread = (int) q('SELECT COUNT(*) FROM messages WHERE chat_id = ? AND sender_id <> ? AND created_at > ? AND deleted = 0',
        [$member['chat_id'], $me['id'], (int) $member['last_read']])->fetchColumn();
    $chats[] = [
        'chat_id' => $member['chat_id'],
        'other_id' => $member['other_id'],
        'last_type' => (int) $last['deleted'] === 1 ? 'deleted' : $last['type'],
        'last_text' => (int) $last['deleted'] === 1 ? '' : ($last['type'] === 'file' ? (string) $last['media_name'] : $last['text']),
        'last_sender' => $last['sender_id'],
        'last_time' => (int) $last['created_at'],
        'unread' => $unread,
        'their_last_read' => (int) ($member['their_last_read'] ?? 0),
    ];
}
usort($chats, fn($a, $b) => $b['last_time'] <=> $a['last_time']);

reply(['chats' => $chats, 'people' => array_values(people_by_ids(array_column($members, 'other_id')))]);
