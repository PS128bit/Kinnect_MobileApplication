<?php
/*
  POST posts/react.php — your reaction to a post: {"post_id", "type": like|love|haha|wow|sad|angry}, or type ""
  to take it back. One reaction per person per post: a new one replaces the old one.
  The author is notified the first time you react.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/posts.php';
require_method('POST');

$me = current_user();
begin_action($me);
[$postId] = required('post_id');
$type = (string) param('type', '');
if ($type !== '' && !in_array($type, REACTION_TYPES, true)) fail('bad_type');

$author = q('SELECT author_id FROM posts WHERE id = ?', [$postId])->fetchColumn();
if ($author === false) fail('post_not_found', 404);

if ($type === '') {
    q('DELETE FROM reactions WHERE post_id = ? AND user_id = ?', [$postId, $me['id']]);
} else {
    $had = q('SELECT 1 FROM reactions WHERE post_id = ? AND user_id = ?', [$postId, $me['id']])->fetchColumn();
    q('INSERT INTO reactions (post_id, user_id, type, created_at) VALUES (?, ?, ?, ?)
       ON DUPLICATE KEY UPDATE type = VALUES(type)', [$postId, $me['id'], $type, client_time()]);
    if (!$had) notify($author, $me['id'], 'reaction', $postId);
}
q('UPDATE posts SET updated_at = ? WHERE id = ?', [now_ms(), $postId]);
reply(['post' => post_json($postId)]);
