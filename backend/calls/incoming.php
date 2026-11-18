<?php
/*
  GET calls/incoming.php — the call ringing for you right now (or null), with the caller.
  The app asks every few seconds while it's open; in the background the push notification does the job.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/calls.php';

$me = current_user();
expire_ringing_calls();
$call = q('SELECT * FROM calls WHERE callee_id = ? AND status = ? ORDER BY created_at DESC LIMIT 1', [$me['id'], 'ringing'])->fetch();
if (!$call) reply(['call' => null]);
reply(['call' => call_json($call, $me['id']), 'other' => public_user(find_user($call['caller_id']))]);
