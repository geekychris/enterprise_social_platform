package com.social.app.config;

import com.social.app.controller.graphql.MutationController;
import com.social.app.controller.graphql.QueryController;
import com.social.app.persistence.entity.UserEntity;
import com.social.app.persistence.repository.AttachmentRepository;
import com.social.app.persistence.repository.FollowRepository;
import com.social.app.persistence.repository.UserRepository;
import com.social.app.search.OpenSearchService;
import com.social.app.service.*;
import com.social.core.dto.UserDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.graphql.GraphQlAutoConfiguration;
import org.springframework.boot.autoconfigure.graphql.servlet.GraphQlWebMvcAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SOCENT-5: the real /graphql endpoint (real schema, QueryController/MutationController, SecurityConfig
 * and GraphqlIntrospectionGuard) with the service layer mocked. No database needed.
 */
@ExtendWith(SpringExtension.class)
@WebAppConfiguration
@ContextConfiguration(classes = GraphqlRealEndpointTest.Cfg.class)
@TestPropertySource(properties = "spring.graphql.schema.locations=classpath:graphql/")
class GraphqlRealEndpointTest {

    static final String SECRET = UUID.randomUUID() + "-" + UUID.randomUUID();

    @Configuration
    @ImportAutoConfiguration({JacksonAutoConfiguration.class, HttpMessageConvertersAutoConfiguration.class,
            GraphQlAutoConfiguration.class, GraphQlWebMvcAutoConfiguration.class})
    @org.springframework.web.servlet.config.annotation.EnableWebMvc
    @Import({SecurityConfig.class, JwtAuthFilter.class, GraphqlIntrospectionGuard.class,
            QueryController.class, MutationController.class})
    static class Cfg {
        @Bean JwtUtil jwtUtil() { return new JwtUtil(SECRET, 60_000); }
        @Bean OidcLoginSuccessHandler ok() { return mock(OidcLoginSuccessHandler.class); }
        @Bean OidcLoginFailureHandler fail() { return mock(OidcLoginFailureHandler.class); }
        @Bean ClientRegistrationRepository clients() {
            return new InMemoryClientRegistrationRepository(ClientRegistration.withRegistrationId("hitorro")
                    .clientId("example").clientSecret("changeme")
                    .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                    .redirectUri("http://localhost/cb").authorizationUri("http://idp/auth")
                    .tokenUri("http://idp/token").build());
        }
        @Bean UserRepository userRepository() { return mock(UserRepository.class); }
        @Bean UserService userService() { return mock(UserService.class); }
        @Bean PostService postService() { return mock(PostService.class); }
        @Bean CommentService commentService() { return mock(CommentService.class); }
        @Bean FeedService feedService() { return mock(FeedService.class); }
        @Bean OpenSearchService openSearchService() { return mock(OpenSearchService.class); }
        @Bean AttachmentRepository attachmentRepository() { return mock(AttachmentRepository.class); }
        @Bean AttachmentService attachmentService() { return mock(AttachmentService.class); }
        @Bean ReactionService reactionService() { return mock(ReactionService.class); }
        @Bean FollowRepository followRepository() { return mock(FollowRepository.class); }
        @Bean ApplicationEventPublisher publisher() { return mock(ApplicationEventPublisher.class); }
        @Bean EntityEventService entityEventService() { return mock(EntityEventService.class); }
    }

    @Autowired WebApplicationContext ctx;
    @Autowired FilterChainProxy springSecurityFilterChain;
    @Autowired UserRepository userRepository;
    @Autowired UserService userService;
    @Autowired JwtUtil jwtUtil;

    private MockMvc mvc() {
        return MockMvcBuilders.webAppContextSetup(ctx).addFilters(springSecurityFilterChain).build();
    }

    private static String body(String query) {
        return "{\"query\":\"" + query.replace("\"", "\\\"") + "\"}";
    }

    private String call(String query, String token, int expectedStatus) throws Exception {
        var req = post("/graphql").contentType("application/json").accept("application/json").content(body(query));
        if (token != null) req.header("Authorization", "Bearer " + token);
        MvcResult r = mvc().perform(req).andExpect(status().is(expectedStatus)).andReturn();
        return r.getResponse().getContentAsString();
    }

    private String member(long id, boolean admin) {
        var entity = mock(UserEntity.class);
        when(entity.isAdmin()).thenReturn(admin);
        when(userRepository.findById(id)).thenReturn(Optional.of(entity));
        var dto = new UserDto(id, "u" + id, "User " + id, "u" + id + "@example.com", null, null, null, "PUBLIC",
                0, 0, admin, null, null, null, null, null, null, null, null, null, null, null, null);
        when(userService.getById(id)).thenReturn(Optional.of(entity));
        when(userService.toDto(any(UserEntity.class))).thenReturn(dto);
        return jwtUtil.generateToken(id, "u" + id);
    }

    @Test
    void anonymousQueryAndMutationAre401() throws Exception {
        call("{ me { id } }", null, 401);
        call("mutation { follow(targetId: 2) }", null, 401);
        call("{ __schema { types { name } } }", null, 401);
    }

    @Test
    void spoofedProxyHeadersAre401() throws Exception {
        mvc().perform(post("/graphql").contentType("application/json").content(body("{ me { id } }"))
                .header("X-Cloudstack-User", "admin").header("X-Cloudstack-Roles", "admin"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void memberQueryReturnsOwnData() throws Exception {
        String out = call("{ me { id username } }", member(7, false), 200);
        assertTrue(out.contains("\"username\":\"u7\""), out);
    }

    @Test
    void memberIntrospectionIsDenied() throws Exception {
        String token = member(7, false);
        for (String q : new String[]{"{ __schema { types { name } } }", "{ __type(name: \"User\") { name } }",
                "{ a: __schema { queryType { name } } }"}) {
            String out = call(q, token, 200);
            assertTrue(out.contains("Introspection requires admin access"), out);
            assertTrue(!out.contains("\"types\":["), out);
        }
    }

    @Test
    void adminIntrospectionIsAllowed() throws Exception {
        String out = call("{ __schema { queryType { name } } }", member(9, true), 200);
        assertTrue(out.contains("\"name\":\"Query\""), out);
    }
}
