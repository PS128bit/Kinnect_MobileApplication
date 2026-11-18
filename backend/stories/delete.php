<?php
/*
  POST stories/delete.php — {"id"}: delete one of your stories (with its photo / video).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/upload.php';
require_method('POST');

$me = current_user();
begin_action($me);
[$id] = required('id');
$story = q('SELECT user_id, media, thumb FROM stories WHERE id = ?', [$id])->fetch();
if (!$story) reply(['deleted' => false]);
if ($story['user_id'] !== $me['id']) fail('not_your_story', 403);
q('DELETE FROM stories WHERE id = ?', [$id]);
delete_upload($story['media']);
if ($story['thumb'] !== $story['media']) delete_upload($story['thumb']);
reply(['deleted' => true]);
