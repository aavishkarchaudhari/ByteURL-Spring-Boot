package com.byteurl.redirect;

import com.byteurl.shared.ReservedWordsProperties;
import com.byteurl.shared.web.ClientIpResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RedirectController {

    private static final MediaType TEXT_HTML_UTF8 =
            new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);
    private static final String NOT_FOUND_HTML =
            "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"><title>Link Not Found</title></head>"
                    + "<body><h1>404 - Link Not Found</h1><p>This short link does not exist or is unavailable.</p></body></html>";
    private static final String EXPIRED_HTML =
            "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"><title>Link Expired</title></head>"
                    + "<body><h1>410 - Link Expired</h1><p>This short link has expired.</p></body></html>";

    private final RedirectService redirectService;
    private final ReservedWordsProperties reservedWords;
    private final ClientIpResolver clientIpResolver;

    public RedirectController(
            RedirectService redirectService,
            ReservedWordsProperties reservedWords,
            ClientIpResolver clientIpResolver) {
        this.redirectService = redirectService;
        this.reservedWords = reservedWords;
        this.clientIpResolver = clientIpResolver;
    }

    @RequestMapping(
            path = "/{code:[A-Za-z0-9_-]{3,32}}",
            method = {RequestMethod.GET, RequestMethod.HEAD})
    @Operation(
            summary = "Resolve a short link",
            description =
                    "Resolves a short code and redirects to the active destination URL without caching the redirect in browsers.")
    @ApiResponse(
            responseCode = "302",
            description = "Redirect to active destination URL",
            headers = {
                @Header(
                        name = HttpHeaders.LOCATION,
                        description = "Destination URL",
                        schema = @Schema(type = "string", format = "uri")),
                @Header(
                        name = HttpHeaders.CACHE_CONTROL,
                        description = "no-store",
                        schema = @Schema(type = "string"))
            })
    @ApiResponse(
            responseCode = "404",
            description = "Link not found, disabled, or deleted",
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(ref = "#/components/schemas/ProblemDetails")))
    @ApiResponse(
            responseCode = "410",
            description = "Link has expired",
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(ref = "#/components/schemas/ProblemDetails")))
    public ResponseEntity<?> redirect(
            @Parameter(description = "Generated short code") @PathVariable String code,
            HttpServletRequest request) {
        if (reservedWords.isReserved(code)) {
            return errorResponse(
                    request,
                    HttpStatus.NOT_FOUND,
                    "LINK_NOT_FOUND",
                    "Short link was not found.",
                    NOT_FOUND_HTML);
        }
        RedirectService.Outcome outcome =
                redirectService.resolve(
                        code,
                        request.getHeader(HttpHeaders.REFERER),
                        request.getHeader(HttpHeaders.USER_AGENT),
                        clientIpResolver.resolve(request));
        return switch (outcome.result()) {
            case REDIRECT ->
                    ResponseEntity.status(HttpStatus.FOUND)
                            .location(URI.create(outcome.destinationUrl()))
                            .cacheControl(CacheControl.noStore())
                            .build();
            case NOT_FOUND ->
                    errorResponse(
                            request,
                            HttpStatus.NOT_FOUND,
                            "LINK_NOT_FOUND",
                            "Short link was not found.",
                            NOT_FOUND_HTML);
            case EXPIRED ->
                    errorResponse(
                            request,
                            HttpStatus.GONE,
                            "LINK_EXPIRED",
                            "Short link has expired.",
                            EXPIRED_HTML);
        };
    }

    private static ResponseEntity<?> errorResponse(
            HttpServletRequest request,
            HttpStatus status,
            String code,
            String detail,
            String htmlBody) {
        if (prefersHtml(request.getHeader(HttpHeaders.ACCEPT))) {
            return ResponseEntity.status(status)
                    .contentType(TEXT_HTML_UTF8)
                    .cacheControl(CacheControl.noStore())
                    .body(htmlBody);
        }
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("about:blank"));
        problem.setTitle(status.getReasonPhrase());
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("code", code);
        problem.setProperty("correlationId", MDC.get("correlationId"));
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .cacheControl(CacheControl.noStore())
                .body(problem);
    }

    static boolean prefersHtml(String acceptHeader) {
        if (acceptHeader == null || acceptHeader.isBlank()) return false;
        List<MediaType> accepted;
        try {
            accepted = MediaType.parseMediaTypes(acceptHeader);
        } catch (InvalidMediaTypeException exception) {
            return false;
        }
        double htmlQuality = -1.0;
        int htmlIndex = Integer.MAX_VALUE;
        double jsonQuality = -1.0;
        int jsonIndex = Integer.MAX_VALUE;
        for (int index = 0; index < accepted.size(); index++) {
            MediaType mediaType = accepted.get(index);
            double quality = mediaType.getQualityValue();
            if (quality <= 0.0) continue;
            if (isHtml(mediaType)) {
                if (quality > htmlQuality) {
                    htmlQuality = quality;
                    htmlIndex = index;
                }
            } else if (isJson(mediaType)) {
                if (quality > jsonQuality) {
                    jsonQuality = quality;
                    jsonIndex = index;
                }
            }
        }
        if (htmlQuality < 0.0) return false;
        if (jsonQuality < 0.0) return true;
        int comparison = Double.compare(htmlQuality, jsonQuality);
        return comparison > 0 || (comparison == 0 && htmlIndex < jsonIndex);
    }

    private static boolean isHtml(MediaType mediaType) {
        return ("text".equalsIgnoreCase(mediaType.getType())
                        && "html".equalsIgnoreCase(mediaType.getSubtype()))
                || ("application".equalsIgnoreCase(mediaType.getType())
                        && "xhtml+xml".equalsIgnoreCase(mediaType.getSubtype()));
    }

    private static boolean isJson(MediaType mediaType) {
        return "application".equalsIgnoreCase(mediaType.getType())
                && ("json".equalsIgnoreCase(mediaType.getSubtype())
                        || "problem+json".equalsIgnoreCase(mediaType.getSubtype()));
    }
}
