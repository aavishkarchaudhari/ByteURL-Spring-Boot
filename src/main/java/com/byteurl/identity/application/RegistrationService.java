package com.byteurl.identity.application;

import com.byteurl.identity.persistence.UserRepository;
import java.time.Clock;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RegistrationService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public RegistrationService(
            UserRepository userRepository, PasswordEncoder passwordEncoder, Clock clock) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    @Transactional
    public void register(String email, String password) {
        String normalizedEmail = EmailNormalizer.normalize(email);
        PasswordPolicy.validate(password);
        userRepository.insertIfEmailAbsent(
                normalizedEmail, passwordEncoder.encode(password), clock.instant());
    }
}
