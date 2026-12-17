-- SchedEase schema. All instants are timestamptz (stored in UTC); a meeting's
-- daily rules (day_start/day_end) are wall-clock times in its own time zone.

CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    name          TEXT        NOT NULL,
    email         TEXT        NOT NULL,
    password_hash TEXT        NOT NULL,
    time_zone     TEXT        NOT NULL DEFAULT 'UTC',
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX users_email_lower ON users (lower(email));

-- Only a SHA-256 hash of each session token is stored, so a database leak
-- does not hand out working tokens.
CREATE TABLE sessions (
    token_hash TEXT PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    expires_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE teams (
    id          BIGSERIAL PRIMARY KEY,
    name        TEXT        NOT NULL,
    invite_code TEXT        NOT NULL UNIQUE,
    created_by  BIGINT      NOT NULL REFERENCES users (id),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE team_members (
    team_id   BIGINT      NOT NULL REFERENCES teams (id) ON DELETE CASCADE,
    user_id   BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    joined_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (team_id, user_id)
);

-- Busy times. Only the owner ever sees the title; teammates only see that
-- a time is taken (through the slot finder).
CREATE TABLE busy_events (
    id        BIGSERIAL PRIMARY KEY,
    user_id   BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    title     TEXT        NOT NULL,
    starts_at TIMESTAMPTZ NOT NULL,
    ends_at   TIMESTAMPTZ NOT NULL,
    source    TEXT        NOT NULL CHECK (source IN ('manual', 'ics', 'google')),
    CHECK (ends_at > starts_at)
);
CREATE INDEX busy_events_user_time ON busy_events (user_id, starts_at);

CREATE TABLE meetings (
    id               BIGSERIAL PRIMARY KEY,
    team_id          BIGINT      NOT NULL REFERENCES teams (id) ON DELETE CASCADE,
    title            TEXT        NOT NULL,
    created_by       BIGINT      NOT NULL REFERENCES users (id),
    first_day        DATE        NOT NULL,
    last_day         DATE        NOT NULL,
    day_start        TIME        NOT NULL,
    day_end          TIME        NOT NULL,
    time_zone        TEXT        NOT NULL,
    weekdays_only    BOOLEAN     NOT NULL,
    duration_minutes INT         NOT NULL CHECK (duration_minutes BETWEEN 15 AND 480),
    repeat_weeks     INT         NOT NULL CHECK (repeat_weeks BETWEEN 1 AND 15),
    status           TEXT        NOT NULL CHECK (status IN ('VOTING', 'CONFIRMED', 'NO_COMMON_TIME')),
    starts_at        TIMESTAMPTZ,  -- set once confirmed (first occurrence)
    ends_at          TIMESTAMPTZ,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (last_day >= first_day),
    CHECK (day_end > day_start)
);

-- Candidate slots offered for a round of voting (first occurrence only;
-- weekly repeats follow at the same local time).
CREATE TABLE meeting_slots (
    id         BIGSERIAL PRIMARY KEY,
    meeting_id BIGINT      NOT NULL REFERENCES meetings (id) ON DELETE CASCADE,
    starts_at  TIMESTAMPTZ NOT NULL,
    ends_at    TIMESTAMPTZ NOT NULL
);

-- A member has "responded" once they submit their choices, even if they
-- ticked nothing, so the app knows when everybody has had their say.
CREATE TABLE meeting_responses (
    meeting_id   BIGINT      NOT NULL REFERENCES meetings (id) ON DELETE CASCADE,
    user_id      BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    responded_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (meeting_id, user_id)
);

CREATE TABLE votes (
    slot_id BIGINT NOT NULL REFERENCES meeting_slots (id) ON DELETE CASCADE,
    user_id BIGINT NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    PRIMARY KEY (slot_id, user_id)
);

CREATE TABLE notifications (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    message    TEXT        NOT NULL,
    meeting_id BIGINT REFERENCES meetings (id) ON DELETE CASCADE,
    is_read    BOOLEAN     NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX notifications_user ON notifications (user_id, created_at DESC);
