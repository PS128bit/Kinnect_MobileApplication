<?php
/*
  POST chats/send.php (JSON or multipart) — a message to "to".
  Fields: id (UUID from the phone), to, type (text | image | video | file | post | system | call), text, post_id?,
  reply_to?, media_name?, created_at?, action_id?; files: media? (photo / video / any file), thumb? (video preview).
  The other person gets a push notification (not for call lines).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/upload.php';
require_once __DIR__ . '/../lib/chats.php';
require_once __DIR__ . '/../lib/push.php';
require_method('POST');

$me = current_user();
begin_action($me);
$id = client_id('id');
[$to] = required('to');
if ($to === $me['id']) fail('cannot_message_yourself');
if (!find_user($to)) fail('user_not_found', 404);

$existing = q('SELECT sender_id FROM messages WHERE id = ?', [$id])->fetchColumn();
if ($existing !== false) {
    if ($existing !== $me['id']) fail('id_taken', 409);
    reply(['message' => message_json($id)]);
}

$type = (string) param('type', 'text');
if (!in_array($type, MESSAGE_TYPES, true)) fail('bad_type');
$text = (string) param('text', '');
$postId = param('post_id') ?: null;
$replyTo = param('reply_to') ?: null;

$media = $thumb = $mediaName = $mediaSize = null;
if (in_array($type, ['image', 'video', 'file'], true)) {
    $file = uploaded_file('media');
    if (!$file) fail('missing_media');
    $saved = save_upload($file, 'chat', $type === 'file' ? 'file' : $type);
    $media = $saved['path'];
    $mediaSize = $saved['size'];
    $mediaName = mb_substr((string) param('media_name', $saved['name']), 0, 255);
    if ($thumbFile = uploaded_file('thumb')) $thumb = save_upload($thumbFile, 'chat', 'image')['path'];
} elseif ($type === 'post') {
    if ($postId === null) fail('missing_post_id');
} elseif ($text === '') {
    fail('empty_message');
}

$chatId = chat_id($me['id'], $to);
ensure_chat($chatId, $me['id'], $to);
$now = now_ms();
q('INSERT INTO messages (id, chat_id, sender_id, type, text, media, thumb, media_name, media_size, post_id, reply_to,
                         created_at, updated_at)
   VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)',
    [$id, $chatId, $me['id'], $type, $text, $media, $thumb, $mediaName, $mediaSize, $postId, $replyTo, client_time(), $now]);
// Sending counts as having read the chat
q('UPDATE chat_members SET last_read = ? WHERE chat_id = ? AND user_id = ?', [$now, $chatId, $me['id']]);

$message = message_json($id);
if ($type !== 'call') {
    push_later($to, [
        'type' => ($type === 'system' && $text === 'screenshot') ? 'screenshot' : 'message',
        'fromUid' => $me['id'],
        'chatId' => $chatId,
        'title' => display_name($me),
        'body' => message_preview(['type' => $type, 'text' => $text, 'media_name' => $mediaName]),
    ]);
}
reply(['message' => $message], 201);
