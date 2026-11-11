package com.byteurl.link;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class LinkDtos {
    private LinkDtos() {}

    public record CreateRequest(
            @NotBlank @Schema(example = "https://example.com/article") String destinationUrl,
            @Size(max = 120) @Schema(example = "Product launch") String title,
            @Schema(example = "2027-01-01T00:00:00Z") String expiresAt) {}

    public record Response(
            UUID id,
            String code,
            String shortUrl,
            String destinationUrl,
            String title,
            LinkStatus status,
            Instant expiresAt,
            Instant createdAt,
            Instant updatedAt) {}

    public record PageResponse(
            List<Response> content, int page, int size, long totalElements, int totalPages) {
        public PageResponse {
            content = List.copyOf(content);
        }
    }
}
