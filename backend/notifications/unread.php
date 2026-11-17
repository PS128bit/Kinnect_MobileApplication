<?php
/*
  GET notifications/unread.php — how many unread notifications (the bell badge).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('GET');

$me = current_user();
reply(['unread' => (int) q('SELECT COUNT(*) FROM notifications WHERE user_id = ? AND is_read = 0', [$me['id']])->fetchColumn()]);
