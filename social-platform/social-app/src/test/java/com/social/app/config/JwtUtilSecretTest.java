package com.social.app.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** SOCENT-1: the app must refuse to start without a usable JWT secret. */
class JwtUtilSecretTest {

    @Test
    void rejectsNullSecret() {
        assertThrows(IllegalStateException.class, () -> new JwtUtil(null, 1000L));
    }

    @Test
    void rejectsShortSecret() {
        assertThrows(IllegalStateException.class, () -> new JwtUtil("short", 1000L));
    }

    @Test
    void acceptsSufficientlyLongSecret() {
        assertDoesNotThrow(() -> new JwtUtil("x".repeat(32), 1000L));
    }
}
