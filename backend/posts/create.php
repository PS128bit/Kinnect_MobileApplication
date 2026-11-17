<?php
/*
  POST posts/create.php (multipart) — a new post with text and up to 10 photos.
  Fields: id (UUID made by the phone), text, text_color?, created_at?, action_id?; files: images[]
  Sending the same id again returns the existing post instead of making a second one.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/upload.php';
require_once __DIR__ . '/../lib/posts.php';
require_method('POST');

const MAX_PHOTOS = 10;

$me = current_user();
begin_action($me);
$id = client_id('id');

$existing = q('SELECT author_id FROM posts WHERE id = ?', [$id])->fetchColumn();
if ($existing !== false) {
    if ($existing !== $me['id']) fail('id_taken', 409);
    reply(['post' => post_json($id)]);
}

$text = (string) param('text', '');
$files = uploaded_files('images');
if ($text === '' && !$files) fail('empty_post');
if (count($files) > MAX_PHOTOS) fail('too_many_photos');
$color = param('text_color');
$color = ($color === null || $color === '') ? null : (int) $color;

// Save the photos first, so a bad file stops the post before anything is written
$paths = [];
foreach ($files as $file) $paths[] = save_upload($file, 'posts', 'image')['path'];

$now = client_time();
$pdo = db();
$pdo->beginTransaction();
q('INSERT INTO posts (id, author_id, text, text_color, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?)',
    [$id, $me['id'], $text, $color, $now, now_ms()]);
foreach ($paths as $index => $path) {
    q('INSERT INTO post_images (post_id, idx, path) VALUES (?, ?, ?)', [$id, $index, $path]);
}
$pdo->commit();

reply(['post' => post_json($id)], 201);
