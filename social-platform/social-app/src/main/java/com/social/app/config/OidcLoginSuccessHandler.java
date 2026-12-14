package com.social.app.config;

import com.social.app.persistence.entity.UserEntity;
import com.social.app.service.OidcAccessDeniedException;
import com.social.app.service.OidcUserProvisioningService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * After a successful OIDC login: provision/refresh the local profile, mint the app's own JWT and
 * hand it to the SPA in the URL fragment (never in the query string, so it stays out of server
 * logs and Referer headers). A person without a grant gets no token and no local user.
 */
@Component
@Profile("!local-auth")
public class OidcLoginSuccessHandler implements AuthenticationSuccessHandler {

    private static final Logger log = LoggerFactory.getLogger(OidcLoginSuccessHandler.class);

    private final OidcUserProvisioningService provisioning;
    private final JwtUtil jwtUtil;
    private final OidcProperties props;

    public OidcLoginSuccessHandler(OidcUserProvisioningService provisioning, JwtUtil jwtUtil, OidcProperties props) {
        this.provisioning = provisioning;
        this.jwtUtil = jwtUtil;
        this.props = props;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        String target;
        try {
            if (!(authentication.getPrincipal() instanceof OidcUser oidcUser)) {
                throw new OidcAccessDeniedException("Not an OIDC login");
            }
            String issuer = oidcUser.getIssuer() != null ? oidcUser.getIssuer().toString() : null;
            UserEntity user = provisioning.provision(issuer, oidcUser.getSubject(), oidcUser.getClaims());
            String token = jwtUtil.generateToken(user.getId(), user.getUsername());
            target = props.getFrontendCallbackPath()
                    + "#token=" + enc(token)
                    + "&userId=" + user.getId()
                    + "&username=" + enc(user.getUsername())
                    + "&admin=" + user.isAdmin();
        } catch (OidcAccessDeniedException e) {
            log.warn("OIDC login refused: {}", e.getMessage());
            target = "/login?error=access_denied";
        } finally {
            // The session only existed for the state/PKCE handshake; the SPA uses the app JWT from here on.
            HttpSession session = request.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            SecurityContextHolder.clearContext();
        }
        response.setHeader("Cache-Control", "no-store");
        response.sendRedirect(target);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
