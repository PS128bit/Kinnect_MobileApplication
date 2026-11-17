<?php
/*
  POST auth/logout.php — ends this session: the token stops working, the user shows offline,
  and this phone's push token (fcm_token, optional) is removed so it stops getting their notifications.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('POST');

$user = current_user();
q('UPDATE sessions SET revoked = 1 WHERE token_hash = ?', [hash('sha256', auth_token())]);
q('UPDATE users SET online = 0, last_seen = ? WHERE id = ?', [now_ms(), $user['id']]);

$fcmToken = (string) param('fcm_token', '');
if ($fcmToken !== '') q('DELETE FROM fcm_tokens WHERE token = ? AND user_id = ?', [$fcmToken, $user['id']]);

reply();
