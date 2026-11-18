<?php
/*
  POST friends/request.php — send a friend request to "to".
  If they had already sent you one, you simply become friends. They get a push notification.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/push.php';
require_method('POST');

$me = current_user();
begin_action($me);
[$to] = required('to');
if ($to === $me['id']) fail('cannot_add_yourself');
if (!find_user($to)) fail('user_not_found', 404);

$state = friend_state($me['id'], $to);
if ($state === 'received') {
    require_once __DIR__ . '/../lib/friendship.php';
    make_friends($me['id'], $to);
    reply(['state' => 'friends']);
}
if ($state === 'none') {
    $inserted = q('INSERT IGNORE INTO friend_requests (from_id, to_id, created_at) VALUES (?, ?, ?)',
        [$me['id'], $to, client_time()])->rowCount();
    if ($inserted) {
        notify($to, $me['id'], 'friend_request');
        push_later($to, [
            'type' => 'friend_request', 'fromUid' => $me['id'],
            'title' => display_name($me), 'body' => 'sent you a friend request',
        ]);
    }
    $state = 'sent';
}
reply(['state' => $state]);
