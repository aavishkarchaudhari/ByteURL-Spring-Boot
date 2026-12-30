package com.byteurl.shared.rate_limit;

import java.time.Duration;
import lombok.Getter;
import lombok.experimental.Accessors;

@Getter
@Accessors(fluent = true)
public class RateLimitExceededException extends RuntimeException {
    private final Duration retryAfter;

    public RateLimitExceededException(Duration retryAfter) {
        super("Too many authentication requests.");
        this.retryAfter = retryAfter;
    }
}
