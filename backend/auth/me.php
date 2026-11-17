<?php
/*
  GET auth/me.php — the signed-in user (checks the token is still valid).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('GET');

reply(['user' => self_user(current_user())]);
