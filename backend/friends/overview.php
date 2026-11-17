<?php
/*
  GET friends/overview.php — everything the Friends tab needs in one go:
  received requests (newest first), sent requests, your friends, and people you may know.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('GET');

const MAX_SUGGESTIONS = 10;

$me = current_user();
$myId = $me['id'];

$received = q('SELECT from_id AS id, created_at FROM friend_requests WHERE to_id = ? ORDER BY created_at DESC', [$myId])->fetchAll();
$sent = q('SELECT to_id AS id, created_at FROM friend_requests WHERE from_id = ? ORDER BY created_at DESC', [$myId])->fetchAll();
$friendRows = q('SELECT friend_id AS id, created_at FROM friends WHERE user_id = ?', [$myId])->fetchAll();
$friendIds = array_column($friendRows, 'id');
$receivedIds = array_column($received, 'id');

// Friends of my friends who aren't my friends yet (most mutual friends first)
$exclude = array_merge([$myId], $friendIds, $receivedIds);
$suggestionIds = [];
if ($friendIds) {
    $rows = q(
        'SELECT f.friend_id AS id, COUNT(*) AS mutual FROM friends f JOIN users u ON u.id = f.friend_id
          WHERE f.user_id IN (' . placeholders($friendIds) . ') AND u.username IS NOT NULL AND u.username <> \'\'
            AND f.friend_id NOT IN (' . placeholders($exclude) . ')
          GROUP BY f.friend_id ORDER BY mutual DESC LIMIT ' . MAX_SUGGESTIONS,
        array_merge($friendIds, $exclude)
    )->fetchAll();
    $suggestionIds = array_column($rows, 'id');
}
// Topped up with the newest members
if (count($suggestionIds) < MAX_SUGGESTIONS) {
    $skip = array_merge($exclude, $suggestionIds);
    $newest = q(
        "SELECT id FROM users WHERE username IS NOT NULL AND username <> '' AND id NOT IN (" . placeholders($skip) . ')
          ORDER BY created_at DESC LIMIT ' . (MAX_SUGGESTIONS - count($suggestionIds)),
        $skip
    )->fetchAll(PDO::FETCH_COLUMN);
    $suggestionIds = array_merge($suggestionIds, $newest);
}

$allIds = array_merge($receivedIds, array_column($sent, 'id'), $friendIds, $suggestionIds);
$people = people_by_ids($allIds);
$mutual = mutual_map($myId, $allIds);

$list = function (array $rows, string $state) use ($people, $mutual, $myId): array {
    $out = [];
    foreach ($rows as $row) {
        $id = is_array($row) ? $row['id'] : $row;
        if (!isset($people[$id])) continue;
        $person = person_for($myId, $people[$id], $mutual[$id] ?? [], $state);
        if (is_array($row)) $person['since'] = (int) $row['created_at'];
        $out[] = $person;
    }
    return $out;
};

$suggestions = [];
foreach ($suggestionIds as $id) {
    if (!isset($people[$id])) continue;
    $isSent = in_array($id, array_column($sent, 'id'), true);
    $suggestions[] = person_for($myId, $people[$id], $mutual[$id] ?? [], $isSent ? 'sent' : 'none');
}

$friends = $list($friendRows, 'friends');
usort($friends, fn($a, $b) => strcasecmp($a['name'], $b['name']));

reply([
    'received' => $list($received, 'received'),
    'sent' => $list($sent, 'sent'),
    'friends' => $friends,
    'suggestions' => $suggestions,
]);
