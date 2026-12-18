package com.social.app.config;

import com.social.app.persistence.repository.UserRepository;
import org.springframework.graphql.server.WebGraphQlInterceptor;
import org.springframework.graphql.server.WebGraphQlRequest;
import org.springframework.graphql.server.WebGraphQlResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import graphql.GraphqlErrorBuilder;

import java.util.List;
import java.util.regex.Pattern;

/** SOCENT-5: GraphQL introspection (__schema / __type) is available to admins only. */
@Component
public class GraphqlIntrospectionGuard implements WebGraphQlInterceptor {

    private static final Pattern INTROSPECTION = Pattern.compile("__(schema|type)\\b");

    private final UserRepository userRepository;

    public GraphqlIntrospectionGuard(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public Mono<WebGraphQlResponse> intercept(WebGraphQlRequest request, Chain chain) {
        if (INTROSPECTION.matcher(request.getDocument()).find() && !isAdmin()) {
            var error = GraphqlErrorBuilder.newError().message("Introspection requires admin access").build();
            return Mono.just(new WebGraphQlResponse(
                    new org.springframework.graphql.support.DefaultExecutionGraphQlResponse(
                            request.toExecutionInput(),
                            graphql.ExecutionResult.newExecutionResult().errors(List.of(error)).build())));
        }
        return chain.next(request);
    }

    private boolean isAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof Long id)) return false;
        return userRepository.findById(id).map(u -> u.isAdmin()).orElse(false);
    }
}
