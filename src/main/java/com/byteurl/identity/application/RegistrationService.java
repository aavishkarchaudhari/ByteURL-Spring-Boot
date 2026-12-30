package com.byteurl.identity.application;

import com.byteurl.identity.persistence.UserRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class RegistrationService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    @Transactional
    public void register(String email, String password) {
        String normalizedEmail = EmailNormalizer.normalize(email);
        PasswordPolicy.validate(password);
        userRepository.insertIfEmailAbsent(
                normalizedEmail, passwordEncoder.encode(password), clock.instant());
    }
}
