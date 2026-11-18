<?php
/*
  Marketplace listings: title, price (whole rupees, kept as text), area and one photo on the server.
 */

function listings_json(array $rows): array
{
    return array_map(fn($row) => [
        'id' => $row['id'],
        'seller_id' => $row['seller_id'],
        'title' => $row['title'],
        'price' => (int) $row['price'],
        'area' => $row['area'],
        'image' => $row['image'],
        'created_at' => (int) $row['created_at'],
    ], $rows);
}

function listing_json(string $id): ?array
{
    $row = q('SELECT * FROM listings WHERE id = ?', [$id])->fetch();
    return $row ? listings_json([$row])[0] : null;
}
