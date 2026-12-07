package com.company.inventory.common.api;

import com.company.inventory.common.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PageableFactoryTest {

    private static final Map<String, String> ALLOWED_SORTS = Map.of(
            "name", "name",
            "createdAt", "createdAt"
    );

    @Test
    void buildsPageableWithDefaultsAndMappedSortField() {
        Pageable pageable = PageableFactory.build(
                null,
                null,
                "name,desc",
                20,
                100,
                ALLOWED_SORTS,
                Sort.by(Sort.Direction.DESC, "createdAt")
        );

        assertThat(pageable.getPageNumber()).isZero();
        assertThat(pageable.getPageSize()).isEqualTo(20);
        assertThat(pageable.getSort().getOrderFor("name")).isNotNull();
        assertThat(pageable.getSort().getOrderFor("name").getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    void usesDefaultSortWhenSortParamIsOmitted() {
        Pageable pageable = PageableFactory.build(
                1,
                10,
                null,
                20,
                100,
                ALLOWED_SORTS,
                Sort.by(Sort.Direction.ASC, "createdAt")
        );

        assertThat(pageable.getPageNumber()).isEqualTo(1);
        assertThat(pageable.getPageSize()).isEqualTo(10);
        assertThat(pageable.getSort().getOrderFor("createdAt").getDirection()).isEqualTo(Sort.Direction.ASC);
    }

    @Test
    void rejectsNegativePageOrExcessivePageSize() {
        assertThatThrownBy(() -> PageableFactory.build(-1, 20, null, 20, 100, ALLOWED_SORTS, Sort.unsorted()))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> PageableFactory.build(0, 101, null, 20, 100, ALLOWED_SORTS, Sort.unsorted()))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> PageableFactory.build(0, 0, null, 20, 100, ALLOWED_SORTS, Sort.unsorted()))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void rejectsUnsupportedSortFieldsAndInvalidDirections() {
        assertThatThrownBy(() -> PageableFactory.build(0, 20, "secretField,asc", 20, 100, ALLOWED_SORTS, Sort.unsorted()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Unsupported sort field");

        assertThatThrownBy(() -> PageableFactory.build(0, 20, "name,sideways", 20, 100, ALLOWED_SORTS, Sort.unsorted()))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("asc");
    }
}

