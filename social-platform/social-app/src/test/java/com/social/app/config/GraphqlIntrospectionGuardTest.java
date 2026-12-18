package com.social.app.config;

import com.social.app.persistence.entity.UserEntity;
import com.social.app.persistence.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import reactor.core.publisher.Mono;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GraphqlIntrospectionGuardTest {

    private final UserRepository repo = Mockito.mock(UserRepository.class);
    private final GraphqlIntrospectionGuard guard = new GraphqlIntrospectionGuard(repo);

    @AfterEach void clear() { SecurityContextHolder.clearContext(); }

    private boolean passes(String doc, Long userId) {
        if (userId != null) {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(userId, null, java.util.List.of()));
        }
        var req = mock(WebGraphQlRequest.class);
        when(req.getDocument()).thenReturn(doc);
        when(req.toExecutionInput()).thenReturn(graphql.ExecutionInput.newExecutionInput(doc).build());
        var chain = mock(WebGraphQlInterceptor.Chain.class);
        when(chain.next(req)).thenReturn(Mono.empty());
        guard.intercept(req, chain);
        try { verify(chain).next(req); return true; } catch (AssertionError e) { return false; }
    }

    private void user(long id, boolean admin) {
        var u = mock(UserEntity.class);
        when(u.isAdmin()).thenReturn(admin);
        when(repo.findById(id)).thenReturn(Optional.of(u));
    }

    @Test void memberCannotIntrospect() {
        user(1, false);
        assertFalse(passes("{ __schema { types { name } } }", 1L));
    }

    @Test void adminCanIntrospect() {
        user(2, true);
        assertTrue(passes("{ __type(name:\"User\") { name } }", 2L));
    }

    @Test void memberNormalQueryPasses() {
        user(1, false);
        assertTrue(passes("{ me { id } }", 1L));
    }
}
