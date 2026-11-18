<?php
/*
  POST stories/react.php — {"story_id", "type": like | love | haha}: a quick reaction from the Story viewer.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('POST');

$me = current_user();
begin_action($me);
[$storyId, $type] = required('story_id', 'type');
if (!in_array($type, ['like', 'love', 'haha', 'wow', 'sad', 'angry'], true)) fail('bad_type');
$owner = q('SELECT user_id FROM stories WHERE id = ?', [$storyId])->fetchColumn();
if ($owner === false) fail('story_not_found', 404);
if ($owner !== $me['id']) {
    q('INSERT INTO story_reactions (story_id, viewer_id, type, created_at) VALUES (?, ?, ?, ?)
       ON DUPLICATE KEY UPDATE type = VALUES(type)', [$storyId, $me['id'], $type, now_ms()]);
}
reply();
