package com.social.app.config;

import com.social.app.persistence.entity.UserEntity;
import com.social.app.service.OidcAccessDeniedException;
import com.social.app.service.OidcUserProvisioningService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Arrays;

/**
 * Guards the cloud-stack proxy's identity headers (SOCENT-4). Requests reach the app through the
 * frontend pod and NodePorts that are reachable on the LAN, so source IP proves nothing; the proxy
 * proves itself with a shared secret instead.
 * <ul>
 *   <li>no {@code X-Cloudstack-*} header: untouched (browser sign-in is oauth2Login, which mints the app JWT);</li>
 *   <li>any such header without the correct secret, or while disabled: 401, whatever the path;</li>
 *   <li>correct secret: the subject/email/roles headers are mapped to a local user exactly like an OIDC login.</li>
 * </ul>
 * Header values and the secret are never logged.
 */
@Component
@Profile("!local-auth")
public class ProxyIdentityFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(ProxyIdentityFilter.class);

    private final ProxyAuthProperties props;
    private final OidcUserProvisioningService provisioning;
    private final String issuer;

    public ProxyIdentityFilter(ProxyAuthProperties props, OidcUserProvisioningService provisioning,
                               @Value("${spring.security.oauth2.client.provider.hitorro.issuer-uri:}") String issuer) {
        this.props = props;
        this.provisioning = provisioning;
        this.issuer = issuer;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        if (!hasProxyHeader(request)) {
            chain.doFilter(request, response);
            return;
        }
        if (!secretMatches(request)) {
            // Never say which part failed and never echo header values.
            log.warn("Rejected request with X-Cloudstack-* headers but no valid proxy secret ({} {})",
                    request.getMethod(), request.getRequestURI());
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        String subject = trimmed(request.getHeader(props.getSubjectHeader()));
        if (subject == null) {
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        Map<String, Object> claims = new HashMap<>();
        claims.put("sub", subject);
        putIfPresent(claims, "email", request.getHeader(props.getEmailHeader()));
        putIfPresent(claims, "name", request.getHeader(props.getNameHeader()));
        // The proxy has already authenticated the person; its email is as good as a verified one.
        claims.put("email_verified", true);
        String roles = trimmed(request.getHeader(props.getRolesHeader()));
        claims.put("roles", roles == null ? List.of()
                : Arrays.stream(roles.split("[\\s,]+")).filter(s -> !s.isEmpty()).toList());
        try {
            UserEntity user = provisioning.provision(issuer, subject, claims);
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(user.getId(), null, List.of()));
        } catch (OidcAccessDeniedException e) {
            log.warn("Proxy identity refused: {}", e.getMessage());
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean hasProxyHeader(HttpServletRequest request) {
        String prefix = props.getHeaderPrefix().toLowerCase(Locale.ROOT);
        for (String name : Collections.list(request.getHeaderNames())) {
            if (name.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private boolean secretMatches(HttpServletRequest request) {
        String expected = props.getSecret();
        String given = request.getHeader(props.getSecretHeader());
        if (!props.isEnabled() || expected == null || expected.isBlank() || given == null) {
            return false;
        }
        // Constant time over equal-length digests, so neither content nor length leaks.
        return MessageDigest.isEqual(sha256(expected), sha256(given));
    }

    private static byte[] sha256(String s) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void putIfPresent(Map<String, Object> m, String k, String v) {
        String t = trimmed(v);
        if (t != null) {
            m.put(k, t);
        }
    }

    private static String trimmed(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }
}
