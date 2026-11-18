<?php
/*
  GET comments/list.php?post_id=… — all comments and replies of a post (oldest first), the post itself
  (for the reaction summary) and everyone who wrote or was answered.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/posts.php';
require_once __DIR__ . '/../lib/comments.php';
require_method('GET');

current_user();
[$postId] = required('post_id');
$post = post_json($postId);
if ($post === null) fail('post_not_found', 404);

$rows = q('SELECT * FROM comments WHERE post_id = ? ORDER BY created_at ASC', [$postId])->fetchAll();
$people = people_by_ids(array_merge(array_column($rows, 'user_id'), array_filter(array_column($rows, 'reply_to_id'))));

reply(['post' => $post, 'comments' => comments_json($rows), 'people' => array_values($people)]);
