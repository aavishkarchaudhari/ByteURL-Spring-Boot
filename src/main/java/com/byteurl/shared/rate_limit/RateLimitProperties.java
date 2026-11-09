package com.byteurl.shared.rate_limit;

import java.time.Duration;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("byteurl.ratelimit")
public record RateLimitProperties(Map<String, Policy> policies) {
    public RateLimitProperties {
        policies = policies == null ? Map.of() : Map.copyOf(policies);
    }

    public record Policy(long capacity, long refillTokens, Duration refillPeriod) {
        public Policy {
            if (capacity < 1
                    || refillTokens < 1
                    || refillPeriod == null
                    || refillPeriod.isZero()
                    || refillPeriod.isNegative()) {
                throw new IllegalArgumentException(
                        "Rate-limit policies require positive capacity and refill values");
            }
        }
    }
}
