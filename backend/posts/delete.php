<?php
/*
  POST posts/delete.php — delete your own post "id" with its photos, reactions and comments.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/upload.php';
require_method('POST');

$me = current_user();
begin_action($me);
[$id] = required('id');

$author = q('SELECT author_id FROM posts WHERE id = ?', [$id])->fetchColumn();
if ($author === false) reply(['deleted' => false]);
if ($author !== $me['id']) fail('not_your_post', 403);

$files = array_merge(
    q('SELECT path FROM post_images WHERE post_id = ?', [$id])->fetchAll(PDO::FETCH_COLUMN),
    q('SELECT image FROM comments WHERE post_id = ? AND image IS NOT NULL', [$id])->fetchAll(PDO::FETCH_COLUMN)
);
// Images, reactions and comments go with the post (ON DELETE CASCADE)
q('DELETE FROM posts WHERE id = ?', [$id]);
foreach ($files as $path) delete_upload($path);

reply(['deleted' => true]);
