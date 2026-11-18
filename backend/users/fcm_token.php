<?php
/*
  POST users/fcm_token.php — this phone's Firebase Cloud Messaging token ("token"), so the server can send it
  push notifications. A token belongs to one user at a time (the last one who logged in on that phone).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('POST');

$me = current_user();
[$token] = required('token');
if (strlen($token) > 255) fail('bad_token');

q('INSERT INTO fcm_tokens (token, user_id, updated_at) VALUES (?, ?, ?)
   ON DUPLICATE KEY UPDATE user_id = VALUES(user_id), updated_at = VALUES(updated_at)',
    [$token, $me['id'], now_ms()]);
reply();
