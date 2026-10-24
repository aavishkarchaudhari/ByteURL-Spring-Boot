ALTER TABLE event_publication
    ADD COLUMN completion_attempts INTEGER NOT NULL DEFAULT 0;
