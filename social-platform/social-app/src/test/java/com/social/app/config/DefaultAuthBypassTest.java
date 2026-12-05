package com.social.app.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * With the shipped default configuration (application.yml, no dev profile) the
 * X-Debug-User-Id header must NOT authenticate anyone (SOCENT-1).
 * Needs no database or other services.
 */
class DefaultAuthBypassTest {

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void debugHeaderDoesNotAuthenticateWithDefaultConfig() throws Exception {
        List<PropertySource<?>> sources =
                new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"));
        Object configured = null;
        for (PropertySource<?> ps : sources) {
            Object v = ps.getProperty("social.auth.debug-bypass");
            if (v != null) {
                configured = v;
            }
        }
        // Same resolution as @Value("${social.auth.debug-bypass:false}")
        boolean bypass = configured != null && Boolean.parseBoolean(configured.toString());

        DebugAuthFilter filter = new DebugAuthFilter(bypass);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/users/me");
        request.addHeader("X-Debug-User-Id", "1");
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertNull(SecurityContextHolder.getContext().getAuthentication(),
                "X-Debug-User-Id authenticated a request under the default configuration");
    }

    /** SOCENT-2: local password login, invite redemption and the debug filter exist only under `local-auth`. */
    @Test
    void localAuthBeansAreRestrictedToLocalAuthProfile() {
        for (Class<?> c : List.of(com.social.app.controller.rest.AuthController.class,
                com.social.app.service.AuthService.class,
                DebugAuthFilter.class,
                com.social.app.controller.rest.InviteController.class)) {
            org.springframework.context.annotation.Profile p =
                    c.getAnnotation(org.springframework.context.annotation.Profile.class);
            org.junit.jupiter.api.Assertions.assertNotNull(p, c.getSimpleName() + " has no @Profile");
            org.junit.jupiter.api.Assertions.assertArrayEquals(new String[] {"local-auth"}, p.value(), c.getSimpleName());
        }
    }

    @Test
    void onlyLocalAuthProfileEnablesBypass() throws Exception {
        List<PropertySource<?>> sources = new YamlPropertySourceLoader()
                .load("local", new ClassPathResource("application-local-auth.yml"));
        Object v = null;
        for (PropertySource<?> ps : sources) {
            Object x = ps.getProperty("social.auth.debug-bypass");
            if (x != null) {
                v = x;
            }
        }
        org.junit.jupiter.api.Assertions.assertEquals("true", String.valueOf(v));
        org.junit.jupiter.api.Assertions.assertFalse(new ClassPathResource("application-dev.yml").exists(),
                "application-dev.yml must not exist: the dev profile no longer enables the bypass");
    }
}
