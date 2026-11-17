<?php
/*
  GET notifications/list.php?limit=30&before=… — your notifications, newest first, each with the person who caused it.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('GET');

$me = current_user();
$limit = max(1, min(100, (int) param('limit', 30)));
$before = (int) param('before', 0);

$params = [$me['id']];
$older = '';
if ($before > 0) {
    $older = 'AND created_at < ?';
    $params[] = $before;
}
// One extra row tells us whether there is a next page
$rows = q("SELECT * FROM notifications WHERE user_id = ? $older ORDER BY created_at DESC LIMIT " . ($limit + 1), $params)
    ->fetchAll();
$hasMore = count($rows) > $limit;
$rows = array_slice($rows, 0, $limit);

$people = people_by_ids(array_column($rows, 'from_id'));
$items = [];
foreach ($rows as $row) {
    $items[] = [
        'id' => $row['id'],
        'type' => $row['type'],
        'from_id' => $row['from_id'],
        'ref_id' => $row['ref_id'],
        'created_at' => (int) $row['created_at'],
        'is_read' => (int) $row['is_read'] === 1,
        'from' => $people[$row['from_id']] ?? null,
    ];
}
$unread = (int) q('SELECT COUNT(*) FROM notifications WHERE user_id = ? AND is_read = 0', [$me['id']])->fetchColumn();

reply(['notifications' => $items, 'has_more' => $hasMore, 'unread' => $unread]);
