<?php
/*
  POST friends/cancel.php — take back the request you sent to "to" (its notification goes too).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('POST');

$me = current_user();
begin_action($me);
[$to] = required('to');

q('DELETE FROM friend_requests WHERE from_id = ? AND to_id = ?', [$me['id'], $to]);
q("DELETE FROM notifications WHERE user_id = ? AND from_id = ? AND type = 'friend_request'", [$to, $me['id']]);
reply(['state' => friend_state($me['id'], $to)]);
