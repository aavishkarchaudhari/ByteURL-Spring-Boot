CREATE TABLE click_events (
    id UUID PRIMARY KEY,
    link_id UUID NOT NULL REFERENCES links(id) ON DELETE CASCADE,
    occurred_at TIMESTAMPTZ NOT NULL,
    referrer VARCHAR(200),
    user_agent VARCHAR(200)
);

CREATE INDEX click_events_link_occurred_at_idx ON click_events (link_id, occurred_at DESC);
CREATE INDEX click_events_occurred_at_idx ON click_events (occurred_at);
