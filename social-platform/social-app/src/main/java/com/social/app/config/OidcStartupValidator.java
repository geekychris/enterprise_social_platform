package com.social.app.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** Outside the explicit local-auth profile the app must not start without its OIDC client configuration. */
@Component
@Profile("!local-auth")
public class OidcStartupValidator implements InitializingBean {

    private final Environment env;

    public OidcStartupValidator(Environment env) {
        this.env = env;
    }

    @Override
    public void afterPropertiesSet() {
        List<String> missing = new ArrayList<>();
        for (String key : new String[] {
                "spring.security.oauth2.client.provider.hitorro.issuer-uri",
                "spring.security.oauth2.client.registration.hitorro.client-id",
                "spring.security.oauth2.client.registration.hitorro.client-secret"}) {
            String v = env.getProperty(key);
            if (v == null || v.isBlank()) {
                missing.add(key);
            }
        }
        if (Boolean.parseBoolean(env.getProperty("social.proxy-auth.enabled", "false"))) {
            String s = env.getProperty("social.proxy-auth.secret");
            if (s == null || s.isBlank()) {
                throw new IllegalStateException("PROXY_AUTH_ENABLED is true but PROXY_AUTH_SECRET is empty: "
                        + "set the shared secret the cloud-stack proxy sends, or disable proxy auth.");
            }
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException("OIDC is not configured: set OIDC_ISSUER_URI, OIDC_CLIENT_ID and "
                    + "OIDC_CLIENT_SECRET (missing: " + missing + "), or run with SPRING_PROFILES_ACTIVE=local-auth "
                    + "for local development only.");
        }
    }
}
