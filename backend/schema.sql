-- Kinnect — MySQL / MariaDB schema
-- Import once in phpMyAdmin (Import tab) or: mysql -u root < schema.sql
-- Ids are UUIDs (36 chars). Entities created on the phone use the phone's UUID, so a retried upload
-- can never create a second copy. All times are Unix milliseconds (same as System.currentTimeMillis()).

CREATE DATABASE IF NOT EXISTS kinnect CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE kinnect;

-- ---------------------------------------------------------------- people

CREATE TABLE IF NOT EXISTS users (
    id            CHAR(36)     NOT NULL,
    email         VARCHAR(190) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    first_name    VARCHAR(60)  NOT NULL DEFAULT '',
    last_name     VARCHAR(60)  NOT NULL DEFAULT '',
    name          VARCHAR(120) NOT NULL DEFAULT '',
    username      VARCHAR(30)  NULL,
    bio           VARCHAR(300) NOT NULL DEFAULT '',
    website       VARCHAR(190) NOT NULL DEFAULT '',
    phone         VARCHAR(30)  NOT NULL DEFAULT '',
    gender        VARCHAR(20)  NOT NULL DEFAULT '',
    birthday      VARCHAR(20)  NOT NULL DEFAULT '',
    photo         VARCHAR(255) NULL,
    cover         VARCHAR(255) NULL,
    online        TINYINT(1)   NOT NULL DEFAULT 0,
    last_seen     BIGINT       NOT NULL DEFAULT 0,
    created_at    BIGINT       NOT NULL,
    updated_at    BIGINT       NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_users_email (email),
    UNIQUE KEY uq_users_username (username),
    KEY idx_users_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- One row per signed-in device. Only the SHA-256 of the token is stored.
CREATE TABLE IF NOT EXISTS sessions (
    token_hash CHAR(64)  NOT NULL,
    user_id    CHAR(36)  NOT NULL,
    created_at BIGINT    NOT NULL,
    last_used  BIGINT    NOT NULL,
    revoked    TINYINT(1) NOT NULL DEFAULT 0,
    PRIMARY KEY (token_hash),
    KEY idx_sessions_user (user_id),
    CONSTRAINT fk_sessions_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Firebase Cloud Messaging token of each device (push notifications are sent by the server)
CREATE TABLE IF NOT EXISTS fcm_tokens (
    token      VARCHAR(255) NOT NULL,
    user_id    CHAR(36)     NOT NULL,
    updated_at BIGINT       NOT NULL,
    PRIMARY KEY (token),
    KEY idx_fcm_user (user_id),
    CONSTRAINT fk_fcm_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------- friends

CREATE TABLE IF NOT EXISTS friend_requests (
    from_id    CHAR(36) NOT NULL,
    to_id      CHAR(36) NOT NULL,
    created_at BIGINT   NOT NULL,
    PRIMARY KEY (from_id, to_id),
    KEY idx_requests_to (to_id),
    CONSTRAINT fk_requests_from FOREIGN KEY (from_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_requests_to   FOREIGN KEY (to_id)   REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Stored both ways (A→B and B→A) so "my friends" is one simple query
CREATE TABLE IF NOT EXISTS friends (
    user_id    CHAR(36) NOT NULL,
    friend_id  CHAR(36) NOT NULL,
    created_at BIGINT   NOT NULL,
    PRIMARY KEY (user_id, friend_id),
    KEY idx_friends_friend (friend_id),
    CONSTRAINT fk_friends_user   FOREIGN KEY (user_id)   REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_friends_friend FOREIGN KEY (friend_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS close_friends (
    user_id   CHAR(36) NOT NULL,
    friend_id CHAR(36) NOT NULL,
    PRIMARY KEY (user_id, friend_id),
    CONSTRAINT fk_close_user   FOREIGN KEY (user_id)   REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_close_friend FOREIGN KEY (friend_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- type: friend_request | friend_accept | reaction | comment | reply | comment_like | ...
CREATE TABLE IF NOT EXISTS notifications (
    id         CHAR(36)    NOT NULL,
    user_id    CHAR(36)    NOT NULL,
    type       VARCHAR(30) NOT NULL,
    from_id    CHAR(36)    NOT NULL,
    ref_id     VARCHAR(80) NULL,
    created_at BIGINT      NOT NULL,
    is_read    TINYINT(1)  NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY idx_notifications_user (user_id, created_at),
    CONSTRAINT fk_notifications_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_notifications_from FOREIGN KEY (from_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------- posts

CREATE TABLE IF NOT EXISTS posts (
    id         CHAR(36) NOT NULL,
    author_id  CHAR(36) NOT NULL,
    text       TEXT     NOT NULL,
    text_color INT      NULL,
    created_at BIGINT   NOT NULL,
    updated_at BIGINT   NOT NULL,
    PRIMARY KEY (id),
    KEY idx_posts_author (author_id, created_at),
    KEY idx_posts_created (created_at),
    CONSTRAINT fk_posts_author FOREIGN KEY (author_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS post_images (
    post_id CHAR(36)     NOT NULL,
    idx     TINYINT      NOT NULL,
    path    VARCHAR(255) NOT NULL,
    PRIMARY KEY (post_id, idx),
    CONSTRAINT fk_post_images_post FOREIGN KEY (post_id) REFERENCES posts (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- One reaction per user per post: like | love | haha | wow | sad | angry
CREATE TABLE IF NOT EXISTS reactions (
    post_id    CHAR(36)    NOT NULL,
    user_id    CHAR(36)    NOT NULL,
    type       VARCHAR(10) NOT NULL,
    created_at BIGINT      NOT NULL,
    PRIMARY KEY (post_id, user_id),
    CONSTRAINT fk_reactions_post FOREIGN KEY (post_id) REFERENCES posts (id) ON DELETE CASCADE,
    CONSTRAINT fk_reactions_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS comments (
    id          CHAR(36)     NOT NULL,
    post_id     CHAR(36)     NOT NULL,
    user_id     CHAR(36)     NOT NULL,
    parent_id   CHAR(36)     NULL,
    reply_to_id CHAR(36)     NULL,
    text        TEXT         NOT NULL,
    image       VARCHAR(255) NULL,
    created_at  BIGINT       NOT NULL,
    PRIMARY KEY (id),
    KEY idx_comments_post (post_id, created_at),
    CONSTRAINT fk_comments_post FOREIGN KEY (post_id) REFERENCES posts (id) ON DELETE CASCADE,
    CONSTRAINT fk_comments_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS comment_likes (
    comment_id CHAR(36) NOT NULL,
    user_id    CHAR(36) NOT NULL,
    created_at BIGINT   NOT NULL,
    PRIMARY KEY (comment_id, user_id),
    CONSTRAINT fk_comment_likes_comment FOREIGN KEY (comment_id) REFERENCES comments (id) ON DELETE CASCADE,
    CONSTRAINT fk_comment_likes_user    FOREIGN KEY (user_id)    REFERENCES users (id)    ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------- stories

-- type: image | video ; audience: your | close
CREATE TABLE IF NOT EXISTS stories (
    id         CHAR(36)     NOT NULL,
    user_id    CHAR(36)     NOT NULL,
    type       VARCHAR(10)  NOT NULL,
    label      VARCHAR(200) NOT NULL DEFAULT '',
    audience   VARCHAR(10)  NOT NULL DEFAULT 'your',
    media      VARCHAR(255) NOT NULL,
    thumb      VARCHAR(255) NULL,
    created_at BIGINT       NOT NULL,
    PRIMARY KEY (id),
    KEY idx_stories_user (user_id, created_at),
    KEY idx_stories_created (created_at),
    CONSTRAINT fk_stories_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Who may see a Close friends story (copied when it is shared)
CREATE TABLE IF NOT EXISTS story_allowed (
    story_id CHAR(36) NOT NULL,
    user_id  CHAR(36) NOT NULL,
    PRIMARY KEY (story_id, user_id),
    CONSTRAINT fk_story_allowed_story FOREIGN KEY (story_id) REFERENCES stories (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS story_views (
    story_id   CHAR(36) NOT NULL,
    viewer_id  CHAR(36) NOT NULL,
    created_at BIGINT   NOT NULL,
    PRIMARY KEY (story_id, viewer_id),
    CONSTRAINT fk_story_views_story FOREIGN KEY (story_id) REFERENCES stories (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS story_reactions (
    story_id   CHAR(36)    NOT NULL,
    viewer_id  CHAR(36)    NOT NULL,
    type       VARCHAR(10) NOT NULL,
    created_at BIGINT      NOT NULL,
    PRIMARY KEY (story_id, viewer_id),
    CONSTRAINT fk_story_reactions_story FOREIGN KEY (story_id) REFERENCES stories (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------- messaging

-- chat_id = the two user ids sorted and joined with "_"
CREATE TABLE IF NOT EXISTS chat_members (
    chat_id   VARCHAR(80) NOT NULL,
    user_id   CHAR(36)    NOT NULL,
    other_id  CHAR(36)    NOT NULL,
    last_read BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (chat_id, user_id),
    KEY idx_chat_members_user (user_id),
    CONSTRAINT fk_chat_members_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- type: text | image | video | file | post | system | call. thumb = preview picture of a video.
-- updated_at changes on every edit / delete / heart, so the phone can ask "what changed since X"
CREATE TABLE IF NOT EXISTS messages (
    id         CHAR(36)     NOT NULL,
    chat_id    VARCHAR(80)  NOT NULL,
    sender_id  CHAR(36)     NOT NULL,
    type       VARCHAR(10)  NOT NULL DEFAULT 'text',
    text       TEXT         NOT NULL,
    media      VARCHAR(255) NULL,
    thumb      VARCHAR(255) NULL,
    media_name VARCHAR(255) NULL,
    media_size BIGINT       NULL,
    post_id    CHAR(36)     NULL,
    reply_to   CHAR(36)     NULL,
    edited     TINYINT(1)   NOT NULL DEFAULT 0,
    deleted    TINYINT(1)   NOT NULL DEFAULT 0,
    created_at BIGINT       NOT NULL,
    updated_at BIGINT       NOT NULL,
    PRIMARY KEY (id),
    KEY idx_messages_chat_created (chat_id, created_at),
    KEY idx_messages_chat_updated (chat_id, updated_at),
    CONSTRAINT fk_messages_sender FOREIGN KEY (sender_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- The heart reaction on a message (either person can heart it)
CREATE TABLE IF NOT EXISTS message_hearts (
    message_id CHAR(36) NOT NULL,
    user_id    CHAR(36) NOT NULL,
    created_at BIGINT   NOT NULL,
    PRIMARY KEY (message_id, user_id),
    CONSTRAINT fk_message_hearts_message FOREIGN KEY (message_id) REFERENCES messages (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Call signalling + call log. status: ringing | accepted | declined | missed | ended | cancelled
CREATE TABLE IF NOT EXISTS calls (
    id          CHAR(36)    NOT NULL,
    caller_id   CHAR(36)    NOT NULL,
    callee_id   CHAR(36)    NOT NULL,
    video       TINYINT(1)  NOT NULL DEFAULT 0,
    status      VARCHAR(12) NOT NULL DEFAULT 'ringing',
    created_at  BIGINT      NOT NULL,
    answered_at BIGINT      NULL,
    ended_at    BIGINT      NULL,
    duration    INT         NOT NULL DEFAULT 0,
    updated_at  BIGINT      NOT NULL,
    PRIMARY KEY (id),
    KEY idx_calls_callee (callee_id, status),
    KEY idx_calls_caller (caller_id, created_at),
    CONSTRAINT fk_calls_caller FOREIGN KEY (caller_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_calls_callee FOREIGN KEY (callee_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------- marketplace

CREATE TABLE IF NOT EXISTS listings (
    id         CHAR(36)     NOT NULL,
    seller_id  CHAR(36)     NOT NULL,
    title      VARCHAR(120) NOT NULL,
    price      VARCHAR(30)  NOT NULL,
    area       VARCHAR(80)  NOT NULL DEFAULT '',
    image      VARCHAR(255) NULL,
    created_at BIGINT       NOT NULL,
    PRIMARY KEY (id),
    KEY idx_listings_created (created_at),
    CONSTRAINT fk_listings_seller FOREIGN KEY (seller_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------- offline sync

-- Every queued action from the phone carries a UUID (action_id). The first successful reply is kept here,
-- and a repeat of the same action gets that reply back instead of being run twice.
CREATE TABLE IF NOT EXISTS processed_actions (
    action_id  CHAR(36)   NOT NULL,
    user_id    CHAR(36)   NOT NULL,
    response   MEDIUMTEXT NOT NULL,
    created_at BIGINT     NOT NULL,
    PRIMARY KEY (action_id, user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
