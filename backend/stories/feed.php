<?php
/*
  GET stories/feed.php — stories from the last 24 hours that you may see: your own, your friends' "Your story"
  ones, and Close friends ones you're on the list for. Oldest first, with everyone's name and picture.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/upload.php';
require_once __DIR__ . '/../lib/stories.php';
require_method('GET');

$me = current_user();
delete_expired_stories();

$owners = array_merge([$me['id']], friend_ids($me['id']));
$rows = q(
    'SELECT s.* FROM stories s
      WHERE s.user_id IN (' . placeholders($owners) . ')
        AND (s.user_id = ? OR s.audience = \'your\'
             OR EXISTS (SELECT 1 FROM story_allowed a WHERE a.story_id = s.id AND a.user_id = ?))
      ORDER BY s.created_at ASC',
    array_merge($owners, [$me['id'], $me['id']])
)->fetchAll();

$stories = stories_json($rows, $me['id']);
$people = people_by_ids(array_merge(array_column($rows, 'user_id'), ...array_map(
    fn($s) => array_column($s['viewers'] ?? [], 'id'), $stories ?: [[]]
)));
reply(['stories' => $stories, 'people' => array_values($people), 'server_time' => now_ms()]);
