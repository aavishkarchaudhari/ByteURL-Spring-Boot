CREATE TABLE event_publication (
    id UUID NOT NULL,
    completion_date TIMESTAMPTZ,
    event_type VARCHAR(255) NOT NULL,
    listener_id VARCHAR(255) NOT NULL,
    publication_date TIMESTAMPTZ NOT NULL,
    serialized_event TEXT NOT NULL,
    event_configuration VARCHAR(255) NOT NULL,
    CONSTRAINT pk_event_publication PRIMARY KEY (id)
);

CREATE INDEX idx_event_publication_by_completion
    ON event_publication (completion_date);
