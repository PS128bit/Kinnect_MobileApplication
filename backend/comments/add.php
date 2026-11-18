<?php
/*
  POST comments/add.php (multipart) — a comment, a reply, or a photo comment.
  Fields: id (UUID from the phone), post_id, text, reply_to? (id of the comment being answered), created_at?,
  action_id?; file: image?
  A reply to a reply goes under the same top comment. Notifications: the person answered gets "reply",
  the post's author gets "comment" (unless they were the one answered).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/upload.php';
require_once __DIR__ . '/../lib/comments.php';
require_method('POST');

$me = current_user();
begin_action($me);
$id = client_id('id');
[$postId] = required('post_id');

$existing = q('SELECT user_id FROM comments WHERE id = ?', [$id])->fetchColumn();
if ($existing !== false) {
    if ($existing !== $me['id']) fail('id_taken', 409);
    reply(['comment' => comment_json($id)]);
}

$author = q('SELECT author_id FROM posts WHERE id = ?', [$postId])->fetchColumn();
if ($author === false) fail('post_not_found', 404);

$text = (string) param('text', '');
$file = uploaded_file('image');
if ($text === '' && !$file) fail('empty_comment');

$parentId = null;
$replyToUser = null;
$replyTo = (string) param('reply_to', '');
if ($replyTo !== '') {
    $answered = q('SELECT id, user_id, parent_id FROM comments WHERE id = ? AND post_id = ?', [$replyTo, $postId])->fetch();
    if (!$answered) fail('comment_not_found', 404);
    $parentId = $answered['parent_id'] ?: $answered['id'];
    $replyToUser = $answered['user_id'];
}

$image = $file ? save_upload($file, 'comments', 'image')['path'] : null;
q('INSERT INTO comments (id, post_id, user_id, parent_id, reply_to_id, text, image, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)',
    [$id, $postId, $me['id'], $parentId, $replyToUser, $text, $image, client_time()]);
q('UPDATE posts SET updated_at = ? WHERE id = ?', [now_ms(), $postId]);

if ($replyToUser !== null) notify($replyToUser, $me['id'], 'reply', $postId);
if ($replyToUser !== $author) notify($author, $me['id'], 'comment', $postId);

reply(['comment' => comment_json($id)], 201);
