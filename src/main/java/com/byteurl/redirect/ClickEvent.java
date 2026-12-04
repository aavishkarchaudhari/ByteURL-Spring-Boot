package com.byteurl.redirect;

import java.time.Instant;
import java.util.UUID;

public record ClickEvent(
        UUID linkId, Instant occurredAt, String referrer, String userAgent, String clientIp) {

    private static final int MAX_HEADER_LENGTH = 200;

    public ClickEvent {
        referrer = truncate(referrer);
        userAgent = truncate(userAgent);
    }

    private static String truncate(String value) {
        if (value == null || value.isBlank()) return null;
        return value.length() <= MAX_HEADER_LENGTH ? value : value.substring(0, MAX_HEADER_LENGTH);
    }

    @Override
    public String toString() {
        return "ClickEvent[linkId="
                + linkId
                + ", occurredAt="
                + occurredAt
                + ", referrer="
                + referrer
                + ", userAgent="
                + userAgent
                + ", clientIp=<redacted>]";
    }
}
