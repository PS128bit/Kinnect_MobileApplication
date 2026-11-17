<?php
/*
  POST friends/accept.php — confirm the request "from" sent you.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/friendship.php';
require_method('POST');

$me = current_user();
begin_action($me);
[$from] = required('from');

$state = friend_state($me['id'], $from);
if ($state === 'friends') reply(['state' => 'friends']);
if ($state !== 'received') fail('request_not_found', 404);

make_friends($me['id'], $from);
reply(['state' => 'friends']);
