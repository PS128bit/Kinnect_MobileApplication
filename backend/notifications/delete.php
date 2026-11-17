<?php
/*
  POST notifications/delete.php — remove one of your notifications ("id").
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('POST');

$me = current_user();
[$id] = required('id');
q('DELETE FROM notifications WHERE id = ? AND user_id = ?', [$id, $me['id']]);
reply();
