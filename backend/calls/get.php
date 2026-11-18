<?php
/*
  GET calls/get.php?id=… — one of your calls (both phones ask every second while it rings or runs, to see
  when the other side accepts, declines or hangs up), with the other person.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/calls.php';

$me = current_user();
[$id] = required('id');
expire_ringing_calls();
$call = my_call($id, $me);
$json = call_json($call, $me['id']);
reply(['call' => $json, 'other' => public_user(find_user($json['other_id']))]);
