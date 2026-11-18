<?php
/*
  POST marketplace/delete.php — {"id"}: take down one of your listings (with its photo).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/upload.php';
require_method('POST');

$me = current_user();
begin_action($me);
[$id] = required('id');
$listing = q('SELECT seller_id, image FROM listings WHERE id = ?', [$id])->fetch();
if (!$listing) reply(['deleted' => false]);
if ($listing['seller_id'] !== $me['id']) fail('not_your_listing', 403);
q('DELETE FROM listings WHERE id = ?', [$id]);
delete_upload($listing['image']);
reply(['deleted' => true]);
