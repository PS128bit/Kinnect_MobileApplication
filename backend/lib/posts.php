<?php
/*
  Posts as the phone gets them: author, photos, everyone's reactions and the comment count.
 */

const REACTION_TYPES = ['like', 'love', 'haha', 'wow', 'sad', 'angry'];

function posts_json(array $rows): array
{
    if (!$rows) return [];
    $ids = array_column($rows, 'id');
    $in = placeholders($ids);

    $images = [];
    foreach (q("SELECT post_id, path FROM post_images WHERE post_id IN ($in) ORDER BY post_id, idx", $ids)->fetchAll() as $r) {
        $images[$r['post_id']][] = $r['path'];
    }
    $reactions = [];
    foreach (q("SELECT post_id, user_id, type FROM reactions WHERE post_id IN ($in)", $ids)->fetchAll() as $r) {
        $reactions[$r['post_id']][$r['user_id']] = $r['type'];
    }
    $comments = [];
    foreach (q("SELECT post_id, COUNT(*) AS n FROM comments WHERE post_id IN ($in) GROUP BY post_id", $ids)->fetchAll() as $r) {
        $comments[$r['post_id']] = (int) $r['n'];
    }
    $authors = people_by_ids(array_column($rows, 'author_id'));

    $posts = [];
    foreach ($rows as $row) {
        $posts[] = [
            'id' => $row['id'],
            'author_id' => $row['author_id'],
            'author' => $authors[$row['author_id']] ?? null,
            'text' => $row['text'],
            'text_color' => $row['text_color'] === null ? null : (int) $row['text_color'],
            'images' => $images[$row['id']] ?? [],
            // {} (not []) when nobody reacted, so the phone always gets an object
            'reactions' => (object) ($reactions[$row['id']] ?? []),
            'comment_count' => $comments[$row['id']] ?? 0,
            'created_at' => (int) $row['created_at'],
        ];
    }
    return $posts;
}

function post_json(string $id): ?array
{
    $row = q('SELECT * FROM posts WHERE id = ?', [$id])->fetch();
    return $row ? posts_json([$row])[0] : null;
}
