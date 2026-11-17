<?php
/*
  POST auth/login.php — email + password → a new session token and the user.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('POST');

[$email] = required('email');
$password = (string) param('password', '', false);
if ($password === '') fail('missing_password');

$user = q('SELECT * FROM users WHERE email = ?', [strtolower($email)])->fetch();
// Same answer for "no such email" and "wrong password", so nobody can find out who has an account
if (!$user || !password_verify($password, $user['password_hash'])) fail('wrong_credentials', 401);

// Upgrade the hash if PHP's default algorithm got stronger since sign up
if (password_needs_rehash($user['password_hash'], PASSWORD_DEFAULT)) {
    q('UPDATE users SET password_hash = ? WHERE id = ?', [password_hash($password, PASSWORD_DEFAULT), $user['id']]);
}

$now = now_ms();
q('UPDATE users SET online = 1, last_seen = ? WHERE id = ?', [$now, $user['id']]);
$token = new_session($user['id']);
reply(['token' => $token, 'user' => self_user(find_user($user['id']))]);
