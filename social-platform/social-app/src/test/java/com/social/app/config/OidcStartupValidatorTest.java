package com.social.app.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class OidcStartupValidatorTest {

    private static MockEnvironment full() {
        return new MockEnvironment()
                .withProperty("spring.security.oauth2.client.provider.hitorro.issuer-uri", "https://idp.example.test")
                .withProperty("spring.security.oauth2.client.registration.hitorro.client-id", "id")
                .withProperty("spring.security.oauth2.client.registration.hitorro.client-secret", "secret");
    }

    @Test
    void startsWhenAllSet() {
        assertDoesNotThrow(() -> new OidcStartupValidator(full()).afterPropertiesSet());
    }

    @Test
    void failsWhenNothingSet() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new OidcStartupValidator(new MockEnvironment()).afterPropertiesSet());
        assertTrue(e.getMessage().contains("OIDC_ISSUER_URI"));
        assertTrue(e.getMessage().contains("OIDC_CLIENT_SECRET"));
    }

    @Test
    void failsWhenSecretBlank() {
        MockEnvironment env = full().withProperty("spring.security.oauth2.client.registration.hitorro.client-secret", " ");
        assertThrows(IllegalStateException.class, () -> new OidcStartupValidator(env).afterPropertiesSet());
    }

    @Test
    void proxyAuthEnabledWithBlankSecretFails() {
        MockEnvironment env = full().withProperty("social.proxy-auth.enabled", "true");
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new OidcStartupValidator(env).afterPropertiesSet());
        assertTrue(e.getMessage().contains("PROXY_AUTH_SECRET"));
        assertThrows(IllegalStateException.class, () -> new OidcStartupValidator(
                full().withProperty("social.proxy-auth.enabled", "true")
                        .withProperty("social.proxy-auth.secret", " ")).afterPropertiesSet());
    }

    @Test
    void proxyAuthEnabledWithSecretOrDisabledPasses() {
        assertDoesNotThrow(() -> new OidcStartupValidator(full()
                .withProperty("social.proxy-auth.enabled", "true")
                .withProperty("social.proxy-auth.secret", java.util.UUID.randomUUID().toString())).afterPropertiesSet());
        assertDoesNotThrow(() -> new OidcStartupValidator(full()
                .withProperty("social.proxy-auth.enabled", "false")).afterPropertiesSet());
    }

    @Test
    void onlyActiveOutsideLocalAuth() {
        var profile = OidcStartupValidator.class.getAnnotation(org.springframework.context.annotation.Profile.class);
        assertArrayEquals(new String[] {"!local-auth"}, profile.value());
    }
}
