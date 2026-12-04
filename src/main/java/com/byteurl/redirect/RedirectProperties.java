package com.byteurl.redirect;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("byteurl.redirect")
public record RedirectProperties(Cache cache) {

    public RedirectProperties {
        cache = cache == null ? new Cache(null, 10_000, null, null) : cache;
    }

    public record Cache(Duration l1Ttl, long l1MaxSize, Duration l2Ttl, Duration negativeTtl) {
        public Cache {
            l1Ttl = l1Ttl == null ? Duration.ofSeconds(30) : l1Ttl;
            if (l1MaxSize < 1) {
                throw new IllegalArgumentException(
                        "byteurl.redirect.cache.l1-max-size must be >= 1");
            }
            l2Ttl = l2Ttl == null ? Duration.ofMinutes(5) : l2Ttl;
            negativeTtl = negativeTtl == null ? Duration.ofSeconds(60) : negativeTtl;
            if (!l1Ttl.isPositive() || !l2Ttl.isPositive() || !negativeTtl.isPositive()) {
                throw new IllegalArgumentException("Redirect cache TTLs must be positive");
            }
        }
    }
}
