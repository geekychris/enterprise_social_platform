package com.social.app.config;

import com.social.app.persistence.entity.UserEntity;
import com.social.app.service.OidcAccessDeniedException;
import com.social.app.service.OidcUserProvisioningService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.*;

class OidcLoginSuccessHandlerTest {

    private static final String SECRET = "test-only-placeholder-not-a-real-secret-0000";

    private TestingAuthenticationToken auth() {
        OidcIdToken idToken = OidcIdToken.withTokenValue("t")
                .issuer("https://auth.example.test").subject("sub-1")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        return new TestingAuthenticationToken(new DefaultOidcUser(List.of(), idToken), null);
    }

    @Test
    void mintsAppJwtIntoFragment() throws Exception {
        OidcUserProvisioningService prov = mock(OidcUserProvisioningService.class);
        UserEntity u = new UserEntity();
        u.setId(42L);
        u.setUsername("ada");
        u.setAdmin(true);
        when(prov.provision(eq("https://auth.example.test"), eq("sub-1"), anyMap())).thenReturn(u);
        JwtUtil jwt = new JwtUtil(SECRET, 60000);
        var handler = new OidcLoginSuccessHandler(prov, jwt, new OidcProperties());

        MockHttpServletResponse res = new MockHttpServletResponse();
        handler.onAuthenticationSuccess(new MockHttpServletRequest(), res, auth());

        String loc = res.getRedirectedUrl();
        assertTrue(loc.startsWith("/auth/callback#token="), loc);
        assertTrue(loc.contains("&userId=42") && loc.contains("&admin=true"), loc);
        String token = loc.substring(loc.indexOf("token=") + 6, loc.indexOf('&'));
        assertEquals(42L, jwt.getUserIdFromToken(token));
    }

    @Test
    void refusedPersonGetsNoToken() throws Exception {
        OidcUserProvisioningService prov = mock(OidcUserProvisioningService.class);
        when(prov.provision(any(), any(), anyMap())).thenThrow(new OidcAccessDeniedException("no grant"));
        var handler = new OidcLoginSuccessHandler(prov, new JwtUtil(SECRET, 60000), new OidcProperties());

        MockHttpServletRequest req = new MockHttpServletRequest();
        req.getSession(true);
        MockHttpServletResponse res = new MockHttpServletResponse();
        handler.onAuthenticationSuccess(req, res, auth());

        assertEquals("/login?error=access_denied", res.getRedirectedUrl());
        assertFalse(res.getRedirectedUrl().contains("token"));
        assertTrue(req.getSession(false) == null || ((org.springframework.mock.web.MockHttpSession) req.getSession(false)).isInvalid());
    }
}
