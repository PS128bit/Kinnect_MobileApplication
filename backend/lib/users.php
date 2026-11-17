<?php
/*
  How users are sent to the phone, plus friendship helpers (state, mutual friends) and in-app notifications.
 */

// Online = the app said so and checked in during the last minute
const ONLINE_WINDOW_MS = 60000;

function display_name(array $u): string
{
    $name = trim((string) ($u['name'] ?? ''));
    if ($name !== '') return $name;
    return trim(($u['first_name'] ?? '') . ' ' . ($u['last_name'] ?? ''));
}

function is_online(array $u): bool
{
    return (int) $u['online'] === 1 && now_ms() - (int) $u['last_seen'] < ONLINE_WINDOW_MS;
}

// What anyone may see about a user. Pictures are paths like "uploads/avatars/x.jpg" (the phone adds the server address).
function public_user(array $u): array
{
    return [
        'id' => $u['id'],
        'name' => display_name($u),
        'username' => $u['username'] ?? '',
        'bio' => $u['bio'],
        'photo' => $u['photo'],
        'cover' => $u['cover'],
        'online' => is_online($u),
        'last_seen' => (int) $u['last_seen'],
        'created_at' => (int) $u['created_at'],
    ];
}

// The signed-in user's own details (adds the private fields)
function self_user(array $u): array
{
    return public_user($u) + [
        'first_name' => $u['first_name'],
        'last_name' => $u['last_name'],
        'email' => $u['email'],
        'website' => $u['website'],
        'phone' => $u['phone'],
        'gender' => $u['gender'],
        'birthday' => $u['birthday'],
        'needs_setup' => ($u['username'] ?? '') === '',
    ];
}

function find_user(string $id): ?array
{
    $row = q('SELECT * FROM users WHERE id = ?', [$id])->fetch();
    return $row ?: null;
}

// id → public user, for many ids at once
function people_by_ids(array $ids): array
{
    $ids = array_values(array_unique(array_filter($ids)));
    if (!$ids) return [];
    $rows = q('SELECT * FROM users WHERE id IN (' . placeholders($ids) . ')', $ids)->fetchAll();
    $people = [];
    foreach ($rows as $row) $people[$row['id']] = public_user($row);
    return $people;
}

// ---------------------------------------------------------------- friends

function friend_ids(string $userId): array
{
    return q('SELECT friend_id FROM friends WHERE user_id = ?', [$userId])->fetchAll(PDO::FETCH_COLUMN);
}

function are_friends(string $a, string $b): bool
{
    return (bool) q('SELECT 1 FROM friends WHERE user_id = ? AND friend_id = ?', [$a, $b])->fetchColumn();
}

// none | sent | received | friends — seen from $me
function friend_state(string $me, string $other): string
{
    if ($me === $other) return 'self';
    if (are_friends($me, $other)) return 'friends';
    if (q('SELECT 1 FROM friend_requests WHERE from_id = ? AND to_id = ?', [$me, $other])->fetchColumn()) return 'sent';
    if (q('SELECT 1 FROM friend_requests WHERE from_id = ? AND to_id = ?', [$other, $me])->fetchColumn()) return 'received';
    return 'none';
}

// For each id: the friends it has in common with $me → [id => [mutual ids]]
function mutual_map(string $me, array $ids): array
{
    $ids = array_values(array_unique(array_filter($ids)));
    $map = array_fill_keys($ids, []);
    if (!$ids) return $map;
    $rows = q(
        'SELECT f2.user_id AS other_id, f1.friend_id AS mutual_id
           FROM friends f1 JOIN friends f2 ON f2.friend_id = f1.friend_id
          WHERE f1.user_id = ? AND f2.user_id IN (' . placeholders($ids) . ')',
        array_merge([$me], $ids)
    )->fetchAll();
    foreach ($rows as $row) $map[$row['other_id']][] = $row['mutual_id'];
    return $map;
}

// A user as the phone shows them in lists: public details + friend state + mutual friends
function person_for(string $me, array $publicUser, array $mutualIds, ?string $state = null): array
{
    return $publicUser + [
        'state' => $state ?? friend_state($me, $publicUser['id']),
        'mutual' => count($mutualIds),
        'mutual_ids' => array_values($mutualIds),
    ];
}

// ---------------------------------------------------------------- notifications

/*
  Saves an in-app notification (shown on the Notifications tab).
  type: friend_request | friend_accepted | reaction | comment | reply | comment_like
 */
function notify(string $to, string $from, string $type, ?string $refId = null): void
{
    if ($to === $from) return;
    q('INSERT INTO notifications (id, user_id, type, from_id, ref_id, created_at) VALUES (?, ?, ?, ?, ?, ?)',
        [uuid4(), $to, $type, $from, $refId, now_ms()]);
}
