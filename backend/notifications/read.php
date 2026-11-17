<?php
/*
  POST notifications/read.php — mark notifications as read: {"ids": [...]} or {"all": true}.
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('POST');

$me = current_user();
if (param('all')) {
    q('UPDATE notifications SET is_read = 1 WHERE user_id = ?', [$me['id']]);
} else {
    $ids = param('ids', []);
    if (is_string($ids)) $ids = array_filter(explode(',', $ids));
    if (!is_array($ids)) fail('bad_ids');
    $ids = array_values(array_filter($ids, 'is_uuid'));
    if ($ids) {
        q('UPDATE notifications SET is_read = 1 WHERE user_id = ? AND id IN (' . placeholders($ids) . ')',
            array_merge([$me['id']], $ids));
    }
}
reply(['unread' => (int) q('SELECT COUNT(*) FROM notifications WHERE user_id = ? AND is_read = 0', [$me['id']])->fetchColumn()]);
