-- In-app notifications. One row per recipient, so each user reads and dismisses their own copy.
-- The same event is usually also emailed; emailed_at records when that succeeded.
CREATE TABLE notifications (
    id          BIGSERIAL PRIMARY KEY,
    user_id     BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    type        VARCHAR(40) NOT NULL,
    severity    VARCHAR(10) NOT NULL DEFAULT 'INFO',
    title       VARCHAR(200) NOT NULL,
    message     VARCHAR(2000) NOT NULL,
    link        VARCHAR(255),
    read_at     TIMESTAMP,
    emailed_at  TIMESTAMP,
    created_at  TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX idx_notifications_user_created ON notifications(user_id, created_at DESC);
CREATE INDEX idx_notifications_user_unread ON notifications(user_id) WHERE read_at IS NULL;
