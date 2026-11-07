package com.byteurl.identity.application;

import com.byteurl.identity.UserStatus;
import com.byteurl.identity.persistence.EmailVerificationEntity;
import com.byteurl.identity.persistence.EmailVerificationRepository;
import com.byteurl.identity.persistence.UserEntity;
import com.byteurl.identity.persistence.UserRepository;
import com.byteurl.notification.EmailMessage;
import com.byteurl.notification.EmailService;
import com.byteurl.notification.EmailTemplate;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class RegistrationService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final EmailVerificationRepository verificationRepository;
    private final EmailService emailService;
    private final VerificationProperties verificationProperties;

    public RegistrationService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            Clock clock,
            EmailVerificationRepository verificationRepository,
            EmailService emailService,
            VerificationProperties verificationProperties) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.verificationRepository = verificationRepository;
        this.emailService = emailService;
        this.verificationProperties = verificationProperties;
    }

    @Transactional
    public void register(String email, String password) {
        String normalizedEmail = EmailNormalizer.normalize(email);
        PasswordPolicy.validate(password);
        userRepository.insertIfEmailAbsent(
                normalizedEmail, passwordEncoder.encode(password), clock.instant());
        UserEntity user = userRepository.findByEmail(normalizedEmail).orElseThrow();
        if (user.status() == UserStatus.PENDING_VERIFICATION) {
            issueVerificationIfAllowed(user);
        }
    }

    @Transactional
    public void resendVerification(String email) {
        UserEntity user = userRepository.findByEmail(EmailNormalizer.normalize(email)).orElse(null);
        if (user != null && user.status() == UserStatus.PENDING_VERIFICATION) {
            issueVerificationIfAllowed(user);
        }
    }

    private boolean issueVerificationIfAllowed(UserEntity user) {
        Instant now = clock.instant();
        if (verificationRepository
                .findTopByUserIdOrderByCreatedAtDesc(user.id())
                .filter(
                        previous ->
                                now.isBefore(
                                        previous.createdAt()
                                                .plus(verificationProperties.resendCooldown())))
                .isPresent()) {
            return false;
        }
        String rawToken = VerificationTokenService.generate();
        verificationRepository.deleteUnusedByUserId(user.id());
        verificationRepository.save(
                new EmailVerificationEntity(
                        user.id(),
                        VerificationTokenService.hash(rawToken),
                        now.plus(verificationProperties.verificationTokenTtl()),
                        now));
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        emailService.send(
                                new EmailMessage(
                                        user.email(),
                                        EmailTemplate.VERIFY_EMAIL,
                                        Map.of("token", rawToken)));
                    }
                });
        return true;
    }
}
