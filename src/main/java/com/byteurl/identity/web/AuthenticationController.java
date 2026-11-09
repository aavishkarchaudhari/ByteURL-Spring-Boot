package com.byteurl.identity.web;

import com.byteurl.identity.application.AuthenticationService;
import com.byteurl.shared.rate_limit.RateLimiter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class AuthenticationController {
    private final AuthenticationService authentication;
    private final RateLimiter rateLimiter;

    public AuthenticationController(AuthenticationService authentication, RateLimiter rateLimiter) {
        this.authentication = authentication;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/auth/login")
    @Operation(summary = "Log in and issue access and refresh tokens")
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Tokens issued",
                content =
                        @Content(
                                mediaType = "application/json",
                                examples =
                                        @ExampleObject(
                                                value =
                                                        "{\"accessToken\":\"eyJ...\",\"tokenType\":\"Bearer\",\"expiresIn\":900,\"refreshToken\":\"opaque-token\"}"))),
        @ApiResponse(responseCode = "401", ref = "#/components/responses/InvalidCredentials"),
        @ApiResponse(responseCode = "403", ref = "#/components/responses/EmailNotVerified"),
        @ApiResponse(responseCode = "429", ref = "#/components/responses/AuthRateLimited")
    })
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            content =
                    @Content(
                            mediaType = "application/json",
                            examples =
                                    @ExampleObject(
                                            value =
                                                    "{\"email\":\"user@example.com\",\"password\":\"correct horse battery\"}")))
    public ResponseEntity<?> login(
            @Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        rateLimiter.check("login-ip", http.getRemoteAddr());
        rateLimiter.check("login-email", request.email().trim().toLowerCase(java.util.Locale.ROOT));
        var result =
                authentication.login(
                        request.email(), request.password(), http.getHeader("User-Agent"));
        if (result.emailNotVerified())
            return problem(
                    http,
                    HttpStatus.FORBIDDEN,
                    "AUTH_EMAIL_NOT_VERIFIED",
                    "Email address has not been verified.");
        if (!result.authenticated())
            return problem(
                    http,
                    HttpStatus.UNAUTHORIZED,
                    "AUTH_INVALID_CREDENTIALS",
                    "Email or password is invalid.");
        return ResponseEntity.ok(
                new TokenResponse(
                        result.accessToken().token(),
                        "Bearer",
                        result.accessToken().expiresIn(),
                        result.refreshToken()));
    }

    @PostMapping("/auth/refresh")
    @Operation(summary = "Rotate a refresh token")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Token rotated"),
        @ApiResponse(responseCode = "401", ref = "#/components/responses/InvalidRefreshToken"),
        @ApiResponse(responseCode = "429", ref = "#/components/responses/AuthRateLimited")
    })
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            content =
                    @Content(
                            mediaType = "application/json",
                            examples =
                                    @ExampleObject(value = "{\"refreshToken\":\"opaque-token\"}")))
    public ResponseEntity<?> refresh(
            @Valid @RequestBody RefreshRequest request, HttpServletRequest http) {
        rateLimiter.check("refresh-ip", http.getRemoteAddr());
        return authentication
                .refresh(request.refreshToken(), http.getHeader("User-Agent"))
                .<ResponseEntity<?>>map(
                        result ->
                                ResponseEntity.ok(
                                        new TokenResponse(
                                                result.accessToken().token(),
                                                "Bearer",
                                                result.accessToken().expiresIn(),
                                                result.refreshToken())))
                .orElseGet(
                        () ->
                                problem(
                                        http,
                                        HttpStatus.UNAUTHORIZED,
                                        "AUTH_REFRESH_TOKEN_INVALID",
                                        "Refresh token is invalid."));
    }

    @PostMapping("/auth/logout")
    @Operation(summary = "Revoke the refresh-token family")
    @ApiResponses({@ApiResponse(responseCode = "204", description = "Logout completed")})
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            content =
                    @Content(
                            mediaType = "application/json",
                            examples =
                                    @ExampleObject(value = "{\"refreshToken\":\"opaque-token\"}")))
    public ResponseEntity<Void> logout(@Valid @RequestBody RefreshRequest request) {
        authentication.logout(request.refreshToken());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/auth/logout-all")
    @Operation(
            summary = "Revoke all refresh tokens for the authenticated user",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "All refresh tokens revoked"),
        @ApiResponse(responseCode = "401", ref = "#/components/responses/Unauthorized")
    })
    public ResponseEntity<Void> logoutAll(@AuthenticationPrincipal Jwt jwt) {
        authentication.logoutAll(authenticatedUserId(jwt));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    @Operation(
            summary = "Get the authenticated user's account details",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
        @ApiResponse(
                responseCode = "200",
                description = "Account details returned",
                content =
                        @Content(
                                mediaType = "application/json",
                                examples =
                                        @ExampleObject(
                                                value =
                                                        "{\"id\":\"019...\",\"email\":\"user@example.com\",\"status\":\"ACTIVE\",\"created_at\":\"2026-11-07T12:00:00Z\"}"))),
        @ApiResponse(responseCode = "401", ref = "#/components/responses/Unauthorized")
    })
    public MeResponse me(@AuthenticationPrincipal Jwt jwt) {
        var user = authentication.account(authenticatedUserId(jwt));
        return new MeResponse(user.id().toString(), user.email(), user.status(), user.createdAt());
    }

    private static UUID authenticatedUserId(Jwt jwt) {
        return UUID.fromString(Objects.requireNonNull(jwt.getSubject(), "JWT subject is required"));
    }

    private static ResponseEntity<Map<String, Object>> problem(
            HttpServletRequest request, HttpStatus status, String code, String detail) {
        String correlationId = MDC.get("correlationId");
        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", "about:blank");
        problem.put("title", status.getReasonPhrase());
        problem.put("status", status.value());
        problem.put("detail", detail);
        problem.put("instance", request.getRequestURI());
        problem.put("code", code);
        problem.put("correlationId", correlationId);
        return ResponseEntity.status(status)
                .header("X-Correlation-Id", correlationId)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {
        @Override
        public String toString() {
            return "LoginRequest[email=" + email + ", password=<redacted>]";
        }
    }

    public record RefreshRequest(@NotBlank String refreshToken) {
        @Override
        public String toString() {
            return "RefreshRequest[refreshToken=<redacted>]";
        }
    }

    public record TokenResponse(
            String accessToken, String tokenType, long expiresIn, String refreshToken) {
        @Override
        public String toString() {
            return "TokenResponse[accessToken=<redacted>, tokenType="
                    + tokenType
                    + ", expiresIn="
                    + expiresIn
                    + ", refreshToken=<redacted>]";
        }
    }

    public record MeResponse(
            String id,
            String email,
            String status,
            @com.fasterxml.jackson.annotation.JsonProperty("created_at") Instant createdAt) {}
}
