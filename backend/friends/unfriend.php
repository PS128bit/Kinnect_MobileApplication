<?php
/*
  POST friends/unfriend.php — stop being friends with "id" (removed on both sides).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('POST');

$me = current_user();
begin_action($me);
[$id] = required('id');

q('DELETE FROM friends WHERE (user_id = ? AND friend_id = ?) OR (user_id = ? AND friend_id = ?)',
    [$me['id'], $id, $id, $me['id']]);
reply(['state' => friend_state($me['id'], $id)]);
