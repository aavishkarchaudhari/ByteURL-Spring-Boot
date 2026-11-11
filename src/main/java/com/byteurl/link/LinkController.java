package com.byteurl.link;

import com.byteurl.shared.rate_limit.RateLimiter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/links")
@SecurityRequirement(name = "bearerAuth")
public class LinkController {
    private final LinkOperations service;
    private final RateLimiter rateLimiter;

    public LinkController(LinkOperations service, RateLimiter rateLimiter) {
        this.service = service;
        this.rateLimiter = rateLimiter;
    }

    @PostMapping
    @Operation(
            summary = "Create a short link",
            description = "Creates a user-owned short link. Codes are assigned by ByteURL.")
    @ApiResponse(
            responseCode = "201",
            description = "Link created",
            content =
                    @Content(
                            schema = @Schema(implementation = LinkDtos.Response.class),
                            examples =
                                    @ExampleObject(
                                            value =
                                                    "{\"code\":\"4fG7Aq2\",\"shortUrl\":\"https://sho.rt/4fG7Aq2\",\"destinationUrl\":\"https://example.com/article\",\"status\":\"ACTIVE\"}")))
    @ApiResponse(responseCode = "400", ref = "#/components/responses/BadRequest")
    @ApiResponse(responseCode = "401", ref = "#/components/responses/Unauthorized")
    @ApiResponse(responseCode = "409", ref = "#/components/responses/LinkLimitReached")
    @ApiResponse(responseCode = "429", ref = "#/components/responses/AuthRateLimited")
    public ResponseEntity<LinkDtos.Response> create(
            @AuthenticationPrincipal Jwt principal,
            @Valid @RequestBody LinkDtos.CreateRequest request) {
        UUID owner = userId(principal);
        rateLimiter.check("link-mutation", owner.toString());
        LinkDtos.Response response = service.create(owner, request);
        return ResponseEntity.created(URI.create(response.shortUrl())).body(response);
    }

    @GetMapping
    @Operation(
            summary = "List your links",
            description =
                    "Returns links owned by the authenticated user. Default ordering is newest first.")
    @ApiResponse(
            responseCode = "200",
            description = "Page of links",
            content = @Content(schema = @Schema(implementation = LinkDtos.PageResponse.class)))
    @ApiResponse(responseCode = "400", ref = "#/components/responses/BadRequest")
    @ApiResponse(responseCode = "401", ref = "#/components/responses/Unauthorized")
    public LinkDtos.PageResponse list(
            @AuthenticationPrincipal Jwt principal,
            @Parameter(example = "0") @RequestParam(defaultValue = "0") int page,
            @Parameter(example = "20") @RequestParam(defaultValue = "20") int size,
            @Parameter(example = "createdAt") @RequestParam(defaultValue = "createdAt")
                    String sortBy,
            @Parameter(example = "desc") @RequestParam(defaultValue = "desc") String direction,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String q) {
        return service.list(userId(principal), page, size, sortBy, direction, status, q);
    }

    @GetMapping("/{id}")
    @Operation(
            summary = "Get a link",
            description = "Returns a link only when it belongs to the authenticated user.")
    @ApiResponse(
            responseCode = "200",
            description = "Link",
            content = @Content(schema = @Schema(implementation = LinkDtos.Response.class)))
    @ApiResponse(responseCode = "401", ref = "#/components/responses/Unauthorized")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    public LinkDtos.Response get(@AuthenticationPrincipal Jwt principal, @PathVariable UUID id) {
        return service.get(userId(principal), id);
    }

    @PatchMapping("/{id}")
    @Operation(
            summary = "Update a link",
            description =
                    "Changes the destination, title, expiry, or lifecycle status. The generated code is immutable.")
    @ApiResponse(
            responseCode = "200",
            description = "Updated link",
            content = @Content(schema = @Schema(implementation = LinkDtos.Response.class)))
    @ApiResponse(responseCode = "400", ref = "#/components/responses/BadRequest")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    @ApiResponse(responseCode = "401", ref = "#/components/responses/Unauthorized")
    @ApiResponse(responseCode = "429", ref = "#/components/responses/AuthRateLimited")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            content =
                    @Content(
                            mediaType = "application/json",
                            examples =
                                    @ExampleObject(
                                            value =
                                                    "{\"title\":\"Updated title\",\"status\":\"DISABLED\",\"expiresAt\":null}")))
    public LinkDtos.Response patch(
            @AuthenticationPrincipal Jwt principal,
            @PathVariable UUID id,
            @RequestBody JsonNode patch) {
        UUID owner = userId(principal);
        rateLimiter.check("link-mutation", owner.toString());
        return service.patch(owner, id, patch);
    }

    @DeleteMapping("/{id}")
    @Operation(
            summary = "Delete a link",
            description = "Soft-deletes a link. Its code remains permanently reserved.")
    @ApiResponse(responseCode = "204", description = "Link deleted")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    @ApiResponse(responseCode = "401", ref = "#/components/responses/Unauthorized")
    @ApiResponse(responseCode = "429", ref = "#/components/responses/AuthRateLimited")
    public ResponseEntity<Void> delete(
            @AuthenticationPrincipal Jwt principal, @PathVariable UUID id) {
        UUID owner = userId(principal);
        rateLimiter.check("link-mutation", owner.toString());
        service.delete(owner, id);
        return ResponseEntity.noContent().build();
    }

    private static UUID userId(Jwt principal) {
        String subject =
                java.util.Objects.requireNonNull(principal, "JWT principal is required")
                        .getSubject();
        return UUID.fromString(
                java.util.Objects.requireNonNull(subject, "JWT subject is required"));
    }
}
