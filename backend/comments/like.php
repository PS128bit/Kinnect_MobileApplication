<?php
/*
  POST comments/like.php — {"comment_id", "like": true | false}. The comment's author is told about a new like.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/comments.php';
require_method('POST');

$me = current_user();
begin_action($me);
[$commentId] = required('comment_id');
$like = filter_var(param('like', true), FILTER_VALIDATE_BOOLEAN);

$comment = q('SELECT user_id, post_id FROM comments WHERE id = ?', [$commentId])->fetch();
if (!$comment) fail('comment_not_found', 404);

if ($like) {
    $added = q('INSERT IGNORE INTO comment_likes (comment_id, user_id, created_at) VALUES (?, ?, ?)',
        [$commentId, $me['id'], client_time()])->rowCount();
    if ($added) notify($comment['user_id'], $me['id'], 'comment_like', $comment['post_id']);
} else {
    q('DELETE FROM comment_likes WHERE comment_id = ? AND user_id = ?', [$commentId, $me['id']]);
}
reply(['comment' => comment_json($commentId)]);
