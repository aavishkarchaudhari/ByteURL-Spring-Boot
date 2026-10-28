package com.byteurl.notification.application;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("byteurl.notification")
public record NotificationProperties(
        @NotBlank @Email String fromAddress,
        @NotBlank String fromName,
        @NotBlank
                @Pattern(
                        regexp = "https?://[^\\s/$.?#].[^\\s]*",
                        message = "must be an HTTP or HTTPS URL")
                String frontendBaseUrl) {}
