package com.company.inventory.common.api;

import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ApiResponseTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void okResponseConformsToPhase25SuccessEnvelope() throws Exception {
        ApiResponse<String> response = ApiResponse.ok("Loaded", "payload");
        String json = jsonMapper.writeValueAsString(response);
        JsonNode tree = jsonMapper.readTree(json);

        assertThat(tree.get("success").asBoolean()).isTrue();
        assertThat(tree.get("message").asString()).isEqualTo("Loaded");
        assertThat(tree.get("timestamp").asString()).isNotBlank();
        assertThat(tree.get("data").asString()).isEqualTo("payload");
        assertThat(tree.has("errors")).isFalse();
    }

    @Test
    void errorResponseIncludesExplicitNullDataAndErrorsArray() throws Exception {
        ApiResponse<Void> response = ApiResponse.error(
                "Validation failed",
                List.of(ApiErrorDetail.field("sku", "SKU already exists"))
        );

        String json = jsonMapper.writeValueAsString(response);
        JsonNode tree = jsonMapper.readTree(json);

        assertThat(tree.get("success").asBoolean()).isFalse();
        assertThat(tree.get("message").asString()).isEqualTo("Validation failed");
        assertThat(tree.has("data")).isTrue();
        assertThat(tree.get("data").isNull()).isTrue();
        assertThat(tree.get("errors")).hasSize(1);
        assertThat(tree.get("errors").get(0).get("field").asString()).isEqualTo("sku");
        assertThat(tree.get("errors").get(0).get("message").asString()).isEqualTo("SKU already exists");
        assertThat(tree.get("errors").get(0).has("code")).isFalse();
    }

    @Test
    void pagedResponseMapsSpringPageFields() {
        var page = new PageImpl<>(List.of("A", "B"), PageRequest.of(1, 2), 5);
        PagedResponse<String> paged = PagedResponse.from(page);

        assertThat(paged.items()).containsExactly("A", "B");
        assertThat(paged.page()).isEqualTo(1);
        assertThat(paged.size()).isEqualTo(2);
        assertThat(paged.totalElements()).isEqualTo(5);
        assertThat(paged.totalPages()).isEqualTo(3);
    }
}
