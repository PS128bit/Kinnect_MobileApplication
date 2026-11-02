# Kinnect

A full social networking Android app in the style of a large community platform: posts with photos, reactions and
comments, stories, friends, real-time chat, voice and video calls, push notifications and a marketplace.

Built for **CS4039 – Software for Mobile Devices** (FAST-NUCES, Fall 2026) in two parts:

| | Assignment 1 | Assignment 2 |
|---|---|---|
| **Goal** | The complete front end: 23 screens matching `Kinnect_UI.pdf`, with working navigation | The backend: every screen shows live data from Firebase, plus calls, push notifications and presence |
| **Data** | Hard-coded sample content | Firebase Authentication + Realtime Database, FCM, Agora |

**Team – teamsupernova**

| Name | Roll no. |
|---|---|
| Muhammad Anas | 23i-0853 |
| Abdul Hadi | 23i-0707 |

---

## Contents

1. [Tech stack](#tech-stack)
2. [Getting started](#getting-started)
3. [Screens](#screens)
4. [Assignment 1 – the front end](#assignment-1--the-front-end)
5. [Assignment 2 – the backend](#assignment-2--the-backend)
6. [Database structure](#database-structure)
7. [Firebase rules](#firebase-rules)
8. [Tests](#tests)
9. [Project structure](#project-structure)
10. [Notes and known limits](#notes-and-known-limits)

---

## Tech stack

- **Language:** Kotlin, Android Views (XML layouts)
- **Build:** Android Gradle Plugin 9, compileSdk / targetSdk 37, minSdk 24, Java 11, version catalog
- **Firebase** (BoM 32.8.1): Authentication (email + password), Realtime Database, Cloud Messaging
- **Agora RTC SDK** (4.x): voice and video calls
- **CameraX**: the story camera (photos and videos)
- **AndroidX**: AppCompat, RecyclerView, Core KTX, Activity Result APIs
- **Espresso + AndroidX Test**: instrumented tests

Package: `com.teamsupernova.i230853_i230707`

---

## Getting started

1. Clone the repository and open it in Android Studio.
2. **Firebase** – `app/google-services.json` belongs to the Firebase project `kinnect-784e4`
   (Authentication with Email/Password and the Realtime Database are switched on there).
   To use your own project, replace this file and paste the [Firebase rules](#firebase-rules).
3. **Push notifications** – download a service-account key from
   *Firebase console → Project settings → Service accounts → Generate new private key*
   and save it as `app/src/main/assets/fcm_service_account.json`.
   This file is listed in `.gitignore` and must never be committed. Without it the app works, just without push notifications.
4. **Calls** – add the Agora project's App ID and Primary Certificate to `local.properties` (also not committed):
   ```properties
   agora.appId=AppID copied from Agora
   agora.appCertificate=Primary Certificate ID copied from Agora
   ```
5. Run the `app` configuration on a phone (Android 7.0+). Use **two phones and two accounts** to try chat, calls,
   presence and notifications between users.

---

## Screens

All 23 screens from `Kinnect_UI.pdf`, plus the extra screens Assignment 2 needed (built in the same design language):

| # | Screen | What it does (with live data) |
|---|---|---|
| 01 | Splash | Shows for 5 seconds, then opens Home if you're signed in, otherwise Log in |
| 02 | Log in | Email + password sign-in; "Recent login" card for the last account on the device |
| 03 | Sign up | Creates the account and saves the user; password strength updates as you type |
| 04 | Home | Create-post bar, live stories row, and the feed of your and your friends' posts, newest first |
| 05 | Reaction picker | Six reactions per post – one per person, can be changed or removed |
| 06 | Comments | Comments, replies, comment likes, photo comments, "Replying to …" / Cancel |
| 07 | Create post | Text (with colour) and up to 10 photos from the Photo picker or the camera |
| 08 | Photo picker | The phone's photos in a grid (runtime permission), single or multiple select |
| 09 | Camera | Live camera: tap for a photo, hold for a video; or pick from the gallery |
| 10 | Story editor | Text label, then share to Your story or Close friends |
| 11 | Story viewer | A friend's stories with progress bars, reactions and replies |
| 12 | Your story | Your stories with who saw them and the hearts they got; delete |
| 13 | Search | Finds people by name or username as you type |
| 14 | Friends | Pending requests (Confirm / Delete) and your friends list |
| 15 | Profile | Your photo, cover, bio, friend count and posts |
| 16 | Edit profile | Photo, cover, name, unique username and bio; also the first-time setup |
| 17 | Other profile | Add friend → Requested → Friends, mutual friends, Message |
| 18 | Notifications | Friend requests, reactions, comments and replies; New / Earlier |
| 19 | Menu | Your profile card, shortcuts, settings, Log out |
| 20 | Chats | Real conversations with last message, time, unread dot and online dots |
| 21 | Chat | Text, photos and shared posts; replies, hearts, edit/delete, "Active now" |
| 22 | Voice call | Real Agora voice call with timer, mute and speaker |
| 23 | Marketplace | Live listings; Sell your own; message the seller |
| + | Post photos | All photos of a post, full screen, swipe between them |
| + | Video call | Real Agora video call: switch camera, camera on/off, mute |
| + | Incoming call | Rings with the caller's picture; Accept / Decline |

Six screens also have a landscape layout (`res/layout-land`): Photo picker, Reaction picker, Story editor,
Story viewer, Your story and Voice call (plus Incoming call in Assignment 2).

---

## Assignment 1 – the front end

**Goal:** rebuild all 23 screens of `Kinnect_UI.pdf` pixel-for-pixel with working navigation.

- Layouts built with **LinearLayout** and **RelativeLayout** (no ConstraintLayout), colours and sizes sampled from the design.
- All text in `strings.xml`, all colours in `colors.xml` – no hard-coded values in layouts.
- Shapes, icons and badges drawn as XML drawables (`bg_*`, `ic_*`, `react_*`).
- Edge-to-edge screens with window-insets padding, so nothing sits under the status or navigation bar.
- **Navigation:**
    - Splash opens Log in automatically; Log in leads to Home; "Create new account" leads to Sign up.
    - The five top tabs (Home, Friends, Marketplace, Notifications, Menu) switch screens without stacking copies
      (`FLAG_ACTIVITY_REORDER_TO_FRONT`).
    - Home links to Search, Chats, Create post, Comments, the Reaction picker, the Story viewer, Profile and the Camera.
    - Create post opens the Photo picker and the Camera; the Camera opens the Story editor, which shares to Your story.
    - Search and Friends open Other profile; Profile opens Edit profile; Chats opens a Chat; the phone icon opens Voice call.
    - Back always returns to the previous screen; Log out clears the back stack.
- Data passed between screens with **Intent extras** (e.g. the story or chat being opened).
- Landscape versions for the screens that needed them.

---

## Assignment 2 – the backend

Each feature was committed separately as it was finished.

### Authentication (Splash, Log in, Sign up, Edit profile, Menu)
- Firebase Authentication with email and password.
- Sign up saves the user to the Realtime Database; first-time users must pick a **unique username** and bio in Edit profile
  before reaching Home (usernames are reserved with a transaction under `usernames/`).
- Splash goes straight to Home when already signed in. The Recent login card remembers the last account (SharedPreferences).
- Log out marks you offline, removes this phone's push token, signs out and clears the back stack.

### Profiles, search and friends
- Edit profile: photo and cover (picked or taken with the camera, resized and stored as Base64), name, username, bio.
- Search finds users by name or username as you type (prefix queries on indexed fields).
- Friend requests can be sent, confirmed and deleted from Search, Other profile, Friends and Notifications;
  the button always shows the real state: **Add friend → Requested → Friends**.
- Real friend counts, and mutual friends on another person's profile.

### Posts, reactions and comments
- Posts with text and up to 10 photos; the Home feed shows the multi-photo grid with the **"+N"** overlay.
- The feed shows posts from you and your friends, newest first, updating live.
- Six reactions (Like, Love, Haha, Wow, Sad, Angry): one per person per post, can be changed or removed;
  the summary icons and counts update in real time.
- Comments with replies (threaded), comment likes and photo comments; "Replying to …" with Cancel.

### Stories
- Photo or video stories from the **CameraX** camera or the gallery, with a text label.
- Share to **Your story** (all friends) or **Close friends** (a list you choose).
- Friends' stories appear at the top of Home after "Create story"; they disappear after **24 hours**
  (expired stories are filtered out and deleted).
- Story viewer with progress bars, tap left / right, quick reactions and replies that arrive in the chat.
- Your story shows who has seen each story and the hearts from reactions.

### Messaging
- Chats list real conversations with the last message, time and an unread dot; a badge on the Chats button.
- Send text, photos and **posts** (Share on a post sends it to a friend).
- **Edit or delete your own message within 5 minutes**; after that the options don't appear. Edited messages show "Edited".
- Replies to a message and the **heart reaction** are stored and displayed.
- Seen indicator under your last read message.

### Online / offline status
- Online while the app is on screen, offline when it goes to the background or the connection drops
  (`.info/connected` + `onDisconnect()`), with the last-seen time.
- Green dots in Chats, "Active now" / "Active 5m ago" in a Chat.

### Push notifications (FCM)
- Notifications for new messages (and incoming calls and screenshots), sent with the **FCM HTTP v1 API**.
- The app signs a JWT with the service-account key, swaps it for an OAuth access token and posts to
  `projects/kinnect-784e4/messages:send`. Each user's device token is stored at `users/{uid}/fcmToken`.
- Tapping a notification opens that chat; nothing is shown for the chat that's already open.

### Voice and video calls (Agora)
- The phone and video icons in a Chat start a call; the other person gets the Incoming call screen (or a notification).
- Accept / Decline, 30-second ring timeout (missed call), mute, speaker, switch camera, camera on/off.
- Calls join an Agora channel named after the call; the RTC token is generated in the app from the App ID and certificate.
- Every call is logged (`callLogs/`) and shown in the chat as "Voice call · 02:31" or "Missed voice call".

### Security and privacy
- Taking a screenshot of a chat adds **"Aisha took a screenshot"** to the conversation and notifies the other person
  (screen-capture callback on Android 14+, gallery watcher on older versions).

### Menu and Marketplace
- Menu shows your real name and photo.
- Marketplace shows live listings; **Sell** adds your own (photo, title, price, area);
  tap a listing to message the seller; long-press your own to remove it.

---

## Database structure

Firebase Realtime Database (`kinnect-784e4`). Images are stored as Base64 strings, so the project runs on the free
Spark plan without Cloud Storage; large media live in their own nodes so lists stay light.

```
users/{uid}                 name, username, nameLower, email, bio, photo, online, lastSeen, fcmToken, …
usernames/{username}        uid
covers/{uid}                cover photo
friends/{uid}/{friendUid}   true
friendRequests/{to}/{from}  timestamp        sentRequests/{from}/{to}   timestamp
notifications/{uid}/{id}    type, fromUid, refId, timestamp, read

posts/{postId}              authorUid, text, textColor, imageCount, timestamp, commentCount,
                            reactions/{uid}: like | love | haha | wow | sad | angry
postImages/{postId}/{i}     photo
comments/{postId}/{id}      uid, text, hasImage, parentId, replyToUid, timestamp, likes/{uid}
commentImages/{postId}/{id} photo

stories/{uid}/{storyId}     type, label, audience, allowed/{uid}, parts, createdAt
storyMedia/{storyId}/{i}    photo or video (in parts)
storyThumbs/{storyId}       preview
storyViews/{owner}/{storyId}/{viewer}       time seen
storyReactions/{owner}/{storyId}/{viewer}   reaction
closeFriends/{uid}/{friendUid}              true

userChats/{uid}/{chatId}    otherUid, lastMessage, lastType, lastSender, lastTime, unread, lastRead
messages/{chatId}/{id}      senderUid, type (text | image | post | system | call), text, postId, replyTo,
                            hearts/{uid}, edited, deleted, timestamp
chatImages/{chatId}/{id}    photo

callSessions/{callId}       caller, callee, video, status, createdAt
incomingCalls/{uid}         callId
callLogs/{uid}/{callId}     otherUid, direction, video, status, duration, timestamp

marketplace/{id}            sellerUid, title, price, area, createdAt
marketplaceImages/{id}      photo
```

A chat's id is the two user ids in alphabetical order joined with `_`, so both people share one conversation.

---

## Firebase rules

```json
{
  "rules": {
    ".read": "auth != null",
    ".write": "auth != null",
    "users": { ".indexOn": ["nameLower", "username", "createdAt"] },
    "notifications": { "$uid": { ".indexOn": ["read"] } },
    "posts": { ".indexOn": ["timestamp"] }
  }
}
```

---

## Tests

`app/src/androidTest/.../KinnectBackendTest.kt` – two Espresso tests of workflows that go through Firebase:

1. **`logIn_withEmailAndPassword_opensHome`** – types the test account into Log in, taps Log in, and checks that
   Firebase signed in and the Home feed appeared.
2. **`createPost_isSavedInRealtimeDatabase`** – writes a post on Create post, finds it in the Realtime Database,
   then deletes it.

Run them by right-clicking `KinnectBackendTest` → **Run**, with an unlocked phone or emulator. They need a test account
(`TEST_EMAIL` / `TEST_PASSWORD` at the top of the file) that has finished profile setup.
Some Xiaomi phones (MIUI / HyperOS) block test tools from opening the app; on those turn on
*Developer options → USB debugging (Security settings)* and turn off *MIUI optimization*, or use another device.

---

## Project structure

```
app/src/main/java/com/teamsupernova/i230853_i230707/
├── *Activity.kt          one per screen
├── *Adapter.kt           RecyclerView adapters (posts, comments, chats, messages, notifications, …)
├── Session, TabBar       shared screen helpers (top tabs, badges, sign-in routing)
├── ImageUtils            resize / Base64 / cache for all photos
├── Friends, NotificationStore, Reactions, Comment, Story, Chat, Calls, Listing
│                         models + database code for each feature
├── StoryPlayer           plays stories with progress bars
├── CallController, AgoraToken   Agora calls
├── Push, KinnectMessagingService  FCM sending and receiving
├── ScreenshotWatcher     screenshot detection
└── KinnectApp            online / offline status and incoming-call watcher
app/src/main/res/
├── layout/, layout-land/ screens and list rows
├── drawable/             shapes, icons, reaction faces
└── values/               strings, colours, themes
```

---

## Notes and known limits

- **Secrets:** `fcm_service_account.json` and `local.properties` (Agora certificate) are kept out of git.
  Because pushes are sent and call tokens are made inside the app, these secrets are built into the APK –
  fine for a course project, but a real app would do both on a server.
- Media is stored as Base64 in the Realtime Database, so videos are limited to about 15 seconds / 8 MB.
- Not implemented (they show a message): Live, Boomerang, Notes, Groups, Events, Memories, voice clips.
- Two devices are needed to demo messaging, calls, presence and notifications between users.