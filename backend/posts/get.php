<?php
/*
  GET posts/get.php?id=… — one post (for the Reaction picker), with its most relevant comment.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/posts.php';
require_once __DIR__ . '/../lib/comments.php';
require_method('GET');

current_user();
[$id] = required('id');
$post = post_json($id);
if ($post === null) fail('post_not_found', 404);
reply(['post' => $post, 'top_comment' => top_comment($id)]);
