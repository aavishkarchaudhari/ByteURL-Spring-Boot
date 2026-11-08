package com.byteurl.identity.application;

import com.byteurl.identity.UserStatus;
import com.byteurl.identity.persistence.UserEntity;
import com.byteurl.identity.persistence.UserRepository;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthenticationService {
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final String dummyPasswordHash;
    private final AccessTokenService accessTokens;
    private final RefreshTokenService refreshTokens;

    public AuthenticationService(
            UserRepository users,
            PasswordEncoder passwordEncoder,
            AccessTokenService accessTokens,
            RefreshTokenService refreshTokens) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.accessTokens = accessTokens;
        this.refreshTokens = refreshTokens;
        this.dummyPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public LoginResult login(String email, String password, String userAgent) {
        String normalized = EmailNormalizer.normalize(email);
        UserEntity user = users.findByEmail(normalized).orElse(null);
        if (user == null) {
            passwordEncoder.matches(password, dummyPasswordHash);
            return LoginResult.invalid();
        }
        if (!passwordEncoder.matches(password, user.passwordHash())) return LoginResult.invalid();
        if (user.status() == UserStatus.PENDING_VERIFICATION) return LoginResult.unverified();
        if (user.status() == UserStatus.DISABLED) return LoginResult.invalid();
        return LoginResult.success(
                user.id(),
                accessTokens.issue(user.id()),
                refreshTokens.issue(user.id(), userAgent));
    }

    public Optional<LoginResult> refresh(String raw, String userAgent) {
        return refreshTokens
                .rotate(raw, userAgent)
                .map(
                        rotation ->
                                new LoginResult(
                                        true,
                                        false,
                                        rotation.userId(),
                                        accessTokens.issue(rotation.userId()),
                                        rotation.refreshToken()));
    }

    public void logout(String raw) {
        refreshTokens.logout(raw);
    }

    public void logoutAll(UUID userId) {
        refreshTokens.logoutAll(userId);
    }

    @Transactional(readOnly = true)
    public AccountDetails account(UUID userId) {
        UserEntity user = users.findById(userId).orElseThrow();
        return new AccountDetails(user.id(), user.email(), user.status().name(), user.createdAt());
    }

    public record AccountDetails(
            UUID id, String email, String status, java.time.Instant createdAt) {}

    public record LoginResult(
            boolean authenticated,
            boolean emailNotVerified,
            UUID userId,
            AccessTokenService.IssuedAccessToken accessToken,
            String refreshToken) {
        static LoginResult invalid() {
            return new LoginResult(false, false, null, null, null);
        }

        static LoginResult unverified() {
            return new LoginResult(false, true, null, null, null);
        }

        static LoginResult success(
                UUID id, AccessTokenService.IssuedAccessToken access, String refresh) {
            return new LoginResult(true, false, id, access, refresh);
        }
    }
}
