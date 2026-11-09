package com.byteurl.identity.application;

import com.byteurl.identity.persistence.PasswordResetTokenEntity;
import com.byteurl.identity.persistence.PasswordResetTokenRepository;
import com.byteurl.identity.persistence.RefreshTokenRepository;
import com.byteurl.identity.persistence.UserEntity;
import com.byteurl.identity.persistence.UserRepository;
import com.byteurl.notification.EmailMessage;
import com.byteurl.notification.EmailService;
import com.byteurl.notification.EmailTemplate;
import com.byteurl.shared.BadRequestException;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class PasswordResetService {

    private static final Duration RESET_TOKEN_TTL = Duration.ofMinutes(30);
    private static final Duration RESET_EMAIL_COOLDOWN = Duration.ofSeconds(60);
    private static final String INVALID_TOKEN_CODE = "AUTH_RESET_TOKEN_INVALID";
    private static final String INVALID_TOKEN_DETAIL = "Password reset token is invalid.";

    private final UserRepository users;
    private final PasswordResetTokenRepository tokens;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final Clock clock;

    public PasswordResetService(
            UserRepository users,
            PasswordResetTokenRepository tokens,
            RefreshTokenRepository refreshTokens,
            PasswordEncoder passwordEncoder,
            EmailService emailService,
            Clock clock) {
        this.users = users;
        this.tokens = tokens;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.emailService = emailService;
        this.clock = clock;
    }

    @Transactional
    public void forgotPassword(String email) {
        String normalizedEmail = EmailNormalizer.normalize(email);
        UserEntity user = users.findActiveByEmailForUpdate(normalizedEmail).orElse(null);
        String rawToken = VerificationTokenService.generate();
        byte[] tokenHash = VerificationTokenService.hash(rawToken);
        var now = clock.instant();

        if (user == null) return;

        boolean coolingDown =
                tokens.findTopByUserIdOrderByCreatedAtDesc(user.id())
                        .filter(previous -> isInEmailCooldown(previous.createdAt(), now))
                        .isPresent();
        if (coolingDown) return;

        tokens.invalidateUnusedForUser(user.id(), now);
        tokens.saveAndFlush(
                new PasswordResetTokenEntity(user.id(), tokenHash, now.plus(RESET_TOKEN_TTL), now));
        afterCommit(
                () ->
                        emailService.send(
                                new EmailMessage(
                                        user.email(),
                                        EmailTemplate.PASSWORD_RESET,
                                        Map.of("name", user.email(), "token", rawToken))));
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        PasswordPolicy.validate(newPassword);
        var now = clock.instant();
        byte[] tokenHash = VerificationTokenService.hash(rawToken);
        PasswordResetTokenEntity token =
                tokens.findByTokenHash(tokenHash)
                        .filter(found -> isValid(found, rawToken, now))
                        .orElseThrow(PasswordResetService::invalidToken);

        if (tokens.consume(token.id(), now) != 1) throw invalidToken();
        UserEntity user =
                users.findById(token.userId()).orElseThrow(PasswordResetService::invalidToken);
        if (users.updatePasswordHash(user.id(), passwordEncoder.encode(newPassword), now) != 1)
            throw invalidToken();
        tokens.invalidateOtherUnusedForUser(user.id(), token.id(), now);
        refreshTokens.revokeAllForUser(user.id(), now);

        String changedAt =
                DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(now.atOffset(ZoneOffset.UTC));
        afterCommit(
                () ->
                        emailService.send(
                                new EmailMessage(
                                        user.email(),
                                        EmailTemplate.PASSWORD_CHANGED,
                                        Map.of("changedAt", changedAt))));
    }

    private static BadRequestException invalidToken() {
        return new BadRequestException(INVALID_TOKEN_CODE, INVALID_TOKEN_DETAIL);
    }

    static boolean isValid(PasswordResetTokenEntity token, String rawToken, java.time.Instant now) {
        return token.usedAt() == null
                && now.isBefore(token.expiresAt())
                && VerificationTokenService.matches(rawToken, token.tokenHash());
    }

    static boolean isInEmailCooldown(java.time.Instant lastSentAt, java.time.Instant now) {
        return now.isBefore(lastSentAt.plus(RESET_EMAIL_COOLDOWN));
    }

    private static void afterCommit(Runnable action) {
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        action.run();
                    }
                });
    }
}
