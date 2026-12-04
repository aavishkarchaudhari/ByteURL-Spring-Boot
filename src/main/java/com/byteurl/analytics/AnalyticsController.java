package com.byteurl.analytics;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/links/{id}/analytics")
@SecurityRequirement(name = "bearerAuth")
public class AnalyticsController {

    private final AnalyticsService analytics;

    public AnalyticsController(AnalyticsService analytics) {
        this.analytics = analytics;
    }

    @GetMapping("/totals")
    @Operation(
            summary = "Get link click totals",
            description = "Returns total clicks and first/last click timestamps for an owned link.")
    @ApiResponse(
            responseCode = "200",
            description = "Link click totals",
            content =
                    @Content(
                            schema = @Schema(implementation = AnalyticsDtos.TotalsResponse.class),
                            examples =
                                    @ExampleObject(
                                            value =
                                                    "{\"linkId\":\"0193a8b2-1234-7000-8000-000000000001\",\"totalClicks\":42,\"firstClickAt\":\"2026-11-01T10:15:00Z\",\"lastClickAt\":\"2026-11-30T18:45:00Z\"}")))
    @ApiResponse(responseCode = "400", ref = "#/components/responses/BadRequest")
    @ApiResponse(responseCode = "401", ref = "#/components/responses/Unauthorized")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    public AnalyticsDtos.TotalsResponse totals(
            @AuthenticationPrincipal Jwt principal, @PathVariable UUID id) {
        return analytics.totals(userId(principal), id);
    }

    @GetMapping("/history")
    @Operation(
            summary = "Get daily click history",
            description =
                    "Returns UTC daily click counts for a link over a date range (default last 30 days, max 366 days).")
    @ApiResponse(
            responseCode = "200",
            description = "Daily click history",
            content =
                    @Content(
                            schema = @Schema(implementation = AnalyticsDtos.HistoryResponse.class),
                            examples =
                                    @ExampleObject(
                                            value =
                                                    "{\"linkId\":\"0193a8b2-1234-7000-8000-000000000001\",\"from\":\"2026-11-29\",\"to\":\"2026-11-30\",\"days\":[{\"date\":\"2026-11-29\",\"clicks\":3},{\"date\":\"2026-11-30\",\"clicks\":7}]}")))
    @ApiResponse(responseCode = "400", ref = "#/components/responses/BadRequest")
    @ApiResponse(responseCode = "401", ref = "#/components/responses/Unauthorized")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    public AnalyticsDtos.HistoryResponse history(
            @AuthenticationPrincipal Jwt principal,
            @PathVariable UUID id,
            @Parameter(example = "2026-11-01")
                    @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate from,
            @Parameter(example = "2026-11-30")
                    @RequestParam(required = false)
                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate to) {
        return analytics.history(userId(principal), id, from, to);
    }

    @GetMapping("/recent")
    @Operation(
            summary = "Get recent click events",
            description =
                    "Returns the most recent click events (default 20, max 100) without IP addresses.")
    @ApiResponse(
            responseCode = "200",
            description = "Recent clicks",
            content =
                    @Content(
                            schema = @Schema(implementation = AnalyticsDtos.RecentResponse.class),
                            examples =
                                    @ExampleObject(
                                            value =
                                                    "{\"linkId\":\"0193a8b2-1234-7000-8000-000000000001\",\"clicks\":[{\"occurredAt\":\"2026-11-30T18:45:00Z\",\"referrer\":\"https://news.ycombinator.com\",\"userAgent\":\"Mozilla/5.0\"}]}")))
    @ApiResponse(responseCode = "400", ref = "#/components/responses/BadRequest")
    @ApiResponse(responseCode = "401", ref = "#/components/responses/Unauthorized")
    @ApiResponse(responseCode = "404", ref = "#/components/responses/NotFound")
    public AnalyticsDtos.RecentResponse recent(
            @AuthenticationPrincipal Jwt principal,
            @PathVariable UUID id,
            @Parameter(example = "20") @RequestParam(defaultValue = "20") int limit) {
        return analytics.recent(userId(principal), id, limit);
    }

    private static UUID userId(Jwt principal) {
        String subject =
                Objects.requireNonNull(principal, "JWT principal is required").getSubject();
        return UUID.fromString(Objects.requireNonNull(subject, "JWT subject is required"));
    }
}
