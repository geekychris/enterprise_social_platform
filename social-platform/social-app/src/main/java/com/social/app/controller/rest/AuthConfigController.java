package com.social.app.controller.rest;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Tells the SPA which sign-in UI to show: the shared OIDC login, or (local-auth profile only) passwords. */
@RestController
@RequestMapping("/api/auth")
public class AuthConfigController {

    private final boolean local;

    public AuthConfigController(Environment env) {
        this.local = env.acceptsProfiles(Profiles.of("local-auth"));
    }

    @GetMapping("/config")
    public Map<String, String> config() {
        return Map.of("mode", local ? "local" : "oidc", "loginUrl", "/oauth2/authorization/hitorro");
    }
}
