package com.social.app.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Two mutually exclusive filter chains (SOCENT-2):
 * <ul>
 *   <li>default: OIDC sign-in only (oauth2Login, authorization code + PKCE). No password login, no debug bypass.</li>
 *   <li>{@code local-auth} profile: the legacy local password login and debug header, for development only.</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    static final String LOCAL_AUTH_PROFILE = "local-auth";
    static final String REGISTRATION_ID = "hitorro";

    private final JwtAuthFilter jwtAuthFilter;

    public SecurityConfig(JwtAuthFilter jwtAuthFilter) {
        this.jwtAuthFilter = jwtAuthFilter;
    }

    /** The proxy filter is added to the security chain only; keep the servlet container from also running it. */
    @Bean
    @Profile("!" + LOCAL_AUTH_PROFILE)
    public org.springframework.boot.web.servlet.FilterRegistrationBean<ProxyIdentityFilter> proxyIdentityFilterRegistration(
            ProxyIdentityFilter filter) {
        var reg = new org.springframework.boot.web.servlet.FilterRegistrationBean<>(filter);
        reg.setEnabled(false);
        return reg;
    }

    @Bean
    @Profile("!" + LOCAL_AUTH_PROFILE)
    public SecurityFilterChain oidcFilterChain(HttpSecurity http,
                                               ClientRegistrationRepository clients,
                                               OidcLoginSuccessHandler successHandler,
                                               OidcLoginFailureHandler failureHandler,
                                               ProxyIdentityFilter proxyIdentityFilter) throws Exception {
        var resolver = new DefaultOAuth2AuthorizationRequestResolver(clients, "/oauth2/authorization");
        // Always use PKCE, even though this is a confidential client.
        resolver.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());

        http
                .csrf(csrf -> csrf.disable())
                // The HTTP session is only used by the oauth2 handshake (state + PKCE verifier) and is
                // invalidated by the success/failure handlers; the API itself is stateless (app JWT).
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers("/api/auth/config").permitAll();
                    publicRules(auth);
                })
                .oauth2Login(o -> o
                        .authorizationEndpoint(a -> a.authorizationRequestResolver(resolver))
                        .successHandler(successHandler)
                        .failureHandler(failureHandler))
                .addFilterBefore(proxyIdentityFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    @Bean
    @Profile(LOCAL_AUTH_PROFILE)
    public SecurityFilterChain localAuthFilterChain(HttpSecurity http, DebugAuthFilter debugAuthFilter) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers("/api/auth/**").permitAll();
                    publicRules(auth);
                })
                .addFilterBefore(debugAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    private static void publicRules(
            org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer<HttpSecurity>
                    .AuthorizationManagerRequestMatcherRegistry auth) {
        auth
                .requestMatchers("/api/settings/**").permitAll()
                .requestMatchers("/api/v1/**").permitAll()
                .requestMatchers("/graphql").permitAll()
                .requestMatchers("/graphiql").permitAll()
                .requestMatchers("/uploads/**").permitAll()
                .requestMatchers("/api/media/**").permitAll()
                .requestMatchers("/api/branding").permitAll()
                .requestMatchers("/api/tenants/list").permitAll()
                .requestMatchers("/api/apps/**").permitAll()
                .requestMatchers("/api/**").authenticated()
                .anyRequest().permitAll();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
