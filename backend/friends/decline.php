<?php
/*
  POST friends/decline.php — delete the request "from" sent you.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('POST');

$me = current_user();
begin_action($me);
[$from] = required('from');

q('DELETE FROM friend_requests WHERE from_id = ? AND to_id = ?', [$from, $me['id']]);
reply(['state' => friend_state($me['id'], $from)]);
