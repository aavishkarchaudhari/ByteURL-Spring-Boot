package com.byteurl.identity.web;

import com.byteurl.identity.application.EmailVerificationService;
import com.byteurl.identity.application.RegistrationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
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
public class RegistrationController {

    private final RegistrationService registrationService;
    private final EmailVerificationService verificationService;

    public RegistrationController(
            RegistrationService registrationService, EmailVerificationService verificationService) {
        this.registrationService = registrationService;
        this.verificationService = verificationService;
    }

    @PostMapping("/verify-email")
    @Operation(summary = "Verify an email address")
    @ApiResponses({
        @ApiResponse(responseCode = "204", description = "Email verified"),
        @ApiResponse(
                responseCode = "400",
                description = "Invalid verification token",
                content =
                        @Content(
                                mediaType = "application/problem+json",
                                schema = @Schema(ref = "#/components/schemas/ProblemDetails"),
                                examples =
                                        @ExampleObject(
                                                value =
                                                        "{\"code\":\"AUTH_VERIFICATION_TOKEN_INVALID\",\"detail\":\"Verification token is invalid.\"}")))
    })
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            content =
                    @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = "{\"token\":\"base64url-token\"}")))
    ResponseEntity<Void> verify(@Valid @RequestBody VerifyEmailRequest request) {
        verificationService.verify(request.token());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/resend-verification")
    @Operation(summary = "Resend an email verification message")
    @ApiResponses({
        @ApiResponse(responseCode = "202", description = "Request accepted"),
        @ApiResponse(
                responseCode = "400",
                description = "Invalid request",
                content =
                        @Content(
                                mediaType = "application/problem+json",
                                schema = @Schema(ref = "#/components/schemas/ProblemDetails")))
    })
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            content =
                    @Content(
                            mediaType = "application/json",
                            examples = @ExampleObject(value = "{\"email\":\"user@example.com\"}")))
    ResponseEntity<Void> resend(@Valid @RequestBody ResendVerificationRequest request) {
        registrationService.resendVerification(request.email());
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/register")
    @Operation(summary = "Register a user")
    @ApiResponses({
        @ApiResponse(responseCode = "202", description = "Request accepted"),
        @ApiResponse(
                responseCode = "400",
                description = "Validation failed",
                content =
                        @Content(
                                mediaType = "application/problem+json",
                                schema = @Schema(ref = "#/components/schemas/ProblemDetails")))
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
    ResponseEntity<Void> register(@Valid @RequestBody RegisterRequest request) {
        registrationService.register(request.email(), request.password());
        return ResponseEntity.accepted().build();
    }

    record RegisterRequest(
            @NotBlank @Email String email, @NotBlank @Size(min = 10, max = 128) String password) {
        @Override
        public String toString() {
            return "RegisterRequest[email=" + email + ", password=<redacted>]";
        }
    }

    record VerifyEmailRequest(@NotBlank String token) {
        @Override
        public String toString() {
            return "VerifyEmailRequest[token=<redacted>]";
        }
    }

    record ResendVerificationRequest(@NotBlank @Email String email) {}
}
