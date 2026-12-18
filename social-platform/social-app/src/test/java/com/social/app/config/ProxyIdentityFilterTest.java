package com.social.app.config;

import com.social.app.persistence.entity.UserEntity;
import com.social.app.service.OidcAccessDeniedException;
import com.social.app.service.OidcUserProvisioningService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ProxyIdentityFilterTest {

    static final String ISSUER = "https://auth.example.test";
    final String secret = UUID.randomUUID() + UUID.randomUUID().toString();
    ProxyAuthProperties props;
    OidcUserProvisioningService prov;
    ProxyIdentityFilter filter;

    @BeforeEach
    void setUp() {
        props = new ProxyAuthProperties();
        props.setEnabled(true);
        props.setSecret(secret);
        prov = mock(OidcUserProvisioningService.class);
        filter = new ProxyIdentityFilter(props, prov, ISSUER);
    }

    @AfterEach
    void clear() { SecurityContextHolder.clearContext(); }

    private MockHttpServletResponse run(MockHttpServletRequest req, MockFilterChain chain) throws Exception {
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, chain);
        return res;
    }

    private MockHttpServletRequest req() { return new MockHttpServletRequest("GET", "/api/users/me"); }

    @Test
    void noProxyHeadersPassesThrough() throws Exception {
        MockFilterChain chain = new MockFilterChain();
        MockHttpServletResponse res = run(req(), chain);
        assertEquals(200, res.getStatus());
        assertNotNull(chain.getRequest());
        verifyNoInteractions(prov);
    }

    @Test
    void headerWithoutSecretIs401() throws Exception {
        MockHttpServletRequest r = req();
        r.addHeader("X-Cloudstack-Subject", "someone");
        MockFilterChain chain = new MockFilterChain();
        assertEquals(401, run(r, chain).getStatus());
        assertNull(chain.getRequest());
        verifyNoInteractions(prov);
    }

    @Test
    void wrongSecretIs401() throws Exception {
        MockHttpServletRequest r = req();
        r.addHeader("X-Cloudstack-Subject", "someone");
        r.addHeader("X-Cloudstack-Proxy-Secret", secret + "x");
        assertEquals(401, run(r, new MockFilterChain()).getStatus());
        verifyNoInteractions(prov);
    }

    @Test
    void headerNameMatchIsCaseInsensitive() throws Exception {
        MockHttpServletRequest r = req();
        r.addHeader("x-cloudstack-user", "someone");
        assertEquals(401, run(r, new MockFilterChain()).getStatus());
    }

    @Test
    void disabledMeansEvenCorrectSecretIs401() throws Exception {
        props.setEnabled(false);
        MockHttpServletRequest r = req();
        r.addHeader("X-Cloudstack-Subject", "someone");
        r.addHeader("X-Cloudstack-Proxy-Secret", secret);
        assertEquals(401, run(r, new MockFilterChain()).getStatus());
        verifyNoInteractions(prov);
    }

    @Test
    void enabledWithBlankSecretRejectsEverything() throws Exception {
        props.setSecret("");
        MockHttpServletRequest r = req();
        r.addHeader("X-Cloudstack-Subject", "someone");
        r.addHeader("X-Cloudstack-Proxy-Secret", "");
        assertEquals(401, run(r, new MockFilterChain()).getStatus());
    }

    @Test
    void correctSecretAuthenticatesMappedUser() throws Exception {
        UserEntity u = new UserEntity();
        u.setId(7L);
        when(prov.provision(eq(ISSUER), eq("sub-1"), anyMap())).thenReturn(u);
        MockHttpServletRequest r = req();
        r.addHeader("X-Cloudstack-Proxy-Secret", secret);
        r.addHeader("X-Cloudstack-Subject", "sub-1");
        r.addHeader("X-Cloudstack-Email", "a@example.test");
        r.addHeader("X-Cloudstack-Roles", "member admin");
        MockFilterChain chain = new MockFilterChain();
        assertEquals(200, run(r, chain).getStatus());
        assertNotNull(chain.getRequest());
        assertEquals(7L, SecurityContextHolder.getContext().getAuthentication().getPrincipal());
        @SuppressWarnings("unchecked")
        var cap = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(prov).provision(eq(ISSUER), eq("sub-1"), cap.capture());
        assertEquals("a@example.test", cap.getValue().get("email"));
        assertEquals(java.util.List.of("member", "admin"), cap.getValue().get("roles"));
    }

    @Test
    void validSecretButNoGrantIs403() throws Exception {
        when(prov.provision(any(), any(), anyMap())).thenThrow(new OidcAccessDeniedException("No grant"));
        MockHttpServletRequest r = req();
        r.addHeader("X-Cloudstack-Proxy-Secret", secret);
        r.addHeader("X-Cloudstack-Subject", "sub-1");
        assertEquals(403, run(r, new MockFilterChain()).getStatus());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void validSecretWithoutSubjectIs401() throws Exception {
        MockHttpServletRequest r = req();
        r.addHeader("X-Cloudstack-Proxy-Secret", secret);
        assertEquals(401, run(r, new MockFilterChain()).getStatus());
    }

    @Test
    void responseBodyDoesNotEchoHeaders() throws Exception {
        MockHttpServletRequest r = req();
        r.addHeader("X-Cloudstack-Subject", "marker-subject");
        r.addHeader("X-Cloudstack-Proxy-Secret", "marker-guess");
        String body = run(r, new MockFilterChain()).getContentAsString();
        assertFalse(body.contains("marker"));
    }
}
