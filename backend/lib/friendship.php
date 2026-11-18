<?php
/*
  Turning a request into a friendship (used by accept, and by request when both people asked each other).
 */

function make_friends(string $me, string $other): void
{
    $pdo = db();
    $pdo->beginTransaction();
    $now = now_ms();
    q('INSERT IGNORE INTO friends (user_id, friend_id, created_at) VALUES (?, ?, ?), (?, ?, ?)',
        [$me, $other, $now, $other, $me, $now]);
    q('DELETE FROM friend_requests WHERE (from_id = ? AND to_id = ?) OR (from_id = ? AND to_id = ?)',
        [$me, $other, $other, $me]);
    $pdo->commit();
    // Tell the person who asked that it was accepted (in the app and with a push notification)
    notify($other, $me, 'friend_accepted');
    require_once __DIR__ . '/push.php';
    $accepter = find_user($me);
    push_later($other, [
        'type' => 'friend_accepted', 'fromUid' => $me,
        'title' => $accepter ? display_name($accepter) : 'Kinnect', 'body' => 'accepted your friend request',
    ]);
}
