<?php
/*
  POST comments/delete.php — {"id"}: your own comment, or any comment on your own post.
  A top comment takes its replies with it.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/upload.php';
require_method('POST');

$me = current_user();
begin_action($me);
[$id] = required('id');

$comment = q('SELECT c.user_id, c.post_id, p.author_id FROM comments c JOIN posts p ON p.id = c.post_id WHERE c.id = ?', [$id])->fetch();
if (!$comment) reply(['deleted' => false]);
if ($comment['user_id'] !== $me['id'] && $comment['author_id'] !== $me['id']) fail('not_allowed', 403);

$gone = q('SELECT id, image FROM comments WHERE id = ? OR parent_id = ?', [$id, $id])->fetchAll();
q('DELETE FROM comments WHERE parent_id = ?', [$id]);
q('DELETE FROM comments WHERE id = ?', [$id]);
foreach ($gone as $row) delete_upload($row['image']);
q('UPDATE posts SET updated_at = ? WHERE id = ?', [now_ms(), $comment['post_id']]);

reply(['deleted' => true, 'ids' => array_column($gone, 'id')]);
