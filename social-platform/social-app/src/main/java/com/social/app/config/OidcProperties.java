package com.social.app.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Application-side OIDC settings (SOCENT-2). Issuer/client credentials live under
 * spring.security.oauth2.client.* and come only from the environment; these are the
 * app's own mapping rules. Role names are configuration, not hard-coded.
 */
@Component
@ConfigurationProperties(prefix = "social.oidc")
public class OidcProperties {

    /** Claim (ID token or userinfo) that carries the person's roles. Dotted path allowed. */
    private String roleClaim = "roles";
    /** Role value that grants sign-in as a regular user. */
    private String memberRole = "member";
    /** Role value that grants sign-in as an administrator. */
    private String adminRole = "admin";
    /** SPA route that receives the app JWT in the URL fragment after a successful login. */
    private String frontendCallbackPath = "/auth/callback";

    public String getRoleClaim() { return roleClaim; }
    public void setRoleClaim(String roleClaim) { this.roleClaim = roleClaim; }

    public String getMemberRole() { return memberRole; }
    public void setMemberRole(String memberRole) { this.memberRole = memberRole; }

    public String getAdminRole() { return adminRole; }
    public void setAdminRole(String adminRole) { this.adminRole = adminRole; }

    public String getFrontendCallbackPath() { return frontendCallbackPath; }
    public void setFrontendCallbackPath(String frontendCallbackPath) { this.frontendCallbackPath = frontendCallbackPath; }
}
