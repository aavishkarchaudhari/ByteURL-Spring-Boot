package com.byteurl.identity.web;

import com.byteurl.identity.application.EmailNormalizer;
import com.byteurl.identity.application.PasswordResetService;
import com.byteurl.shared.rate_limit.RateLimiter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class PasswordResetController {

    private final PasswordResetService passwordReset;
    private final RateLimiter rateLimiter;

    public PasswordResetController(PasswordResetService passwordReset, RateLimiter rateLimiter) {
        this.passwordReset = passwordReset;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Request a password reset email")
    @ApiResponses({
        @ApiResponse(responseCode = "202", description = "Request accepted"),
        @ApiResponse(responseCode = "400", ref = "#/components/responses/BadRequest"),
        @ApiResponse(responseCode = "429", ref = "#/components/responses/AuthRateLimited")
    })
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            content =
                    @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = "{\"email\":\"user@example.com\"}")))
    public ResponseEntity<Void> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request, HttpServletRequest http) {
        rateLimiter.check("forgot-password-ip", http.getRemoteAddr());
        rateLimiter.check("forgot-password-email", EmailNormalizer.normalize(request.email()));
        passwordReset.forgotPassword(request.email());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Set a new password using a reset token")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Password changed"),
        @ApiResponse(
                responseCode = "400",
                ref = "#/components/responses/InvalidPasswordResetToken"),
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
                                                    "{\"token\":\"base64url-token\",\"newPassword\":\"a long new passphrase\"}")))
    public ResponseEntity<Void> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request, HttpServletRequest http) {
        rateLimiter.check("reset-password-ip", http.getRemoteAddr());
        passwordReset.resetPassword(request.token(), request.newPassword());
        return ResponseEntity.noContent().build();
    }

    public record ForgotPasswordRequest(@NotBlank @Email String email) {}

    public record ResetPasswordRequest(
            @NotBlank String token, @NotBlank @Size(min = 10, max = 128) String newPassword) {
        @Override
        public String toString() {
            return "ResetPasswordRequest[token=<redacted>, newPassword=<redacted>]";
        }
    }
}
