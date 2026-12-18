package com.social.app.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SOCENT-5: /graphql must require the OIDC session like the REST API. Runs the real SecurityConfig
 * (default, OIDC profile) with a stub /graphql endpoint; needs no database or other services.
 */
@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = GraphqlRequiresSignInTest.Cfg.class)
class GraphqlRequiresSignInTest {

    @RestController
    static class Stub {
        @PostMapping("/graphql")
        String graphql() {
            return "{\"data\":{\"user\":{\"email\":\"leaked@example.com\"}}}";
        }
    }

    @Configuration
    @org.springframework.web.servlet.config.annotation.EnableWebMvc
    @Import({SecurityConfig.class, JwtAuthFilter.class, Stub.class})
    static class Cfg {
        @Bean JwtUtil jwtUtil() { return new JwtUtil("test-only-placeholder-not-a-real-secret-0000", 60_000); }
        @Bean OidcLoginSuccessHandler ok() { return Mockito.mock(OidcLoginSuccessHandler.class); }
        @Bean OidcLoginFailureHandler fail() { return Mockito.mock(OidcLoginFailureHandler.class); }
        @Bean ClientRegistrationRepository clients() {
            return new InMemoryClientRegistrationRepository(ClientRegistration.withRegistrationId("hitorro")
                    .clientId("c").clientSecret("s").authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("http://localhost/cb").authorizationUri("http://idp/auth").tokenUri("http://idp/token").build());
        }
    }

    @Autowired WebApplicationContext ctx;
    @Autowired FilterChainProxy springSecurityFilterChain;

    private MockMvc mvc() {
        return MockMvcBuilders.webAppContextSetup(ctx).addFilters(springSecurityFilterChain).build();
    }

    @Test
    void graphqlWithoutSessionIs401() throws Exception {
        mvc().perform(post("/graphql").contentType("application/json").content("{\"query\":\"{ __schema { types { name } } }\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void graphqlWithSpoofedProxyHeadersIs401() throws Exception {
        mvc().perform(post("/graphql").contentType("application/json").content("{\"query\":\"{ me { id } }\"}")
                        .header("X-Cloudstack-User", "admin").header("X-Cloudstack-Roles", "admin")
                        .header("X-Debug-User-Id", "1"))
                .andExpect(status().isUnauthorized());
    }
}
