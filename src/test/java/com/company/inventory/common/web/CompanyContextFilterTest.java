package com.company.inventory.common.web;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class CompanyContextFilterTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final CompanyContextFilter filter = new CompanyContextFilter(jsonMapper);

    @Test
    void extractsValidUuidHeaderAsUnverifiedRequestAttribute() throws Exception {
        UUID companyId = UUID.randomUUID();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaderConstants.COMPANY_ID_HEADER, companyId.toString());
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        FilterChain chain = (req, res) -> chainCalled.set(true);
        filter.doFilter(request, response, chain);

        assertThat(chainCalled.get()).isTrue();
        assertThat(CompanyContextFilter.extractRequestedCompanyId(request)).contains(companyId);
    }

    @Test
    void rejectsMalformedCompanyIdHeaderWithPhase25ErrorEnvelope() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaderConstants.COMPANY_ID_HEADER, "not-a-uuid");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

        assertThat(chainCalled.get()).isFalse();
        assertThat(response.getStatus()).isEqualTo(400);
        JsonNode json = jsonMapper.readTree(response.getContentAsString());
        assertThat(json.get("success").asBoolean()).isFalse();
        assertThat(json.get("data").isNull()).isTrue();
        assertThat(json.get("errors").get(0).get("code").asString()).isEqualTo("INVALID_COMPANY_HEADER");
    }

    @Test
    void passesThroughWhenHeaderIsAbsentOrBlank() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaderConstants.COMPANY_ID_HEADER, "   ");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chainCalled = new AtomicBoolean(false);

        filter.doFilter(request, response, (req, res) -> chainCalled.set(true));

        assertThat(chainCalled.get()).isTrue();
        assertThat(CompanyContextFilter.extractRequestedCompanyId(request)).isEmpty();
    }
}

