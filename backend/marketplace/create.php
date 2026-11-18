<?php
/*
  POST marketplace/create.php (multipart) — put something up for sale.
  Fields: id (UUID from the phone), title, price (whole number), area, created_at?, action_id?; file: image.
  Sending the same id again returns the listing already saved (no duplicate).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/upload.php';
require_once __DIR__ . '/../lib/listings.php';
require_method('POST');

$me = current_user();
begin_action($me);
$id = client_id('id');

$existing = q('SELECT seller_id FROM listings WHERE id = ?', [$id])->fetchColumn();
if ($existing !== false) {
    if ($existing !== $me['id']) fail('id_taken', 409);
    reply(['listing' => listing_json($id)]);
}

[$title, $price, $area] = required('title', 'price', 'area');
$title = mb_substr(trim((string) $title), 0, 120);
$area = mb_substr(trim((string) $area), 0, 80);
if ($title === '' || $area === '') fail('missing_fields');
if (!preg_match('/^\d{1,12}$/', (string) $price)) fail('bad_price');

$file = uploaded_file('image');
if (!$file) fail('missing_image');
$image = save_upload($file, 'listings', 'image')['path'];

q('INSERT INTO listings (id, seller_id, title, price, area, image, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)',
    [$id, $me['id'], $title, (string) (int) $price, $area, $image, client_time()]);
reply(['listing' => listing_json($id)], 201);
