<?php
/*
  GET users/search.php?q=…&filter=everyone|friends|requests — people whose name or username starts with q
  (any word of the name). "friends" and "requests" also work with an empty q (the whole list).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('GET');

$me = current_user();
$query = mb_strtolower((string) param('q', ''));
$filter = (string) param('filter', 'everyone');
if (!in_array($filter, ['everyone', 'friends', 'requests'], true)) fail('bad_filter');
if ($query === '' && $filter === 'everyone') reply(['people' => []]);

$like = addcslashes($query, '\\%_');
$where = ['u.id <> ?', "u.username IS NOT NULL", "u.username <> ''"];
$params = [$me['id']];
if ($query !== '') {
    $where[] = '(u.name LIKE ? OR u.name LIKE ? OR u.username LIKE ?)';
    array_push($params, "$like%", "% $like%", "$like%");
}

$join = '';
if ($filter === 'friends') {
    $join = 'JOIN friends f ON f.friend_id = u.id AND f.user_id = ?';
    array_unshift($params, $me['id']);
} elseif ($filter === 'requests') {
    // Requests either way: they asked me, or I asked them
    $where[] = 'u.id IN (SELECT from_id FROM friend_requests WHERE to_id = ? UNION SELECT to_id FROM friend_requests WHERE from_id = ?)';
    array_push($params, $me['id'], $me['id']);
}

$rows = q("SELECT u.* FROM users u $join WHERE " . implode(' AND ', $where) . ' ORDER BY u.name LIMIT 30', $params)
    ->fetchAll();
$mutual = mutual_map($me['id'], array_column($rows, 'id'));

$people = [];
foreach ($rows as $row) $people[] = person_for($me['id'], public_user($row), $mutual[$row['id']] ?? []);
reply(['people' => $people]);
