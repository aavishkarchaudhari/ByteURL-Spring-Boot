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
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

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
                                .addResponses("BadRequest", problemResponse("Bad Request"))
                                .addResponses("Unauthorized", problemResponse("Unauthorized"))
                                .addResponses("Forbidden", problemResponse("Forbidden"))
                                .addResponses("NotFound", problemResponse("Not Found"))
                                .addResponses("Conflict", problemResponse("Conflict"))
                                .addResponses(
                                        "TooManyRequests", problemResponse("Too Many Requests"))
                                .addResponses(
                                        "InternalServerError",
                                        problemResponse("Internal Server Error")));
    }

    @Bean
    @Profile({"local", "test"})
    SecurityFilterChain localDocumentationSecurity(HttpSecurity http) throws Exception {
        return http.authorizeHttpRequests(
                        authorize ->
                                authorize
                                        .requestMatchers(
                                                "/api/v1/auth/register",
                                                "/api/v1/auth/verify-email",
                                                "/api/v1/auth/resend-verification",
                                                "/v3/api-docs/**",
                                                "/swagger-ui.html",
                                                "/swagger-ui/**")
                                        .permitAll()
                                        .anyRequest()
                                        .authenticated())
                .build();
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

    private static ApiResponse problemResponse(String description) {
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
                                                                                + PROBLEM_DETAILS_SCHEMA))));
    }
}
