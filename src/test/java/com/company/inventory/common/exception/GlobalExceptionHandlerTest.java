package com.company.inventory.common.exception;

import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.config.SecurityConfig;
import com.company.inventory.common.web.CompanyContextFilter;
import com.company.inventory.common.web.CorrelationIdFilter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(GlobalExceptionHandlerTest.TestExceptionController.class)
@Import({
        GlobalExceptionHandlerTest.TestExceptionController.class,
        GlobalExceptionHandler.class,
        SecurityConfig.class,
        CorrelationIdFilter.class,
        CompanyContextFilter.class
})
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
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @WithMockUser
    void returnsNotFoundEnvelopeForResourceNotFoundException() throws Exception {
        mockMvc.perform(get("/api/v1/test-errors/not-found"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.data").value(nullValue()))
                .andExpect(jsonPath("$.errors[0].code").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    @WithMockUser
    void returnsUnprocessableEnvelopeForBusinessRuleException() throws Exception {
        mockMvc.perform(get("/api/v1/test-errors/business-rule"))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.data").value(nullValue()))
                .andExpect(jsonPath("$.errors[0].code").value("INSUFFICIENT_STOCK"));
    }

    @Test
    @WithMockUser
    void returnsConflictEnvelopeForConflictOptimisticLockAndDataIntegrityExceptions() throws Exception {
        mockMvc.perform(get("/api/v1/test-errors/conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("DUPLICATE_SKU"));

        mockMvc.perform(get("/api/v1/test-errors/optimistic-lock"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("OPTIMISTIC_LOCK_CONFLICT"));

        mockMvc.perform(get("/api/v1/test-errors/data-integrity"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("DATA_INTEGRITY_CONFLICT"))
                .andExpect(jsonPath("$.message").value("The operation violated a data integrity constraint."));
    }

    @Test
    @WithMockUser
    void returnsTooManyRequestsForRateLimitExceeded() throws Exception {
        mockMvc.perform(get("/api/v1/test-errors/rate-limit"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errors[0].code").value("RATE_LIMIT_EXCEEDED"));
    }

    @Test
    @WithMockUser
    void returnsFieldErrorsForInvalidRequestBodyMatchingPhase25Contract() throws Exception {
        mockMvc.perform(post("/api/v1/test-errors/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.data").value(nullValue()))
                .andExpect(jsonPath("$.errors[0].field").value("name"))
                .andExpect(jsonPath("$.errors[0].message").value("Name is required"));
    }

    @Test
    @WithMockUser
    void masksUnexpectedInternalErrors() throws Exception {
        mockMvc.perform(get("/api/v1/test-errors/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.data").value(nullValue()))
                .andExpect(jsonPath("$.errors[0].code").value("INTERNAL_SERVER_ERROR"))
                .andExpect(jsonPath("$.message").value("An unexpected internal error occurred"));
    }

    @RestController
    @RequestMapping("/api/v1/test-errors")
    static class TestExceptionController {

        @GetMapping("/not-found")
        public void throwNotFound() {
            throw new ResourceNotFoundException("Warehouse", "WH-01");
        }

        @GetMapping("/business-rule")
        public void throwBusinessRule() {
            throw new BusinessRuleException("INSUFFICIENT_STOCK", "Requested quantity exceeds available stock");
        }

        @GetMapping("/conflict")
        public void throwConflict() {
            throw new ConflictException("DUPLICATE_SKU", "SKU already exists");
        }

        @GetMapping("/optimistic-lock")
        public void throwOptimisticLock() {
            throw new ObjectOptimisticLockingFailureException("InventoryBalance", "bal-1");
        }

        @GetMapping("/data-integrity")
        public void throwDataIntegrity() {
            throw new DataIntegrityViolationException("duplicate key violates constraint uq_secret_db_name");
        }

        @GetMapping("/rate-limit")
        public void throwRateLimit() {
            throw new RateLimitExceededException("Too many requests");
        }

        @PostMapping("/validate")
        public void validate(@Valid @RequestBody SampleRequest body) {
            // Validated by Spring MVC
        }

        @GetMapping("/unexpected")
        public void throwUnexpected() {
            throw new IllegalStateException("Sensitive internal details should not leak");
        }
    }

    record SampleRequest(@NotBlank(message = "Name is required") String name) {
    }
}
