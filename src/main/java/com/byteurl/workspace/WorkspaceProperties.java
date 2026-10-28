package com.byteurl.workspace;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("byteurl.workspace")
public record WorkspaceProperties(
        @NotBlank
                @Pattern(
                        regexp = "https?://[^\\s/$.?#].[^\\s]*",
                        message = "must be an HTTP or HTTPS URL")
                String frontendBaseUrl) {}
