<?php
/*
  GET posts/feed.php?limit=20&before=… — posts by you and your friends, newest first.
  "before" = created_at of the last post you have, for the next page.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/posts.php';
require_method('GET');

$me = current_user();
$limit = max(1, min(50, (int) param('limit', 20)));
$before = (int) param('before', 0);

$authors = array_merge([$me['id']], friend_ids($me['id']));
$params = $authors;
$older = '';
if ($before > 0) {
    $older = 'AND created_at < ?';
    $params[] = $before;
}
$rows = q('SELECT * FROM posts WHERE author_id IN (' . placeholders($authors) . ") $older
           ORDER BY created_at DESC LIMIT " . ($limit + 1), $params)->fetchAll();
$hasMore = count($rows) > $limit;

reply(['posts' => posts_json(array_slice($rows, 0, $limit)), 'has_more' => $hasMore]);
