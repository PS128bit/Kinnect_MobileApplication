<?php
/*
  POST stories/view.php — {"story_id"}: you watched it (the owner sees you under "Seen by").
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('POST');

$me = current_user();
[$storyId] = required('story_id');
$owner = q('SELECT user_id FROM stories WHERE id = ?', [$storyId])->fetchColumn();
if ($owner === false) fail('story_not_found', 404);
if ($owner !== $me['id']) {
    q('INSERT IGNORE INTO story_views (story_id, viewer_id, created_at) VALUES (?, ?, ?)', [$storyId, $me['id'], now_ms()]);
}
reply();
