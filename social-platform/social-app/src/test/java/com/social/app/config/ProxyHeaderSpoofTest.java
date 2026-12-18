package com.social.app.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;

/**
 * SOCENT-4: behind the cloud-stack proxy every request carries X-Cloudstack-* identity headers, and a
 * LAN client can send its own. The app never reads them: identity comes only from its own OIDC sign-in
 * (the app JWT). The full security chain answering 401 is in OidcLoginFlowIT.
 */
class ProxyHeaderSpoofTest {

    static final List<String> SPOOFS = List.of("X-Cloudstack-User", "X-Cloudstack-Roles", "X-Cloudstack-Email",
            "X-Cloudstack-Subject", "X-Cloudstack-Proxy-Secret", "X-Forwarded-User", "X-Remote-User", "X-Debug-User-Id");

    @RestController
    static class Probe {
        @GetMapping("/api/users/me")
        String who() {
            Authentication a = SecurityContextHolder.getContext().getAuthentication();
            return a == null ? "anonymous" : String.valueOf(a.getPrincipal());
        }
    }

    final JwtUtil jwt = new JwtUtil("test-only-placeholder-not-a-real-secret-0000", 60_000);
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new Probe()).addFilters(new JwtAuthFilter(jwt)).build();
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private static MockHttpServletRequestBuilder spoofed() {
        MockHttpServletRequestBuilder b = get("/api/users/me");
        for (String h : SPOOFS) {
            b = b.header(h, h.endsWith("Roles") ? "admin" : "1");
        }
        return b;
    }

    @Test
    void spoofedIdentityHeadersAloneStayAnonymous() throws Exception {
        mvc.perform(spoofed()).andExpect(content().string("anonymous"));
    }

    @Test
    void spoofedIdentityHeadersDoNotChangeTheSignedInUser() throws Exception {
        String token = jwt.generateToken(7L, "seven");
        mvc.perform(spoofed().header("Authorization", "Bearer " + token)).andExpect(content().string("7"));
    }

    @Test
    void noMainSourceReadsProxyIdentityHeaders() throws IOException {
        try (Stream<Path> files = Files.walk(Path.of("src/main"))) {
            for (Path f : files.filter(Files::isRegularFile).toList()) {
                String s = Files.readString(f).toLowerCase();
                assertTrue(!s.contains("x-cloudstack") && !s.contains("x-forwarded-user") && !s.contains("x-remote-user"),
                        f + " reads a proxy identity header; WorkSphere's identity must come from its own OIDC sign-in");
            }
        }
    }
}
