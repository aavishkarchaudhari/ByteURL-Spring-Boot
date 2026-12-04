package com.byteurl.redirect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.byteurl.identity.SecurityProperties;
import com.byteurl.identity.application.IdentitySecurityConfiguration;
import com.byteurl.link.LinkStatus;
import com.byteurl.shared.ReservedWordsProperties;
import com.byteurl.shared.web.ClientIpResolver;
import com.byteurl.shared.web.CorrelationIdFilter;
import com.byteurl.shared.web.ProblemDetailsAdvice;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@WebMvcTest(controllers = RedirectController.class)
@Import({
    RedirectService.class,
    NoOpClickEventPublisher.class,
    ClientIpResolver.class,
    CorrelationIdFilter.class,
    ProblemDetailsAdvice.class,
    IdentitySecurityConfiguration.class,
    RedirectApiTests.TestConfig.class
})
class RedirectApiTests {

    private static final Instant NOW = Instant.parse("2026-11-12T10:00:00Z");

    @Autowired private MockMvc mvc;
    @Autowired private ReservedWordsProperties reservedWords;
    @MockitoBean private RedirectCache cache;
    @MockitoBean private JwtDecoder jwtDecoder;

    @Test
    void redirectsActiveLinkOnGetAndHeadWithoutBody() throws Exception {
        when(cache.resolve("AbC1234"))
                .thenReturn(
                        new CachedRedirectEntry(
                                true,
                                UUID.randomUUID(),
                                "AbC1234",
                                "https://example.com/target?x=1",
                                LinkStatus.ACTIVE,
                                NOW.plusSeconds(60),
                                false));

        MvcResult getResult =
                mvc.perform(get("/AbC1234"))
                        .andExpect(status().isFound())
                        .andExpect(
                                header().string(
                                                HttpHeaders.LOCATION,
                                                "https://example.com/target?x=1"))
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                        .andExpect(header().exists("X-Correlation-Id"))
                        .andReturn();
        assertThat(getResult.getResponse().getContentAsByteArray()).isEmpty();

        MvcResult headResult =
                mvc.perform(head("/AbC1234"))
                        .andExpect(status().isFound())
                        .andExpect(
                                header().string(
                                                HttpHeaders.LOCATION,
                                                "https://example.com/target?x=1"))
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                        .andReturn();
        assertThat(headResult.getResponse().getContentAsByteArray()).isEmpty();
    }

    @Test
    void redirectCodesAreCaseSensitive() throws Exception {
        when(cache.resolve("AbC1234"))
                .thenReturn(
                        new CachedRedirectEntry(
                                true,
                                UUID.randomUUID(),
                                "AbC1234",
                                "https://example.com/upper",
                                LinkStatus.ACTIVE,
                                null,
                                false));
        when(cache.resolve("abc1234")).thenReturn(CachedRedirectEntry.notFound("abc1234"));

        mvc.perform(get("/AbC1234"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION, "https://example.com/upper"));
        mvc.perform(get("/abc1234"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LINK_NOT_FOUND"));
    }

    @Test
    void returns404And410InJsonOrStaticHtml() throws Exception {
        UUID id = UUID.randomUUID();
        when(cache.resolve("unknown1")).thenReturn(CachedRedirectEntry.notFound("unknown1"));
        when(cache.resolve("disabled1"))
                .thenReturn(
                        new CachedRedirectEntry(
                                true,
                                id,
                                "disabled1",
                                "https://example.com/disabled",
                                LinkStatus.DISABLED,
                                null,
                                false));
        when(cache.resolve("deleted1"))
                .thenReturn(
                        new CachedRedirectEntry(
                                true,
                                id,
                                "deleted1",
                                "https://example.com/deleted",
                                LinkStatus.ACTIVE,
                                null,
                                true));
        when(cache.resolve("expired1"))
                .thenReturn(
                        new CachedRedirectEntry(
                                true,
                                id,
                                "expired1",
                                "https://example.com/expired",
                                LinkStatus.ACTIVE,
                                NOW.minusSeconds(1),
                                false));

        for (String code : List.of("unknown1", "disabled1", "deleted1")) {
            mvc.perform(get("/" + code).accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isNotFound())
                    .andExpect(
                            content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.code").value("LINK_NOT_FOUND"))
                    .andExpect(jsonPath("$.correlationId").isNotEmpty());

            String html =
                    mvc.perform(
                                    get("/" + code)
                                            .accept(
                                                    MediaType.TEXT_HTML,
                                                    MediaType.APPLICATION_XHTML_XML))
                            .andExpect(status().isNotFound())
                            .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                            .andReturn()
                            .getResponse()
                            .getContentAsString();
            assertThat(html).contains("404").doesNotContain("<script").doesNotContain(code);
        }

        mvc.perform(get("/expired1"))
                .andExpect(status().isGone())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("LINK_EXPIRED"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());

        String expiredHtml =
                mvc.perform(get("/expired1").accept(MediaType.TEXT_HTML))
                        .andExpect(status().isGone())
                        .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(expiredHtml)
                .contains("410")
                .doesNotContain("<script")
                .doesNotContain("expired1");
    }

    @Test
    void rejectsInvalidCodesAndAllReservedWordsWithoutTouchingCacheOrDb() throws Exception {
        for (String invalid :
                List.of(
                        "ab",
                        "a".repeat(33),
                        "bad!code",
                        "bad.code",
                        "favicon.ico",
                        "robots.txt")) {
            mvc.perform(get("/" + invalid)).andExpect(status().isNotFound());
        }
        assertThat(reservedWords.isReserved("error")).isTrue();
        for (String reserved : reservedWords.words()) {
            // Spring Boot's BasicErrorController owns /error directly.
            if ("error".equals(reserved)) continue;
            mvc.perform(get("/" + reserved)).andExpect(status().isNotFound());
            mvc.perform(get("/" + reserved.toUpperCase())).andExpect(status().isNotFound());
        }
        verifyNoInteractions(cache);
    }

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    @EnableConfigurationProperties({
        ReservedWordsProperties.class,
        RedirectProperties.class,
        SecurityProperties.class
    })
    static class TestConfig {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }
}
