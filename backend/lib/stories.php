<?php
/*
  Stories last 24 hours. Older ones are deleted (rows and files) whenever stories are fetched,
  so the server never returns them again.
 */

const STORY_LIFETIME_MS = 24 * 60 * 60 * 1000;

function delete_expired_stories(): void
{
    $cutoff = now_ms() - STORY_LIFETIME_MS;
    $old = q('SELECT id, media, thumb FROM stories WHERE created_at < ?', [$cutoff])->fetchAll();
    if (!$old) return;
    // Views, reactions and allowed lists go with the story (ON DELETE CASCADE)
    q('DELETE FROM stories WHERE created_at < ?', [$cutoff]);
    foreach ($old as $story) {
        delete_upload($story['media']);
        delete_upload($story['thumb']);
    }
}

/*
  $forMe: the signed-in user. Your own stories also list who saw them (newest first) and how many reacted;
  other people's say whether you've seen them.
 */
function stories_json(array $rows, string $forMe): array
{
    if (!$rows) return [];
    $ids = array_column($rows, 'id');
    $in = placeholders($ids);
    $viewers = [];
    foreach (q("SELECT story_id, viewer_id, created_at FROM story_views WHERE story_id IN ($in) ORDER BY created_at DESC", $ids)->fetchAll() as $r) {
        $viewers[$r['story_id']][] = ['id' => $r['viewer_id'], 'at' => (int) $r['created_at']];
    }
    $reactions = [];
    foreach (q("SELECT story_id, COUNT(*) AS n FROM story_reactions WHERE story_id IN ($in) GROUP BY story_id", $ids)->fetchAll() as $r) {
        $reactions[$r['story_id']] = (int) $r['n'];
    }
    $out = [];
    foreach ($rows as $row) {
        $story = [
            'id' => $row['id'],
            'user_id' => $row['user_id'],
            'type' => $row['type'],
            'label' => $row['label'],
            'audience' => $row['audience'],
            'media' => $row['media'],
            'thumb' => $row['thumb'],
            'created_at' => (int) $row['created_at'],
            'expires_at' => (int) $row['created_at'] + STORY_LIFETIME_MS,
        ];
        if ($row['user_id'] === $forMe) {
            $story['viewers'] = $viewers[$row['id']] ?? [];
            $story['reaction_count'] = $reactions[$row['id']] ?? 0;
        } else {
            $story['seen'] = in_array($forMe, array_column($viewers[$row['id']] ?? [], 'id'), true);
        }
        $out[] = $story;
    }
    return $out;
}

function story_json(string $id, string $forMe): ?array
{
    $row = q('SELECT * FROM stories WHERE id = ?', [$id])->fetch();
    return $row ? stories_json([$row], $forMe)[0] : null;
}
