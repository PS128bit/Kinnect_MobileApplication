<?php
/*
  GET marketplace/list.php — the newest 100 listings (everyone's), with the sellers' names and pictures.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/listings.php';

current_user();
$rows = q('SELECT * FROM listings ORDER BY created_at DESC LIMIT 100')->fetchAll();
reply([
    'listings' => listings_json($rows),
    'people' => array_values(people_by_ids(array_column($rows, 'seller_id'))),
]);
