package com.social.app.config;

import com.social.app.persistence.entity.UserEntity;
import com.social.app.service.OidcUserProvisioningService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** A spoofed X-Cloudstack-* header from anyone but the proxy gets 401, on protected and public paths. */
class ProxyHeaderSpoofTest {

    @RestController
    static class Probe {
        @GetMapping({"/api/users/me", "/graphql", "/uploads/x", "/"})
        String who() {
            Authentication a = SecurityContextHolder.getContext().getAuthentication();
            return a == null ? "anonymous" : String.valueOf(a.getPrincipal());
        }
    }

    final String secret = UUID.randomUUID().toString() + UUID.randomUUID();
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        ProxyAuthProperties p = new ProxyAuthProperties();
        p.setEnabled(true);
        p.setSecret(secret);
        OidcUserProvisioningService prov = mock(OidcUserProvisioningService.class);
        UserEntity u = new UserEntity();
        u.setId(5L);
        when(prov.provision(any(), any(), anyMap())).thenReturn(u);
        mvc = MockMvcBuilders.standaloneSetup(new Probe())
                .addFilters(new ProxyIdentityFilter(p, prov, "https://auth.example.test"))
                .build();
    }

    @AfterEach
    void clear() { SecurityContextHolder.clearContext(); }

    @Test
    void spoofedHeaderWithoutSecretIs401EverywhereIncludingPublicPaths() throws Exception {
        for (String path : new String[] {"/api/users/me", "/graphql", "/uploads/x", "/"}) {
            mvc.perform(get(path).header("X-Cloudstack-Subject", "admin")).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void wrongSecretIs401() throws Exception {
        mvc.perform(get("/api/users/me").header("X-Cloudstack-Subject", "admin")
                .header("X-Cloudstack-Proxy-Secret", "nope")).andExpect(status().isUnauthorized());
    }

    @Test
    void correctSecretWithMemberRoleIs200AsMappedUser() throws Exception {
        mvc.perform(get("/api/users/me").header("X-Cloudstack-Subject", "s")
                .header("X-Cloudstack-Roles", "member")
                .header("X-Cloudstack-Proxy-Secret", secret))
                .andExpect(status().isOk()).andExpect(content().string("5"));
    }

    @Test
    void plainRequestAndDebugHeaderStayAnonymous() throws Exception {
        mvc.perform(get("/api/users/me")).andExpect(status().isOk()).andExpect(content().string("anonymous"));
        // the OIDC chain has no DebugAuthFilter: X-Debug-User-Id is just an unknown header
        mvc.perform(get("/api/users/me").header("X-Debug-User-Id", "1"))
                .andExpect(status().isOk()).andExpect(content().string("anonymous"));
    }

    @Test
    void oidcChainRegistersProxyFilterBeforeJwt() throws Exception {
        String src = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/java/com/social/app/config/SecurityConfig.java"));
        int proxy = src.indexOf("addFilterBefore(proxyIdentityFilter");
        int jwt = src.indexOf("addFilterBefore(jwtAuthFilter");
        org.junit.jupiter.api.Assertions.assertTrue(proxy > 0 && proxy < jwt, "proxy filter must precede JWT filter");
    }
}
