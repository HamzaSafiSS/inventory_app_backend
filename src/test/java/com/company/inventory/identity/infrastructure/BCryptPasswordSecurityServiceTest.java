package com.company.inventory.identity.infrastructure;

import com.company.inventory.common.config.SecurityProperties;
import com.company.inventory.common.exception.BadRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BCryptPasswordSecurityServiceTest {

    private BCryptPasswordSecurityService service;

    @BeforeEach
    void setUp() {
        SecurityProperties properties = SecurityTestFixtures.defaultSecurityProperties();
        service = new BCryptPasswordSecurityService(properties);
    }

    @Test
    void hashesWithBCryptAndVerifiesPasswordsSafely() {
        String raw = "StrongPass#2026";
        String hashed = service.hashPassword(raw);

        assertThat(hashed).isNotEqualTo(raw);
        assertThat(hashed).startsWith("$2");
        assertThat(service.matches(raw, hashed)).isTrue();
        assertThat(service.matches("WrongPass#2026", hashed)).isFalse();
        assertThat(service.matches(null, hashed)).isFalse();
    }

    @Test
    void enforcesPasswordLengthPolicy() {
        assertThatThrownBy(() -> service.validatePasswordPolicy(""))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.validatePasswordPolicy("   "))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.validatePasswordPolicy("123"))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.validatePasswordPolicy("a".repeat(129)))
                .isInstanceOf(BadRequestException.class);

        assertThatCode(() -> service.validatePasswordPolicy("1234"))
                .doesNotThrowAnyException();
        assertThatCode(() -> service.validatePasswordPolicy("abcd"))
                .doesNotThrowAnyException();
        assertThatCode(() -> service.validatePasswordPolicy("!@#$"))
                .doesNotThrowAnyException();
        assertThatCode(() -> service.validatePasswordPolicy("ValidPass!2026"))
                .doesNotThrowAnyException();
        assertThatCode(() -> service.verifyDummyPassword("AnyInput"))
                .doesNotThrowAnyException();
    }
}

