package com.byteurl.identity.application;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("byteurl.identity")
public record VerificationProperties(Duration verificationTokenTtl, Duration resendCooldown) {

    public VerificationProperties {
        if (verificationTokenTtl == null) {
            verificationTokenTtl = Duration.ofHours(24);
        }
        if (resendCooldown == null) {
            resendCooldown = Duration.ofSeconds(60);
        }
    }
}
