package com.company.inventory.common.api;

import com.company.inventory.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BaseFilterCriteriaTest {

    @Test
    void normalizesBlankSearchAndValidatesDateRange() {
        BaseFilterCriteria criteria = new BaseFilterCriteria();
        criteria.setSearch("   ");
        criteria.setFromDate(Instant.parse("2026-12-01T00:00:00Z"));
        criteria.setToDate(Instant.parse("2026-12-07T00:00:00Z"));

        criteria.validateDateRange();
        assertThat(criteria.normalizedSearch()).isNull();

        criteria.setSearch("  laptop  ");
        assertThat(criteria.normalizedSearch()).isEqualTo("laptop");
    }

    @Test
    void rejectsReversedDateRange() {
        BaseFilterCriteria criteria = new BaseFilterCriteria();
        criteria.setFromDate(Instant.parse("2026-12-08T00:00:00Z"));
        criteria.setToDate(Instant.parse("2026-12-01T00:00:00Z"));

        assertThatThrownBy(criteria::validateDateRange)
                .isInstanceOf(BadRequestException.class);
    }
}

