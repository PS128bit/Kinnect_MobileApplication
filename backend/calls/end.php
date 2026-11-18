<?php
/*
  POST calls/end.php — {"id"}: hang up (either person). A call that was answered becomes "ended" with its
  duration worked out by the server; one still ringing becomes "missed" (the caller gave up) or "declined"
  (the person being called hung up). Ending a call that is already over just returns it.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/calls.php';
require_method('POST');

$me = current_user();
[$id] = required('id');
$call = my_call($id, $me);
if ($call['status'] === 'accepted') {
    $call = finish_call($call, 'ended');
} elseif ($call['status'] === 'ringing') {
    $call = finish_call($call, $call['caller_id'] === $me['id'] ? 'missed' : 'declined');
}
reply(['call' => call_json($call, $me['id'])]);
