<?php
/*
  POST users/update.php (multipart) — Edit profile and the first-time setup.
  Fields: name, username (unique, 3–20 of a-z 0-9 . _), bio, website?, phone?; files: photo?, cover?
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/upload.php';
require_method('POST');

$me = current_user();
[$name, $username] = required('name', 'username');
$username = strtolower($username);
$bio = (string) param('bio', $me['bio']);

if (mb_strlen($name) > 120) fail('name_too_long');
if (!preg_match('/^[a-z0-9._]{3,20}$/', $username)) fail('bad_username');
if (mb_strlen($bio) > 300) fail('bio_too_long');
if (($me['username'] ?? '') === '' && $bio === '') fail('missing_bio');

$owner = q('SELECT id FROM users WHERE username = ?', [$username])->fetchColumn();
if ($owner !== false && $owner !== $me['id']) fail('username_taken', 409);

$parts = preg_split('/\s+/', $name, 2);
$fields = [
    'name' => $name,
    'first_name' => $parts[0],
    'last_name' => $parts[1] ?? '',
    'username' => $username,
    'bio' => $bio,
    'website' => (string) param('website', $me['website']),
    'phone' => (string) param('phone', $me['phone']),
];

// New pictures replace the old files
if ($photo = uploaded_file('photo')) {
    $fields['photo'] = save_upload($photo, 'avatars', 'image')['path'];
    delete_upload($me['photo']);
}
if ($cover = uploaded_file('cover')) {
    $fields['cover'] = save_upload($cover, 'covers', 'image')['path'];
    delete_upload($me['cover']);
}

$fields['updated_at'] = now_ms();
$set = implode(', ', array_map(fn($k) => "$k = ?", array_keys($fields)));
try {
    q("UPDATE users SET $set WHERE id = ?", array_merge(array_values($fields), [$me['id']]));
} catch (PDOException $e) {
    // Two people saving the same username at the same moment: the UNIQUE key decides
    if ($e->getCode() === '23000') fail('username_taken', 409);
    throw $e;
}

reply(['user' => self_user(find_user($me['id']))]);
