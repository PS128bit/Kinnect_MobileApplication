<?php
/*
  Comments as the phone gets them, with who liked each one.
 */

function comments_json(array $rows): array
{
    if (!$rows) return [];
    $ids = array_column($rows, 'id');
    $likes = [];
    foreach (q('SELECT comment_id, user_id FROM comment_likes WHERE comment_id IN (' . placeholders($ids) . ')', $ids)->fetchAll() as $r) {
        $likes[$r['comment_id']][] = $r['user_id'];
    }
    $out = [];
    foreach ($rows as $row) {
        $out[] = [
            'id' => $row['id'],
            'post_id' => $row['post_id'],
            'user_id' => $row['user_id'],
            'parent_id' => $row['parent_id'],
            'reply_to_id' => $row['reply_to_id'],
            'text' => $row['text'],
            'image' => $row['image'],
            'created_at' => (int) $row['created_at'],
            'likes' => $likes[$row['id']] ?? [],
        ];
    }
    return $out;
}

function comment_json(string $id): ?array
{
    $row = q('SELECT * FROM comments WHERE id = ?', [$id])->fetch();
    return $row ? comments_json([$row])[0] : null;
}

// "Most relevant": the top-level comment with the most likes (oldest first on a tie)
function top_comment(string $postId): ?array
{
    $row = q(
        'SELECT c.*, (SELECT COUNT(*) FROM comment_likes l WHERE l.comment_id = c.id) AS like_count
           FROM comments c WHERE c.post_id = ? AND c.parent_id IS NULL
          ORDER BY like_count DESC, c.created_at ASC LIMIT 1',
        [$postId]
    )->fetch();
    if (!$row) return null;
    $comment = comments_json([$row])[0];
    $comment['author'] = people_by_ids([$row['user_id']])[$row['user_id']] ?? null;
    return $comment;
}
