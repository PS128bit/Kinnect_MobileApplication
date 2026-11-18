<?php
/*
  POST stories/upload.php (multipart) — share a photo or video story.
  Fields: id (UUID from the phone), type (image | video), label, audience (your | close), created_at?, action_id?;
  files: media (the photo / video), thumb? (small JPEG preview, made by the phone for videos).
  Close friends stories remember who was on your list at that moment.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_once __DIR__ . '/../lib/upload.php';
require_once __DIR__ . '/../lib/stories.php';
require_method('POST');

$me = current_user();
begin_action($me);
$id = client_id('id');

$existing = q('SELECT user_id FROM stories WHERE id = ?', [$id])->fetchColumn();
if ($existing !== false) {
    if ($existing !== $me['id']) fail('id_taken', 409);
    reply(['story' => story_json($id, $me['id'])]);
}

$type = (string) param('type', 'image');
$audience = (string) param('audience', 'your');
$label = mb_substr((string) param('label', ''), 0, 200);
if (!in_array($type, ['image', 'video'], true)) fail('bad_type');
if (!in_array($audience, ['your', 'close'], true)) fail('bad_audience');

$file = uploaded_file('media');
if (!$file) fail('missing_media');
$media = save_upload($file, 'stories', $type)['path'];
$thumbFile = uploaded_file('thumb');
$thumb = $thumbFile ? save_upload($thumbFile, 'stories', 'image')['path'] : ($type === 'image' ? $media : null);

// A story shared offline keeps its own time, but it can't be older than its 24 hours
$createdAt = max(client_time(), now_ms() - STORY_LIFETIME_MS + 60000);

$pdo = db();
$pdo->beginTransaction();
q('INSERT INTO stories (id, user_id, type, label, audience, media, thumb, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)',
    [$id, $me['id'], $type, $label, $audience, $media, $thumb, $createdAt]);
if ($audience === 'close') {
    q('INSERT INTO story_allowed (story_id, user_id) SELECT ?, friend_id FROM close_friends WHERE user_id = ?', [$id, $me['id']]);
}
$pdo->commit();

reply(['story' => story_json($id, $me['id'])], 201);
