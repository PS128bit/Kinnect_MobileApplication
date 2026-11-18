-- Run once on a database created from the first schema.sql (before steps 5–9).
-- phpMyAdmin → kinnect → SQL tab → paste → Go. (A fresh install from schema.sql already has all of this.)
USE kinnect;

ALTER TABLE messages ADD COLUMN IF NOT EXISTS thumb VARCHAR(255) NULL AFTER media;
ALTER TABLE messages DROP COLUMN IF EXISTS heart;

CREATE TABLE IF NOT EXISTS message_hearts (
    message_id CHAR(36) NOT NULL,
    user_id    CHAR(36) NOT NULL,
    created_at BIGINT   NOT NULL,
    PRIMARY KEY (message_id, user_id),
    CONSTRAINT fk_message_hearts_message FOREIGN KEY (message_id) REFERENCES messages (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
