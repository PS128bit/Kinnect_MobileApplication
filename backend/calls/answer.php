<?php
/*
  POST calls/answer.php — {"id", "accept": true | false}: the person being called picks up or declines.
  Refused (409 not_ringing) if the call already stopped ringing (the caller gave up).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/calls.php';
require_method('POST');

$me = current_user();
[$id] = required('id');
$accept = filter_var(param('accept', true), FILTER_VALIDATE_BOOLEAN);
expire_ringing_calls();
$call = my_call($id, $me);
if ($call['callee_id'] !== $me['id']) fail('not_the_callee', 403);
if ($call['status'] !== 'ringing') {
    // Answering twice (a repeated request) is fine; anything else is too late
    if ($accept && $call['status'] === 'accepted') reply(['call' => call_json($call, $me['id'])]);
    fail('not_ringing', 409);
}

if ($accept) {
    $now = now_ms();
    q('UPDATE calls SET status = ?, answered_at = ?, updated_at = ? WHERE id = ? AND status = ?',
        ['accepted', $now, $now, $id, 'ringing']);
    $call = find_call($id);
} else {
    $call = finish_call($call, 'declined');
}
reply(['call' => call_json($call, $me['id'])]);
