# Kinnect

Kinnect is an Android social networking app in the style of a large community platform: posts with photos, six reactions,
comments, stories, friends, real-time chat, voice and video calls, push notifications and a marketplace.

It was built over three assignments of **CS-4039 Software for Mobile Devices** (FAST National University, Fall 2026):

| Assignment | What it added |
|---|---|
| **1 · UI** | All 23 screens of `Kinnect_UI.pdf` in XML layouts, with navigation between them (no backend) |
| **2 · Firebase** | Real accounts and live data on Firebase Authentication + Realtime Database, FCM push, Agora calls |
| **3 · Web services + SQLite** | Firebase Auth/RTDB replaced by our own **PHP + MySQL web services**; media on the server; **SQLite** cache and an **offline sync queue**; FCM kept for push only; Agora calls with call logs on the server |

**Team teamsupernova**

| Name | Roll no. | GitHub |
|---|---|---|
| Muhammad Anas | 23i-0853 | PS128bit |
| Abdul Hadi | 23i-0707 | AbdulAbbasi21 |

Project `i230853_i230707` · package `com.teamsupernova.i230853_i230707`

---

## Contents

1. [Screens](#screens)
2. [Features](#features)
3. [Architecture (Assignment 3)](#architecture-assignment-3)
4. [Web service endpoints](#web-service-endpoints)
5. [Offline support](#offline-support)
6. [Setup](#setup)
7. [Testing](#testing)
8. [Project structure](#project-structure)
9. [Security notes](#security-notes)
10. [History of the three assignments](#history-of-the-three-assignments)

---

## Screens

The UI follows `Kinnect_UI.pdf` (primary teal `#0B5F63`), in portrait, with landscape layouts for the screens that need them.

| # | Screen | # | Screen |
|---|---|---|---|
| 01 | Splash | 13 | Search |
| 02 | Log in (with Recent login card) | 14 | Friends |
| 03 | Sign up (with password strength) | 15 | Profile |
| 04 | Home (stories + feed) | 16 | Edit profile (also first-time setup) |
| 05 | Reaction picker | 17 | Other profile |
| 06 | Comments | 18 | Notifications |
| 07 | Create post | 19 | Menu |
| 08 | Photo picker | 20 | Chats |
| 09 | Camera | 21 | Chat |
| 10 | Story editor | 22 | Voice call |
| 11 | Story viewer | 23 | Marketplace |
| 12 | Your story | | |

Extra screens in the same design language: **Post photos** (full-screen photo pager), **Video call**, **Incoming call**.

Navigation: Splash → Log in → Home; a top tab bar switches between Home, Friends, Marketplace, Notifications and Menu;
the header opens Search and Chats. Back always returns to the previous screen, and Log out clears the back stack.

---

## Features

### Accounts and profiles
- Sign up, log in and log out through the web services (`auth/signup.php`, `auth/login.php`, `auth/logout.php`).
- The server returns a **session token**, kept in **EncryptedSharedPreferences** (Android Keystore) and sent with every
  request as `X-Auth-Token`.
- Splash shows for 5 seconds, then opens **Home if a valid token is saved (even offline)**, otherwise Log in.
- First-time users go to Edit profile to choose a **unique username** and bio before Home.
- Password strength on Sign up and the Recent login card on Log in work as in Assignment 2.
- Edit profile: profile picture, cover photo, name, username, bio (multipart upload, pictures stored on the server).
- Log out ends the session on the server, marks you offline, removes this phone's push token, clears the SQLite cache,
  the queued actions and their files, and clears the back stack.

### Friends, search and notifications
- Search people by name or username (Everyone / Friends / Requests), with recent searches; works offline on saved people.
- Send, cancel, accept, decline and unfriend from Search, Other profile, Friends and Notifications.
  The button follows **Add friend → Requested → Friends**; mutual friends are shown.
- Notifications for friend requests, accepted requests, reactions, comments, replies and comment likes, with an unread
  badge on the bell.

### Posts, reactions and comments
- Create posts with text (with a text colour) and **one or more photos** (photo picker or camera) via a multipart upload.
- Home feed: your and your friends' posts, newest first, with the **multi-photo grid and "+N" overlay**; photos open in Post photos.
- **Six reactions** (like, love, haha, wow, sad, angry): one per user per post, changeable and removable; reaction summary
  and "You and 4 others".
- Comments with **replies**, **comment likes** and **photo comments**; sort by Most relevant or Newest; delete your own
  comments (or any comment on your post). The Reaction picker shows the post's most relevant comment.
- Delete your own posts; hide others' posts from the feed.

### Stories
- Photo and video stories from the **Camera** (tap for a photo, hold for a video) or the gallery.
- Story editor with a text label; share to **Your story** or **Close friends** (your list is kept on the server).
- Stories show at the top of Home with **Create story** first; the Story viewer plays them with progress bars,
  quick reactions and replies (sent to your chat).
- Your story shows who saw each story and the hearts from reactions; delete a story.
- Stories **disappear after 24 hours**: the server stops returning them and deletes their files, and the phone removes
  them from SQLite.

### Messaging
- Chats list with last message, time, unread dot, online dot and a row of friends online now.
- Chat: **text, photos, videos, files** (any document up to 25 MB) and shared posts; replies, hearts, copy.
- **Edit and delete your own messages within 5 minutes** — the server rejects changes after 5 minutes;
  edited messages show "Edited", deleted ones "Message deleted".
- New messages appear **without leaving the screen**; seen dot under your last read message; "Active now" / last seen.
- Messages are stored in MySQL (media on the server) and cached in SQLite for offline reading; messages sent offline
  show "Sending…" until they reach the server.
- **Screenshot alert**: taking a screenshot in a chat adds "… took a screenshot" and notifies the other person.

### Push notifications (FCM)
- Firebase Cloud Messaging is used **for push notifications only**. The phone registers its token with
  `users/fcm_token.php`; the **PHP server sends** the notifications with FCM HTTP v1.
- Pushes for new messages, screenshots, friend requests, accepted requests and incoming calls (and to stop the ringing
  when the caller hangs up). Tapping a message notification opens that chat; nothing is shown for the chat already open.

### Voice and video calls (Agora)
- The phone and video icons in a Chat start an **Agora** voice or video call; the call id is the Agora channel.
- Incoming call screen with ringtone, Accept / Decline (also from a push notification when the app is in the background).
- Mute, speaker, camera on/off and camera switch; 30-second ring timeout.
- **Call logs are stored through the web services**: the server records every call (ringing → accepted → ended /
  declined / missed, with the duration) and adds "Voice call · 02:31" / "Missed video call" to the chat.

### Marketplace and Menu
- Marketplace grid of listings (photo, price, title, area, "Just listed"); **Sell** with a photo, title, price and area;
  tap a listing to message the seller; long-press your own to remove it. Selling works offline.
- Menu: your profile card, shortcuts and Log out.

---

## Architecture (Assignment 3)

```
Android app (Kotlin)                               XAMPP on the laptop
┌──────────────────────────────┐   HTTP + JSON    ┌─────────────────────────────┐
│ Screens (Activities)         │  X-Auth-Token    │ backend/  (PHP 8, PDO)      │
│   ↕                          │ ───────────────▶ │   auth/ users/ friends/ ... │
│ Stores (PostStore, ChatStore │                  │   lib/  shared code         │
│  StoryStore, CallStore, ...) │ ◀─────────────── │ MySQL / MariaDB  (kinnect)  │
│   ↕                          │                  │ backend/uploads/  media     │
│ SQLite cache (LocalDb)       │                  └─────────────┬───────────────┘
│ Offline queue (Outbox/Sync)  │                                │ FCM HTTP v1
│ Volley · Glide · WorkManager │ ◀──── push ──── Firebase Cloud Messaging
└──────────────┬───────────────┘
               └──── voice / video ──── Agora
```

**Android**
- **Volley** (`Api.kt`) for all requests: JSON or multipart uploads, a token header, timeouts, and waiting versions used
  by the background sync.
- **SQLite** (`LocalDb.kt`): users, friend relations, posts, comments, stories, chats, messages, notifications,
  listings, a cache of whole answers (profiles), and the `pending_actions` queue.
- **Offline queue** (`Sync.kt`): every change is saved on the phone first and queued with a UUID `action_id`;
  it is sent in order by an in-app worker and by **WorkManager** when the connection returns (even with the app closed).
- **Glide** shows server pictures and keeps a disk copy for offline use; files not uploaded yet are shown from the phone.
- `Changes.kt` tells open screens when saved data changed; screens poll the server while open
  (open chat every 2 s, Chats/Comments 5 s, Notifications 10 s, Marketplace 15 s, Home 20 s).
- Online status: a heartbeat to `users/presence.php` every 25 s while the app is on screen.

**Backend** (`backend/`)
- Plain PHP with PDO and prepared statements; every answer is JSON `{"ok": true, ...}` or `{"ok": false, "error": "..."}`.
- Passwords hashed with `password_hash`; sessions stored as SHA-256 hashes of the token.
- Uploads checked by real file type and size (25 MB), saved under `backend/uploads/<kind>/<uuid>.<ext>`;
  scripts can't run there.
- **Idempotency**: ids are UUIDs made on the phone, and each queued action's `action_id` is remembered in
  `processed_actions`, so an action sent twice (e.g. after a dropped connection) is applied once.
- Times sent by the phone (offline actions) are accepted but never later than now or older than a week.
- Push notifications are sent **after** the reply has gone back, so the phone never waits for Google.

**Database** (`backend/schema.sql`): users, sessions, fcm_tokens, friends, friend_requests, notifications, posts,
post_images, reactions, comments, comment_likes, stories, story_allowed, story_views, story_reactions, close_friends,
chat_members, messages, message_hearts, calls, listings, processed_actions.

---

## Web service endpoints

All endpoints except sign up / log in need the `X-Auth-Token` header. A ready-made Postman collection is in
`Kinnect_API.postman_collection.json` (set `{{base}}` to `http://<laptop-ip>/kinnect/`; logging in saves the token).

| Area | Endpoints |
|---|---|
| Auth | `auth/signup.php` · `auth/login.php` · `auth/logout.php` · `auth/me.php` |
| Users | `users/profile.php` · `users/update.php` (multipart photo/cover) · `users/search.php` · `users/presence.php` · `users/fcm_token.php` |
| Friends | `friends/overview.php` · `friends/request.php` · `friends/accept.php` · `friends/decline.php` · `friends/cancel.php` · `friends/unfriend.php` |
| Notifications | `notifications/list.php` · `notifications/unread.php` · `notifications/read.php` · `notifications/delete.php` |
| Posts | `posts/create.php` (multipart `images[]`) · `posts/feed.php` · `posts/get.php` · `posts/react.php` · `posts/delete.php` |
| Comments | `comments/list.php` · `comments/add.php` (multipart image) · `comments/like.php` · `comments/delete.php` |
| Stories | `stories/feed.php` · `stories/upload.php` (multipart media + thumb) · `stories/view.php` · `stories/react.php` · `stories/delete.php` · `stories/close_friends.php` |
| Chats | `chats/list.php` · `chats/messages.php` (`since` = only new/changed) · `chats/send.php` (text / image / video / file / post / system / call) · `chats/edit.php` · `chats/delete.php` · `chats/heart.php` · `chats/read.php` |
| Calls | `calls/start.php` · `calls/incoming.php` · `calls/get.php` · `calls/answer.php` · `calls/end.php` · `calls/list.php` (call log) |
| Marketplace | `marketplace/list.php` · `marketplace/create.php` (multipart image) · `marketplace/delete.php` |

---

## Offline support

- **Browse offline**: Home feed, stories, profiles, friends, notifications, chats and messages, comments and marketplace
  are read from SQLite, so they open instantly and still show without a connection; pictures come from Glide's cache.
- **Act offline**: posting, reacting, commenting, liking, sharing and deleting stories, viewing stories, sending
  messages and files, editing/deleting/hearting messages, friend requests and selling are queued and **synced
  automatically** when the connection returns. Pending items are shown faded ("Sending…", "Posting…"); anything the
  server refuses is undone or marked "Not sent".
- A strip at the top of Home says "You're offline · showing saved posts" or "Syncing 3 changes…".
- Message edits made offline carry the time they were made, so the 5-minute rule is still checked correctly.
- Expired stories are removed from SQLite as well as from the server.

---

## Setup

### 1. Backend (XAMPP)
1. Install XAMPP and start **Apache** and **MySQL**.
2. Make the backend reachable at `http://localhost/kinnect/` — copy `backend/` to `htdocs/kinnect`, or link it
   (Windows, as administrator): `mklink /J "C:\xampp\htdocs\kinnect" "<project>\backend"`.
3. In phpMyAdmin create a database **`kinnect`** (utf8mb4) and import `backend/schema.sql`.
   An older database from earlier commits can be updated with `backend/migrations/002_reactions_comments_stories_chats.sql`.
4. Copy `backend/config.sample.php` to `backend/config.php` and set the database user and password.
5. For push notifications, put a Firebase **service-account key** at `backend/keys/fcm_service_account.json`
   (Firebase console → Project settings → Service accounts → Generate new private key). Without it everything else works.

### 2. Android app
1. Find the laptop's Wi-Fi IP (`ipconfig`) and add to `local.properties`:
   ```properties
   api.baseUrl=http://<laptop-ip>/kinnect/
   agora.appId=<your Agora App ID>
   agora.appCertificate=<your Agora App Certificate>
   ```
   (The emulator can use `http://10.0.2.2/kinnect/`.) The phone and the laptop must be on the same network.
2. Put your Firebase project's `google-services.json` in `app/` (used for FCM).
3. Open the project in Android Studio, let Gradle sync, and run the app.

Requirements: Android 7.0+ (minSdk 24), target SDK 37, Java 11.
Libraries: Volley 1.2.1, Glide 4.16.0, WorkManager 2.9.1, Security-Crypto 1.0.0, CameraX 1.4.2, RecyclerView,
Firebase Messaging (BoM 32.8.1), Agora RTC 4.5.0.

---

## Testing

**Espresso** (`app/src/androidTest`), run against the real web services (XAMPP running, phone on the same Wi-Fi):

| Test | Checks |
|---|---|
| `KinnectBackendTest.logIn_withEmailAndPassword_savesTokenAndOpensHome` | Log in screen → token saved → Home |
| `KinnectBackendTest.createPost_isSyncedToTheServer` | Create post → saved in SQLite → synced → on the server's feed (then deleted) |
| `KinnectBackendTest.splash_withSavedSession_opensHome` | Splash with a saved session goes straight to Home |
| `KinnectBackendTest.logOut_fromMenu_clearsSessionAndCache` | Menu → Log out clears the token and SQLite and opens Log in |
| `KinnectNavigationTest.tabBar_opensEveryTab` | Home → Friends → Marketplace → Notifications → Menu → Home |
| `KinnectNavigationTest.homeToChatsAndBack` | Header Chats button → Chats → Back to Home |

Before running: create the test account `tester@kinnect.app` / `12345678` in the app once and finish Edit profile
(or change the constants in `TestSession.kt`). On Xiaomi phones the tests grant MIUI's background-window permission
themselves; keep the phone unlocked while they run.

**Postman**: `Kinnect_API.postman_collection.json` has a request for every endpoint, grouped by feature.

---

## Project structure

```
i230853_i230707/
├── app/src/main/java/com/teamsupernova/i230853_i230707/
│   ├── *Activity.kt                 screens
│   ├── Api.kt  Account.kt  Session.kt         web services, session token, log in / out
│   ├── LocalDb.kt  Sync.kt  Changes.kt  Net.kt  SQLite cache, offline queue, change events, connection
│   ├── Post.kt  Reactions.kt  Comments.kt  Story.kt  Chat.kt  Calls.kt  Listing.kt  Friends.kt
│   │                                 data classes + stores for each feature
│   ├── *Adapter.kt                  RecyclerView adapters
│   ├── Push.kt  KinnectMessagingService.kt   FCM token + notifications
│   ├── CallController.kt  AgoraToken.kt      Agora calls
│   └── Media.kt  ImageUtils.kt  ScreenshotWatcher.kt  TimeAgo.kt  KinnectApp.kt
├── app/src/main/res/                layouts (+ layout-land), drawables, strings, colours
├── app/src/androidTest/             Espresso tests
├── backend/
│   ├── auth/ users/ friends/ notifications/ posts/ comments/ stories/ chats/ calls/ marketplace/   endpoints
│   ├── lib/                         bootstrap (DB, JSON, auth, idempotency), uploads, push, per-feature helpers
│   ├── schema.sql  migrations/      database
│   ├── config.sample.php            copy to config.php (not in git)
│   ├── keys/                        Firebase service-account key (not in git)
│   └── uploads/                     uploaded media (not in git)
└── Kinnect_API.postman_collection.json
```

---

## Security notes

- Not committed to git: `local.properties` (server address, Agora App ID and **App Certificate**), `backend/config.php`
  (**database password**), `backend/keys/*` (Firebase service-account key), `backend/uploads/*` and
  `app/src/main/assets/fcm_service_account.json`. The repository is public, so keep these files out of every commit.
- `.htaccess` files stop the web server from serving `config.php`, `.sql` files, `lib/`, `keys/` and `migrations/`,
  and stop scripts from running in `uploads/`.
- Every endpoint checks that you may do what you ask (your own posts, messages, stories, listings; chats you're in;
  calls you're part of).

---

## History of the three assignments

**Assignment 1 — UI.** All 23 screens built from `Kinnect_UI.pdf` with XML layouts (LinearLayout, RelativeLayout,
ScrollViews), drawables and vector icons, explicit intents with extras, `registerForActivityResult` for Edit profile,
landscape layouts for the photo-heavy screens, and Espresso navigation tests. All content was static sample data.

**Assignment 2 — Firebase.** Firebase Authentication and the Realtime Database brought real accounts and live data:
sign up / log in with first-time profile setup, profiles with pictures, search and the friend system, notifications,
posts with multiple photos, reactions, comments with replies and photos, stories with camera and video, live chat with
edit/delete and online status, FCM push sent from the app, screenshot alerts, Agora voice and video calls with call
logs, and a live Marketplace. Lists moved to RecyclerView.

**Assignment 3 — Web services + SQLite.** Firebase Authentication and the Realtime Database were replaced by our own PHP
web services and MySQL, with media files on the server. The app keeps everything in SQLite and queues changes made offline,
syncing them when the connection returns. FCM stays for push notifications (now sent by the server), Agora for calls
(with call logs kept by the web services), and chats gained videos and files. Every screen still matches
`Kinnect_UI.pdf`.
