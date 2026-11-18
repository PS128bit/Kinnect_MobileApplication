<?php
/*
  POST users/presence.php — {"online": true} every ~25 seconds while the app is on screen, {"online": false} when it
  goes to the background. Someone counts as online if they checked in during the last minute (lib/users.php).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('POST');

$me = current_user();
$online = filter_var(param('online', true), FILTER_VALIDATE_BOOLEAN);
q('UPDATE users SET online = ?, last_seen = ? WHERE id = ?', [$online ? 1 : 0, now_ms(), $me['id']]);
reply(['online' => $online]);
