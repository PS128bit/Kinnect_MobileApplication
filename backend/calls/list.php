<?php
/*
  GET calls/list.php — your call log, newest first (up to 100): who, incoming / outgoing, voice / video,
  status and duration, with the people in it.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/calls.php';

$me = current_user();
expire_ringing_calls();
$rows = q('SELECT * FROM calls WHERE caller_id = ? OR callee_id = ? ORDER BY created_at DESC LIMIT 100', [$me['id'], $me['id']])->fetchAll();
$calls = array_map(fn($row) => call_json($row, $me['id']), $rows);
reply(['calls' => $calls, 'people' => array_values(people_by_ids(array_column($calls, 'other_id')))]);
