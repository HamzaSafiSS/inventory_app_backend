package com.company.inventory.common.api;

import com.company.inventory.common.application.SystemHealthService;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.config.SecurityConfig;
import com.company.inventory.common.exception.GlobalExceptionHandler;
import com.company.inventory.common.web.CompanyContextFilter;
import com.company.inventory.common.web.CorrelationIdFilter;
import com.company.inventory.common.web.HttpHeaderConstants;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(HealthController.class)
@Import({SecurityConfig.class, GlobalExceptionHandler.class, CorrelationIdFilter.class, CompanyContextFilter.class})
@EnableConfigurationProperties(AppProperties.class)
@TestPropertySource(properties = {
        "app.name=Enterprise Inventory Test",
        "app.default-currency=ETB",
        "app.cors.allowed-origins[0]=http://localhost:5173",
        "app.open-api.enabled=false",
        "app.open-api.title=Test API",
        "app.open-api.version=v1",
        "app.open-api.description=Test",
        "app.pagination.default-size=20",
        "app.pagination.max-size=100",
        "app.idempotency.ttl-hours=24"
})
class HealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SystemHealthService systemHealthService;

    @Test
    void healthReturnsOkWhenDatabaseIsReachable() throws Exception {
        when(systemHealthService.checkHealth()).thenReturn(new HealthStatusResponse(
                "Enterprise Inventory Test",
                "UP",
                "UP",
                "ETB",
                Instant.now()
        ));

        mockMvc.perform(get(ApiPaths.HEALTH)
                        .header(HttpHeaderConstants.CORRELATION_ID_HEADER, "health-check-1")
                        .header(HttpHeaderConstants.COMPANY_ID_HEADER, UUID.randomUUID().toString()))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaderConstants.CORRELATION_ID_HEADER, "health-check-1"))
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.errors").doesNotExist())
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.databaseStatus").value("UP"))
                .andExpect(jsonPath("$.data.defaultCurrency").value("ETB"));
    }

    @Test
    void healthReturnsServiceUnavailableWhenDatabaseFails() throws Exception {
        when(systemHealthService.checkHealth()).thenReturn(new HealthStatusResponse(
                "Enterprise Inventory Test",
                "DEGRADED",
                "DOWN",
                "ETB",
                Instant.now()
        ));

        mockMvc.perform(get(ApiPaths.HEALTH))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.data.status").value("DEGRADED"))
                .andExpect(jsonPath("$.data.databaseStatus").value("DOWN"))
                .andExpect(jsonPath("$.errors[0].code").value("DATABASE_UNAVAILABLE"));
    }

    @Test
    void malformedCompanyIdHeaderIsRejectedWithBadRequest() throws Exception {
        mockMvc.perform(get(ApiPaths.HEALTH)
                        .header(HttpHeaderConstants.COMPANY_ID_HEADER, "invalid-company-id"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.data").value(nullValue()))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_COMPANY_HEADER"));
    }

    @Test
    void protectedInternalPlatformAndPortalRoutesDenyUnauthenticatedRequests() throws Exception {
        for (String path : new String[]{
                "/api/v1/private-resource",
                ApiPaths.PLATFORM_BASE + "/companies",
                ApiPaths.CUSTOMER_PORTAL_BASE + "/orders"
        }) {
            mockMvc.perform(get(path))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.data").value(nullValue()))
                    .andExpect(jsonPath("$.errors[0].code").value("UNAUTHORIZED"));
        }
    }
}
