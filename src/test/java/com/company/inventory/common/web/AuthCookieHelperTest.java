package com.company.inventory.common.web;

import com.company.inventory.common.config.SecurityProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AuthCookieHelperTest {

    @Test
    void writesSecureHttpOnlyRefreshCookiesAndClearsOnLogout() {
        SecurityProperties props = new SecurityProperties(
                new SecurityProperties.JwtProperties("iss", "unit-test-jwt-secret-key-with-more-than-sixty-four-bytes-entropy!", 900, 604800, 30),
                new SecurityProperties.CookieProperties("ei_refresh_token", "ei_portal_refresh_token", "XSRF-TOKEN", "X-XSRF-TOKEN", true, "Lax"),
                new SecurityProperties.PasswordProperties(10, 128, 10),
                new SecurityProperties.LockoutProperties(5, 15, 15),
                new SecurityProperties.RateLimitProperties(30, 5, 15),
                new SecurityProperties.TokenTtlProperties(30, 1440, 4320, 30),
                false
        );
        StaticListableBeanFactory bf = new StaticListableBeanFactory();
        bf.addBean("csrfTokenRepository", CookieCsrfTokenRepository.withHttpOnlyFalse());
        AuthCookieHelper helper = new AuthCookieHelper(props, bf.getBeanProvider(CsrfTokenRepository.class));

        MockHttpServletResponse response = new MockHttpServletResponse();
        helper.setInternalRefreshCookie(response, "secret-refresh-token", 3600);
        helper.setPortalRefreshCookie(response, "portal-refresh-token", 3600);

        List<String> cookies = response.getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(cookies).hasSize(2);
        assertThat(cookies.get(0))
                .contains("ei_refresh_token=secret-refresh-token")
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Lax")
                .contains("Path=/api/v1/auth");
        assertThat(cookies.get(1))
                .contains("ei_portal_refresh_token=portal-refresh-token")
                .contains("HttpOnly")
                .contains("Secure")
                .contains("Path=/api/v1/customer-portal/auth");

        MockHttpServletResponse clearResp = new MockHttpServletResponse();
        helper.clearInternalRefreshCookie(clearResp);
        assertThat(clearResp.getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");

        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setCookies(new jakarta.servlet.http.Cookie("ei_refresh_token", "abc"));
        assertThat(helper.extractInternalRefreshCookie(req)).contains("abc");
        assertThat(helper.extractPortalRefreshCookie(req)).isEmpty();
    }
}

