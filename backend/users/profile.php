<?php
/*
  GET users/profile.php?id=… — a profile (your own if id is left out): the user, how you're connected,
  friend count, mutual friends and the first few friends (for the tiles on Profile).
 */
require_once __DIR__ . '/../lib/bootstrap.php';
require_method('GET');

$me = current_user();
$id = (string) param('id', $me['id']);
$user = $id === $me['id'] ? $me : find_user($id);
if (!$user) fail('user_not_found', 404);
$isMe = $user['id'] === $me['id'];

$theirFriends = friend_ids($user['id']);
$myFriends = $isMe ? $theirFriends : friend_ids($me['id']);
$mutualIds = $isMe ? [] : array_values(array_intersect($theirFriends, $myFriends));

// First three friends (own profile tiles) and first three mutual friends (other profile row)
$previewIds = array_slice($theirFriends, 0, 3);
$people = people_by_ids(array_merge($previewIds, array_slice($mutualIds, 0, 3)));
$pick = function (array $ids) use ($people): array {
    $out = [];
    foreach ($ids as $id) if (isset($people[$id])) $out[] = $people[$id];
    return $out;
};

reply([
    'user' => $isMe ? self_user($user) : public_user($user),
    'state' => friend_state($me['id'], $user['id']),
    'friend_count' => count($theirFriends),
    'mutual_count' => count($mutualIds),
    'mutual' => $pick(array_slice($mutualIds, 0, 3)),
    'friends' => $pick($previewIds),
]);
