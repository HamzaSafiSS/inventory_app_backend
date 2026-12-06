package com.company.inventory;

import com.company.inventory.common.infrastructure.PlatformBaselineInfo;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies real PostgreSQL connectivity, Flyway migration execution, Hibernate ddl-auto=validate,
 * and end-to-end HTTP endpoints without Docker or Testcontainers.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InventoryIntegrationIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EntityManager entityManager;

    @Test
    void flywayMigrationAndBaselineEntityAreValidatedAgainstPostgres() {
        PlatformBaselineInfo baseline = entityManager.find(PlatformBaselineInfo.class, (short) 1);

        assertThat(baseline).isNotNull();
        assertThat(baseline.getBaselineVersion()).isEqualTo("1.0.0-phase4");
        assertThat(baseline.getDefaultCurrency()).isEqualTo("ETB");
        assertThat(baseline.getInitializedAt()).isNotNull();
    }

    @Test
    void healthEndpointReportsDatabaseUp() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.status").value("UP"))
                .andExpect(jsonPath("$.data.databaseStatus").value("UP"))
                .andExpect(jsonPath("$.data.defaultCurrency").value("ETB"));
    }

    @Test
    void actuatorHealthIsAccessible() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }
}

