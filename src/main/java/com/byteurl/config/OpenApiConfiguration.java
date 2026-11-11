package com.byteurl.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {

    private static final String PROBLEM_DETAILS_SCHEMA = "ProblemDetails";
    private static final String PROBLEM_DETAILS_MEDIA_TYPE = "application/problem+json";

    @Bean
    OpenAPI byteUrlOpenAPI() {
        return new OpenAPI()
                .info(
                        new Info()
                                .title("ByteURL API")
                                .version("v1")
                                .description("Versioned REST API for the ByteURL URL shortener."))
                .components(
                        new Components()
                                .addSchemas(PROBLEM_DETAILS_SCHEMA, problemDetailsSchema())
                                .addSecuritySchemes(
                                        "bearerAuth",
                                        new SecurityScheme()
                                                .type(SecurityScheme.Type.HTTP)
                                                .scheme("bearer")
                                                .bearerFormat("JWT"))
                                .addResponses(
                                        "EmailNotVerified",
                                        problemResponse(
                                                "Email not verified",
                                                "AUTH_EMAIL_NOT_VERIFIED",
                                                403))
                                .addResponses(
                                        "InvalidCredentials",
                                        problemResponse(
                                                "Invalid credentials",
                                                "AUTH_INVALID_CREDENTIALS",
                                                401))
                                .addResponses(
                                        "InvalidRefreshToken",
                                        problemResponse(
                                                "Invalid refresh token",
                                                "AUTH_REFRESH_TOKEN_INVALID",
                                                401))
                                .addResponses(
                                        "InvalidPasswordResetToken",
                                        problemResponse(
                                                "Invalid password reset token or invalid request fields",
                                                "AUTH_RESET_TOKEN_INVALID",
                                                400))
                                .addResponses(
                                        "BadRequest",
                                        problemResponse(
                                                "Bad Request", "REQUEST_VALIDATION_FAILED", 400))
                                .addResponses(
                                        "Unauthorized",
                                        problemResponse(
                                                "Unauthorized", "AUTH_UNAUTHENTICATED", 401))
                                .addResponses(
                                        "Forbidden",
                                        problemResponse("Forbidden", "AUTH_FORBIDDEN", 403))
                                .addResponses(
                                        "NotFound",
                                        problemResponse("Not Found", "ROUTE_NOT_FOUND", 404))
                                .addResponses(
                                        "Conflict", problemResponse("Conflict", "CONFLICT", 409))
                                .addResponses(
                                        "LinkLimitReached",
                                        problemResponse(
                                                "Link limit reached", "LINK_LIMIT_REACHED", 409))
                                .addResponses(
                                        "LinkUrlInvalid",
                                        problemResponse(
                                                "Invalid destination URL", "LINK_URL_INVALID", 400))
                                .addResponses(
                                        "TooManyRequests",
                                        problemResponse("Too Many Requests", "QUOTA_EXCEEDED", 429))
                                .addResponses(
                                        "AuthRateLimited",
                                        problemResponse(
                                                        "Authentication rate limit exceeded",
                                                        "AUTH_RATE_LIMITED",
                                                        429)
                                                .headers(
                                                        Map.of(
                                                                "Retry-After",
                                                                new io.swagger.v3.oas.models.headers
                                                                                .Header()
                                                                        .description(
                                                                                "Seconds to wait before retrying.")
                                                                        .schema(
                                                                                new IntegerSchema()
                                                                                        .format(
                                                                                                "int64")))))
                                .addResponses(
                                        "InternalServerError",
                                        problemResponse(
                                                "Internal Server Error", "INTERNAL_ERROR", 500)));
    }

    private static Schema<?> problemDetailsSchema() {
        return new ObjectSchema()
                .type("object")
                .required(List.of("type", "title", "status", "detail", "code", "correlationId"))
                .properties(
                        Map.of(
                                "type",
                                new StringSchema()
                                        .format("uri-reference")
                                        .description(
                                                "A URI reference identifying the problem type."),
                                "title",
                                new StringSchema().description("A short, human-readable summary."),
                                "status",
                                new IntegerSchema()
                                        .format("int32")
                                        .description("The HTTP status code."),
                                "detail",
                                new StringSchema()
                                        .description(
                                                "A human-readable explanation specific to this occurrence."),
                                "instance",
                                new StringSchema()
                                        .format("uri-reference")
                                        .description(
                                                "A URI reference identifying the problem instance."),
                                "code",
                                new StringSchema()
                                        .description("The stable machine-readable error code."),
                                "correlationId",
                                new StringSchema()
                                        .description("The request correlation identifier."),
                                "fieldErrors",
                                new ArraySchema()
                                        .items(
                                                new ObjectSchema()
                                                        .required(List.of("field", "message"))
                                                        .properties(
                                                                Map.of(
                                                                        "field",
                                                                        new StringSchema(),
                                                                        "message",
                                                                        new StringSchema())))));
    }

    private static ApiResponse problemResponse(String description, String code, int status) {
        return new ApiResponse()
                .description(description)
                .content(
                        new Content()
                                .addMediaType(
                                        PROBLEM_DETAILS_MEDIA_TYPE,
                                        new MediaType()
                                                .schema(
                                                        new Schema<>()
                                                                .$ref(
                                                                        "#/components/schemas/"
                                                                                + PROBLEM_DETAILS_SCHEMA))
                                                .example(
                                                        Map.of(
                                                                "type", "about:blank",
                                                                "title", description,
                                                                "status", status,
                                                                "detail", description,
                                                                "code", code,
                                                                "correlationId",
                                                                        "3d0e1d7d-54eb-4af8-b07c-41c7421ca618"))));
    }
}
