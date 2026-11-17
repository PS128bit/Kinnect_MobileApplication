<?php
/*
  Health check: open http://<laptop-ip>/kinnect/ in a browser (or the phone) to see if the server and database work.
 */
require_once __DIR__ . '/lib/bootstrap.php';

$users = (int) q('SELECT COUNT(*) FROM users')->fetchColumn();
reply(['service' => 'kinnect', 'time' => now_ms(), 'users' => $users]);
