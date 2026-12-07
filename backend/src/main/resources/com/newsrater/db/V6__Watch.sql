-- Schema watch. Hibernate does not map it. Performance clips only:
-- no story, no outlet lean, and no cluster membership.

CREATE SCHEMA IF NOT EXISTS watch;

CREATE TABLE watch.clip (
    video_id VARCHAR(32) PRIMARY KEY,
    series_code VARCHAR(64) NOT NULL,
    title VARCHAR(4000) NOT NULL,
    watch_url VARCHAR(2000) NOT NULL,
    image_url VARCHAR(2000),
    published_at TIMESTAMP(6) WITH TIME ZONE
);
