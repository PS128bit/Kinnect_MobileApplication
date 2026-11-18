<?php
/*
  GET stories/close_friends.php — the ids on your Close friends list.
  POST stories/close_friends.php — {"ids": [...]} replaces the list (only your friends are kept).
 */
require_once __DIR__ . '/../lib/bootstrap.php';

$me = current_user();
if (($_SERVER['REQUEST_METHOD'] ?? 'GET') === 'POST') {
    $ids = param('ids', []);
    if (!is_array($ids)) fail('bad_ids');
    $friends = friend_ids($me['id']);
    $ids = array_values(array_intersect(array_unique($ids), $friends));
    $pdo = db();
    $pdo->beginTransaction();
    q('DELETE FROM close_friends WHERE user_id = ?', [$me['id']]);
    foreach ($ids as $id) q('INSERT INTO close_friends (user_id, friend_id) VALUES (?, ?)', [$me['id'], $id]);
    $pdo->commit();
}
reply(['ids' => q('SELECT friend_id FROM close_friends WHERE user_id = ?', [$me['id']])->fetchAll(PDO::FETCH_COLUMN)]);
