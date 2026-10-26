package com.byteurl.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("byteurl")
public record ByteUrlProperties(
        @NotBlank
                @Pattern(
                        regexp = "https?://[^\\s/$.?#].[^\\s]*",
                        message = "must be an HTTP or HTTPS URL")
                String shortBaseUrl) {}
