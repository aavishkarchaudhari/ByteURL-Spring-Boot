package com.byteurl.identity.application;

import com.byteurl.identity.persistence.EmailVerificationEntity;
import com.byteurl.identity.persistence.EmailVerificationRepository;
import com.byteurl.identity.persistence.UserRepository;
import com.byteurl.shared.BadRequestException;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EmailVerificationService {

    private static final String INVALID_TOKEN = "AUTH_VERIFICATION_TOKEN_INVALID";
    private final EmailVerificationRepository verificationRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    public EmailVerificationService(
            EmailVerificationRepository verificationRepository,
            UserRepository userRepository,
            Clock clock) {
        this.verificationRepository = verificationRepository;
        this.userRepository = userRepository;
        this.clock = clock;
    }

    @Transactional
    public void verify(String rawToken) {
        EmailVerificationEntity verification =
                verificationRepository
                        .findByTokenHash(VerificationTokenService.hash(rawToken))
                        .orElseThrow(this::invalidToken);
        Instant now = clock.instant();
        if (verification.usedAt() != null || !now.isBefore(verification.expiresAt())) {
            throw invalidToken();
        }
        if (userRepository.activatePendingUser(verification.userId(), now) != 1) {
            throw invalidToken();
        }
        verificationRepository.markUsed(verification.id(), now);
    }

    private BadRequestException invalidToken() {
        return new BadRequestException(INVALID_TOKEN, "Verification token is invalid.");
    }
}
