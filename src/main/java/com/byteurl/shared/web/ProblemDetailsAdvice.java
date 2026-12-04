package com.byteurl.shared.web;

import com.byteurl.shared.BadRequestException;
import com.byteurl.shared.ByteUrlException;
import com.byteurl.shared.ConflictException;
import com.byteurl.shared.ExternalServiceException;
import com.byteurl.shared.ForbiddenException;
import com.byteurl.shared.NotFoundException;
import com.byteurl.shared.QuotaExceededException;
import com.byteurl.shared.ValidationException;
import com.byteurl.shared.rate_limit.RateLimitExceededException;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class ProblemDetailsAdvice {

    private static final Logger log = LoggerFactory.getLogger(ProblemDetailsAdvice.class);

    @ExceptionHandler(NotFoundException.class)
    ProblemDetail notFound(NotFoundException exception) {
        return known(exception, HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(BadRequestException.class)
    ProblemDetail badRequest(BadRequestException exception) {
        ProblemDetail problem = known(exception, HttpStatus.BAD_REQUEST);
        if ("LINK_URL_INVALID".equals(exception.errorCode())) {
            problem.setProperty(
                    "fieldErrors",
                    List.of(Map.of("field", "destinationUrl", "message", exception.getMessage())));
        } else if ("LINK_FIELD_INVALID".equals(exception.errorCode())) {
            String message = exception.getMessage();
            int separator = message.indexOf(':');
            String field = separator < 0 ? "request" : message.substring(0, separator);
            String detail = separator < 0 ? message : message.substring(separator + 1).trim();
            problem.setProperty("fieldErrors", List.of(Map.of("field", field, "message", detail)));
        }
        return problem;
    }

    @ExceptionHandler(ConflictException.class)
    ProblemDetail conflict(ConflictException exception) {
        return known(exception, HttpStatus.CONFLICT);
    }

    @ExceptionHandler(ValidationException.class)
    ProblemDetail validation(ValidationException exception) {
        return known(exception, HttpStatus.UNPROCESSABLE_ENTITY);
    }

    @ExceptionHandler(ForbiddenException.class)
    ProblemDetail forbidden(ForbiddenException exception) {
        return known(exception, HttpStatus.FORBIDDEN);
    }

    @ExceptionHandler(QuotaExceededException.class)
    ProblemDetail quota(QuotaExceededException exception) {
        return known(exception, HttpStatus.TOO_MANY_REQUESTS);
    }

    @ExceptionHandler(RateLimitExceededException.class)
    ResponseEntity<ProblemDetail> rateLimited(RateLimitExceededException exception) {
        ProblemDetail problem =
                problem(
                        HttpStatus.TOO_MANY_REQUESTS,
                        "AUTH_RATE_LIMITED",
                        "Too many requests. Please retry later.");
        long seconds = Math.max(1, (exception.retryAfter().toMillis() + 999) / 1000);
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", Long.toString(seconds))
                .body(problem);
    }

    @ExceptionHandler(ExternalServiceException.class)
    ProblemDetail external(ExternalServiceException exception) {
        return known(exception, HttpStatus.BAD_GATEWAY);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ProblemDetail beanValidation(MethodArgumentNotValidException exception) {
        ProblemDetail problem =
                problem(
                        HttpStatus.BAD_REQUEST,
                        "REQUEST_VALIDATION_FAILED",
                        "Request validation failed.");
        List<Map<String, String>> errors =
                exception.getBindingResult().getFieldErrors().stream()
                        .map(
                                error ->
                                        Map.of(
                                                "field",
                                                error.getField(),
                                                "message",
                                                error.getDefaultMessage()))
                        .toList();
        problem.setProperty("fieldErrors", errors);
        return problem;
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ProblemDetail methodValidation() {
        return problem(
                HttpStatus.BAD_REQUEST, "REQUEST_VALIDATION_FAILED", "Request validation failed.");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ProblemDetail argumentTypeMismatch(MethodArgumentTypeMismatchException exception) {
        ProblemDetail problem =
                problem(
                        HttpStatus.BAD_REQUEST,
                        "REQUEST_VALIDATION_FAILED",
                        "Request parameter is invalid.");
        problem.setProperty(
                "fieldErrors",
                List.of(Map.of("field", exception.getName(), "message", "invalid value")));
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail malformedJson() {
        return problem(HttpStatus.BAD_REQUEST, "MALFORMED_JSON", "Request body is malformed.");
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ProblemDetail unknownRoute() {
        return problem(
                HttpStatus.NOT_FOUND, "ROUTE_NOT_FOUND", "The requested route was not found.");
    }

    @ExceptionHandler(ErrorResponseException.class)
    ProblemDetail errorResponse(ErrorResponseException exception) {
        ProblemDetail problem = exception.getBody();
        problem.setProperty("code", "HTTP_ERROR");
        problem.setProperty("correlationId", correlationId());
        return problem;
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail unexpected(Exception exception) {
        log.error(
                "Unhandled request failure correlationId={} type={}",
                correlationId(),
                exception.getClass().getSimpleName());
        return problem(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "An unexpected error occurred.");
    }

    private ProblemDetail known(ByteUrlException exception, HttpStatus status) {
        log.warn(
                "Request failed with code={} correlationId={}",
                exception.errorCode(),
                correlationId());
        return problem(status, exception.errorCode(), exception.getMessage());
    }

    private ProblemDetail problem(HttpStatus status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        problem.setProperty("correlationId", correlationId());
        return problem;
    }

    private String correlationId() {
        return MDC.get("correlationId");
    }
}
