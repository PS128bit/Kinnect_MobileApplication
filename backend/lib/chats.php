<?php
/*
  One-to-one chats. chat_id = the two user ids in alphabetical order joined with "_", the same for both people.
  Each person has a chat_members row (when they last read the chat).
 */

const MESSAGE_TYPES = ['text', 'image', 'video', 'file', 'post', 'system', 'call'];
// Your own messages can be edited or deleted for 5 minutes after sending
const CHANGE_WINDOW_MS = 5 * 60 * 1000;

function chat_id(string $a, string $b): string
{
    $ids = [$a, $b];
    sort($ids, SORT_STRING);
    return implode('_', $ids);
}

function ensure_chat(string $chatId, string $me, string $other): void
{
    q('INSERT IGNORE INTO chat_members (chat_id, user_id, other_id) VALUES (?, ?, ?), (?, ?, ?)',
        [$chatId, $me, $other, $chatId, $other, $me]);
}

function messages_json(array $rows): array
{
    if (!$rows) return [];
    $ids = array_column($rows, 'id');
    $hearts = [];
    foreach (q('SELECT message_id, user_id FROM message_hearts WHERE message_id IN (' . placeholders($ids) . ')', $ids)->fetchAll() as $r) {
        $hearts[$r['message_id']][] = $r['user_id'];
    }
    // Shared posts: a small card (author, text, first photo), or null if the post was deleted
    $postIds = array_values(array_unique(array_filter(array_column($rows, 'post_id'))));
    $posts = [];
    if ($postIds) {
        $postRows = q('SELECT p.id, p.text, p.author_id, (SELECT path FROM post_images i WHERE i.post_id = p.id ORDER BY idx LIMIT 1) AS image
                         FROM posts p WHERE p.id IN (' . placeholders($postIds) . ')', $postIds)->fetchAll();
        $authors = people_by_ids(array_column($postRows, 'author_id'));
        foreach ($postRows as $p) {
            $posts[$p['id']] = [
                'id' => $p['id'], 'text' => $p['text'], 'image' => $p['image'],
                'author_id' => $p['author_id'], 'author_name' => $authors[$p['author_id']]['name'] ?? '',
            ];
        }
    }
    $out = [];
    foreach ($rows as $row) {
        $out[] = [
            'id' => $row['id'],
            'chat_id' => $row['chat_id'],
            'sender_id' => $row['sender_id'],
            'type' => $row['type'],
            'text' => $row['text'],
            'media' => $row['media'],
            'thumb' => $row['thumb'],
            'media_name' => $row['media_name'],
            'media_size' => $row['media_size'] === null ? null : (int) $row['media_size'],
            'post_id' => $row['post_id'],
            'post' => $row['post_id'] ? ($posts[$row['post_id']] ?? null) : null,
            'reply_to' => $row['reply_to'],
            'hearts' => $hearts[$row['id']] ?? [],
            'edited' => (int) $row['edited'] === 1,
            'deleted' => (int) $row['deleted'] === 1,
            'created_at' => (int) $row['created_at'],
            'updated_at' => (int) $row['updated_at'],
        ];
    }
    return $out;
}

function message_json(string $id): ?array
{
    $row = q('SELECT * FROM messages WHERE id = ?', [$id])->fetch();
    return $row ? messages_json([$row])[0] : null;
}

// One line for the Chats list and push notifications
function message_preview(array $message): string
{
    if ((int) ($message['deleted'] ?? 0) === 1) return 'Message deleted';
    switch ($message['type']) {
        case 'image': return 'Sent a photo';
        case 'video': return 'Sent a video';
        case 'file': return 'Sent a file: ' . ($message['media_name'] ?? '');
        case 'post': return 'Shared a post';
        case 'system': return $message['text'] === 'screenshot' ? 'Took a screenshot of your chat' : $message['text'];
        default: return (string) $message['text'];
    }
}

// The message must be yours, still there, and less than 5 minutes old at the moment you changed it
function changeable_message(string $id, array $me): array
{
    $message = q('SELECT * FROM messages WHERE id = ?', [$id])->fetch();
    if (!$message) fail('message_not_found', 404);
    if ($message['sender_id'] !== $me['id']) fail('not_your_message', 403);
    if ((int) $message['deleted'] === 1) fail('message_deleted', 409);
    if (in_array($message['type'], ['system', 'call'], true)) fail('not_allowed', 403);
    // "at" = when you edited / deleted it on the phone (it may have waited offline); never later than now
    $at = client_time('at');
    if ($at - (int) $message['created_at'] > CHANGE_WINDOW_MS) fail('too_late', 403);
    return $message;
}
