package com.byteurl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.byteurl.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
class OpenApiDocumentationTest extends IntegrationTest {

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;

    @Autowired
    OpenApiDocumentationTest(MockMvc mockMvc, ObjectMapper objectMapper) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
    }

    @Test
    void servesOpenApiDocumentWithMetadataAndReusableErrors() throws Exception {
        String body =
                mockMvc.perform(get("/v3/api-docs"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        JsonNode document = objectMapper.readTree(body);

        assertThat(document.get("openapi").asText()).isNotBlank();
        assertThat(document.at("/info/title").asText()).isEqualTo("ByteURL API");
        JsonNode components = document.get("components");
        assertThat(components.has("schemas")).isTrue();
        assertThat(components.get("schemas").has("ProblemDetails")).isTrue();
        assertThat(components.at("/schemas/ProblemDetails/properties").has("code")).isTrue();
        assertThat(components.at("/schemas/ProblemDetails/properties").has("correlationId"))
                .isTrue();
        assertThat(components.has("responses")).isTrue();
        assertThat(components.get("responses").has("BadRequest")).isTrue();
        assertThat(components.get("responses").has("Unauthorized")).isTrue();
        assertThat(components.get("responses").has("Forbidden")).isTrue();
        assertThat(components.get("responses").has("NotFound")).isTrue();
        assertThat(components.get("responses").has("Conflict")).isTrue();
        assertThat(components.get("responses").has("TooManyRequests")).isTrue();
        assertThat(components.get("responses").has("LinkLimitReached")).isTrue();
        assertThat(components.get("responses").has("LinkUrlInvalid")).isTrue();
        assertThat(components.get("responses").has("InternalServerError")).isTrue();
        assertThat(components.get("responses").has("EmailNotVerified")).isFalse();
        assertThat(document.at("/paths/~1api~1v1~1auth~1register/post").isObject()).isTrue();
        assertThat(document.at("/paths/~1api~1v1~1auth~1login/post").isObject()).isTrue();
        assertThat(document.at("/paths/~1api~1v1~1auth~1verify-email").isMissingNode()).isTrue();
        assertThat(document.at("/paths/~1api~1v1~1auth~1resend-verification").isMissingNode())
                .isTrue();
        assertThat(document.at("/paths/~1api~1v1~1links/post").isObject()).isTrue();
        assertThat(document.at("/paths/~1api~1v1~1links/get").isObject()).isTrue();
        assertThat(document.at("/paths/~1{code}/get/responses/302").isObject()).isTrue();
        assertThat(document.at("/paths/~1{code}/get/responses/404").isObject()).isTrue();
        assertThat(document.at("/paths/~1{code}/get/responses/410").isObject()).isTrue();
        assertThat(document.at("/paths/~1api~1v1~1links~1{id}~1analytics~1totals/get").isObject())
                .isTrue();
        assertThat(document.at("/paths/~1api~1v1~1links~1{id}~1analytics~1history/get").isObject())
                .isTrue();
        assertThat(document.at("/paths/~1api~1v1~1links~1{id}~1analytics~1recent/get").isObject())
                .isTrue();
    }

    @Test
    void servesSwaggerUiInTestProfile() throws Exception {
        mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(
                        result -> assertThat(result.getResponse().getStatus()).isBetween(200, 399));
    }
}
