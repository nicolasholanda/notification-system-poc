CREATE TABLE notification (
    id           UUID         PRIMARY KEY,
    recipient_id VARCHAR(64)  NOT NULL,
    event_type   VARCHAR(64)  NOT NULL,
    title        VARCHAR(200) NOT NULL,
    body         VARCHAR(4000) NOT NULL,
    status       VARCHAR(32)  NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL,
    updated_at   TIMESTAMPTZ  NOT NULL
);

CREATE INDEX ix_notification_recipient ON notification (recipient_id, created_at DESC);
CREATE INDEX ix_notification_status ON notification (status);

CREATE TABLE delivery_attempt (
    id              UUID         PRIMARY KEY,
    notification_id UUID         NOT NULL REFERENCES notification (id) ON DELETE CASCADE,
    channel         VARCHAR(16)  NOT NULL,
    destination     VARCHAR(320) NOT NULL,
    status          VARCHAR(16)  NOT NULL,
    attempt_count   INTEGER      NOT NULL DEFAULT 0,
    last_error      VARCHAR(500),
    next_attempt_at TIMESTAMPTZ,
    delivered_at    TIMESTAMPTZ,
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NOT NULL,
    version         BIGINT       NOT NULL DEFAULT 0
);

CREATE INDEX ix_delivery_attempt_notification ON delivery_attempt (notification_id);
CREATE INDEX ix_delivery_attempt_status ON delivery_attempt (status);
CREATE INDEX ix_delivery_attempt_retry ON delivery_attempt (next_attempt_at)
    WHERE next_attempt_at IS NOT NULL;

CREATE TABLE outbox_event (
    id           UUID          PRIMARY KEY,
    aggregate_id UUID          NOT NULL,
    attempt_id   UUID          NOT NULL,
    payload      VARCHAR(8000) NOT NULL,
    created_at   TIMESTAMPTZ   NOT NULL,
    published_at TIMESTAMPTZ
);

CREATE INDEX ix_outbox_event_unpublished ON outbox_event (created_at)
    WHERE published_at IS NULL;

CREATE TABLE user_preference (
    id           UUID         PRIMARY KEY,
    recipient_id VARCHAR(64)  NOT NULL,
    channel      VARCHAR(16)  NOT NULL,
    destination  VARCHAR(320) NOT NULL,
    enabled      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMPTZ  NOT NULL,
    updated_at   TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ux_user_preference_recipient_channel UNIQUE (recipient_id, channel)
);

CREATE INDEX ix_user_preference_recipient ON user_preference (recipient_id) WHERE enabled;
