<?php
/*
  POST auth/signup.php — create an account.
  Fields: first_name, last_name, email, password, gender?, birthday? (YYYY-MM-DD)
  Reply: token (send it as X-Auth-Token from now on) + user. New users still have to pick a username (needs_setup).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('POST');

[$first, $last, $email] = required('first_name', 'last_name', 'email');
$password = (string) param('password', '', false);
$email = strtolower($email);

if (!filter_var($email, FILTER_VALIDATE_EMAIL)) fail('bad_email');
if (strlen($password) < 6) fail('password_too_short');
if (mb_strlen($first) > 60 || mb_strlen($last) > 60) fail('name_too_long');

$birthday = (string) param('birthday', '');
if ($birthday !== '' && !preg_match('/^\d{4}-\d{2}-\d{2}$/', $birthday)) fail('bad_birthday');

if (q('SELECT 1 FROM users WHERE email = ?', [$email])->fetchColumn()) fail('email_taken', 409);

$id = uuid4();
$now = now_ms();
q('INSERT INTO users (id, email, password_hash, first_name, last_name, name, gender, birthday, online, last_seen,
                      created_at, updated_at)
   VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?)',
    [$id, $email, password_hash($password, PASSWORD_DEFAULT), $first, $last, trim("$first $last"),
        (string) param('gender', ''), $birthday, $now, $now, $now]);

$token = new_session($id);
reply(['token' => $token, 'user' => self_user(find_user($id))], 201);
