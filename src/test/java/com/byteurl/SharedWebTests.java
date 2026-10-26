package com.byteurl;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.byteurl.shared.web.CorrelationIdFilter;
import com.byteurl.shared.web.ProblemDetailsAdvice;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = SharedTestController.class)
@Import({
    ProblemDetailsAdvice.class,
    CorrelationIdFilter.class,
    SharedWebTests.TestSecurityConfiguration.class
})
class SharedWebTests {

    @Autowired private MockMvc mockMvc;

    static Stream<Arguments> exceptionCases() {
        return Stream.of(
                Arguments.of("not-found", "NOT_FOUND", 404),
                Arguments.of("conflict", "CONFLICT", 409),
                Arguments.of("validation", "VALIDATION", 422),
                Arguments.of("forbidden", "FORBIDDEN", 403),
                Arguments.of("quota", "QUOTA", 429),
                Arguments.of("external", "EXTERNAL", 502));
    }

    @ParameterizedTest
    @MethodSource("exceptionCases")
    void mapsExceptionsToProblemDetails(String path, String code, int status) throws Exception {
        mockMvc.perform(get("/errors/{path}", path))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.correlationId").isNotEmpty())
                .andExpect(jsonPath("$.title").isNotEmpty())
                .andExpect(jsonPath("$.detail").value("safe detail"));
    }

    @Test
    void preservesValidCorrelationId() throws Exception {
        mockMvc.perform(get("/errors/not-found").header("X-Correlation-Id", "client-id_01"))
                .andExpect(header().string("X-Correlation-Id", "client-id_01"))
                .andExpect(jsonPath("$.correlationId").value("client-id_01"));
    }

    @Test
    void replacesInvalidCorrelationId() throws Exception {
        mockMvc.perform(get("/errors/not-found").header("X-Correlation-Id", "bad id"))
                .andExpect(header().exists("X-Correlation-Id"))
                .andExpect(
                        header().string("X-Correlation-Id", org.hamcrest.Matchers.not("bad id")));
    }

    @Test
    void reportsBeanValidationErrors() throws Exception {
        mockMvc.perform(post("/validate").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REQUEST_VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors", hasSize(1)))
                .andExpect(jsonPath("$.fieldErrors[*].field", hasItem("name")));
    }

    @Test
    void reportsMalformedJson() throws Exception {
        mockMvc.perform(post("/validate").contentType(MediaType.APPLICATION_JSON).content("{"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_JSON"));
    }

    @Test
    void reportsUnknownRoutes() throws Exception {
        mockMvc.perform(get("/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"));
    }

    @Test
    void reportsUnexpectedErrorsWithoutImplementationDetails() throws Exception {
        String body =
                mockMvc.perform(get("/unexpected"))
                        .andExpect(status().isInternalServerError())
                        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        org.assertj.core.api.Assertions.assertThat(body)
                .doesNotContain("IllegalStateException", "select ", "SQL");
    }

    @Test
    void defaultTimeZoneIsUtc() {
        org.assertj.core.api.Assertions.assertThat(java.util.TimeZone.getDefault().getID())
                .isEqualTo("UTC");
    }

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class TestSecurityConfiguration {

        @Bean
        SecurityFilterChain permitAll(HttpSecurity http) throws Exception {
            return http.csrf(csrf -> csrf.disable())
                    .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                    .build();
        }
    }
}
