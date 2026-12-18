package com.social.app.integration;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.social.app.config.JwtUtil;
import com.social.app.persistence.repository.UserRepository;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end OIDC sign-in against a MockWebServer acting as the identity provider (SOCENT-2).
 * Like the other integration tests this needs the usual infrastructure (PostgreSQL, Redis, Kafka).
 * Runs in the DEFAULT profile, so it also proves the default profile signs in via OIDC.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@org.junit.jupiter.api.Tag("integration")
class OidcLoginFlowIT {

    static final MockWebServer IDP = new MockWebServer();
    static final String CLIENT_ID = "worksphere-test";
    static final RSAKey KEY;
    static final AtomicReference<String> nonce = new AtomicReference<>();
    static final AtomicReference<Map<String, Object>> claims = new AtomicReference<>();
    static String issuer;

    static {
        try {
            KEY = new RSAKeyGenerator(2048).keyID("k1").generate();
            IDP.setDispatcher(new Dispatcher() {
                @Override
                public MockResponse dispatch(RecordedRequest r) throws InterruptedException {
                    try {
                        String path = r.getPath();
                        if (path.endsWith("/.well-known/openid-configuration")) {
                            return json("{\"issuer\":\"" + issuer + "\","
                                    + "\"authorization_endpoint\":\"" + issuer + "/authorize\","
                                    + "\"token_endpoint\":\"" + issuer + "/token\","
                                    + "\"jwks_uri\":\"" + issuer + "/jwks\","
                                    + "\"userinfo_endpoint\":\"" + issuer + "/userinfo\","
                                    + "\"subject_types_supported\":[\"public\"],"
                                    + "\"id_token_signing_alg_values_supported\":[\"RS256\"],"
                                    + "\"response_types_supported\":[\"code\"]}");
                        }
                        if (path.equals("/jwks")) {
                            return json(new JWKSet(KEY.toPublicJWK()).toString());
                        }
                        if (path.equals("/token")) {
                            return json("{\"access_token\":\"at\",\"token_type\":\"Bearer\",\"expires_in\":60,"
                                    + "\"id_token\":\"" + idToken() + "\"}");
                        }
                        if (path.equals("/userinfo")) {
                            return json(new com.fasterxml.jackson.databind.ObjectMapper()
                                    .writeValueAsString(claims.get()));
                        }
                        return json("{}");
                    } catch (Exception e) {
                        return new MockResponse().setResponseCode(500);
                    }
                }
            });
            IDP.start();
            issuer = "http://localhost:" + IDP.getPort();
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    static MockResponse json(String body) {
        return new MockResponse().setHeader("Content-Type", "application/json").setBody(body);
    }

    static String idToken() throws Exception {
        JWTClaimsSet.Builder b = new JWTClaimsSet.Builder()
                .issuer(issuer).audience(CLIENT_ID)
                .issueTime(new Date()).expirationTime(new Date(System.currentTimeMillis() + 60_000))
                .claim("nonce", nonce.get());
        claims.get().forEach(b::claim);
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("k1").build(), b.build());
        jwt.sign(new RSASSASigner(KEY));
        return jwt.serialize();
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("spring.security.oauth2.client.provider.hitorro.issuer-uri", () -> issuer);
        r.add("spring.security.oauth2.client.registration.hitorro.client-id", () -> CLIENT_ID);
        r.add("spring.security.oauth2.client.registration.hitorro.client-secret", () -> "secret");
        r.add("social.jwt.secret", () -> "test-only-placeholder-not-a-real-secret-0000");
    }

    @AfterAll
    static void stop() throws Exception {
        IDP.shutdown();
    }

    @LocalServerPort int port;
    @Autowired UserRepository users;
    @Autowired JwtUtil jwtUtil;

    final HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    private Map<String, Object> idClaims(String sub, String username, String name, Object roles) {
        Map<String, Object> c = new HashMap<>();
        c.put("sub", sub);
        c.put("preferred_username", username);
        c.put("email", username + "@example.test");
        c.put("email_verified", true);
        c.put("name", name);
        if (roles != null) {
            c.put("roles", roles);
        }
        return c;
    }

    private static Map<String, String> query(String url) {
        Map<String, String> out = new HashMap<>();
        String q = URI.create(url).getRawQuery();
        for (String kv : q.split("&")) {
            String[] p = kv.split("=", 2);
            out.put(p[0], URLDecoder.decode(p.length > 1 ? p[1] : "", StandardCharsets.UTF_8));
        }
        return out;
    }

    /** Runs the whole browser flow; returns the final Location of the callback response. */
    private String signIn() throws Exception {
        String base = "http://localhost:" + port;
        HttpResponse<String> start = http.send(
                HttpRequest.newBuilder(URI.create(base + "/oauth2/authorization/hitorro")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(302, start.statusCode());
        String authUrl = start.headers().firstValue("Location").orElseThrow();
        assertTrue(authUrl.startsWith(issuer + "/authorize"), authUrl);
        Map<String, String> q = query(authUrl);
        assertEquals("S256", q.get("code_challenge_method"));
        assertNotNull(q.get("code_challenge"));
        assertNotNull(q.get("state"));
        nonce.set(q.get("nonce"));
        String cookie = start.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];

        HttpResponse<String> cb = http.send(
                HttpRequest.newBuilder(URI.create(base + "/login/oauth2/code/hitorro?code=abc&state="
                        + java.net.URLEncoder.encode(q.get("state"), StandardCharsets.UTF_8)))
                        .header("Cookie", cookie).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(302, cb.statusCode());
        return cb.headers().firstValue("Location").orElseThrow();
    }

    @Test
    void firstLoginCreatesProfileAndSecondLoginReusesIt() throws Exception {
        String user = "oidc" + UUID.randomUUID().toString().substring(0, 8);
        String sub = "sub-" + user;
        claims.set(idClaims(sub, user, "First Name", List.of("member")));

        String loc = signIn();
        assertTrue(loc.contains("/auth/callback#token="), loc);
        String frag = loc.substring(loc.indexOf('#') + 1);
        String token = query("http://x/?" + frag).get("token");
        var created = users.findByOidcIssuerAndOidcSubject(issuer, sub).orElseThrow();
        assertEquals(user, created.getUsername());
        assertEquals("First Name", created.getDisplayName());
        assertFalse(created.isAdmin());
        assertEquals(created.getId(), jwtUtil.getUserIdFromToken(token));

        claims.set(idClaims(sub, user, "Second Name", List.of("admin")));
        signIn();
        var again = users.findByOidcIssuerAndOidcSubject(issuer, sub).orElseThrow();
        assertEquals(created.getId(), again.getId());
        assertEquals("Second Name", again.getDisplayName());
        assertTrue(again.isAdmin());
    }

    @Test
    void personWithoutGrantIsRefused() throws Exception {
        String user = "nogrant" + UUID.randomUUID().toString().substring(0, 8);
        claims.set(idClaims("sub-" + user, user, "No Grant", List.of("viewer")));

        String loc = signIn();
        // Absolute or relative depending on ForwardedHeaderFilter; the path+query is what matters.
        assertTrue(loc.endsWith("/login?error=access_denied"), loc);
        assertFalse(loc.contains("token"));
        assertTrue(users.findByOidcIssuerAndOidcSubject(issuer, "sub-" + user).isEmpty());
    }

    @Test
    void localPasswordLoginIsNotAvailableInDefaultProfile() throws Exception {
        String base = "http://localhost:" + port;
        for (String path : List.of("/api/auth/login", "/api/auth/register")) {
            HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(base + path))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"a\",\"password\":\"b\"}")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertTrue(r.statusCode() == 401 || r.statusCode() == 404, path + " -> " + r.statusCode());
        }
        HttpResponse<String> debug = http.send(HttpRequest.newBuilder(URI.create(base + "/api/users/me"))
                        .header("X-Debug-User-Id", "1").GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(401, debug.statusCode());
    }

    /** SOCENT-4: X-Cloudstack-* (and other proxy identity) headers grant nothing; only the app JWT does. */
    @Test
    void spoofedProxyIdentityHeadersGet401AndNeverChangeTheUser() throws Exception {
        String base = "http://localhost:" + port;
        HttpRequest.Builder spoofed = HttpRequest.newBuilder(URI.create(base + "/api/admin/dashboard")).GET()
                .header("X-Cloudstack-User", "chris").header("X-Cloudstack-Roles", "admin")
                .header("X-Cloudstack-Email", "chris@example.test").header("X-Cloudstack-Subject", "1")
                .header("X-Cloudstack-Proxy-Secret", "guess").header("X-Forwarded-User", "chris")
                .header("X-Debug-User-Id", "1");
        assertEquals(401, http.send(spoofed.build(), HttpResponse.BodyHandlers.ofString()).statusCode());

        String user = "spoof" + UUID.randomUUID().toString().substring(0, 8);
        claims.set(idClaims("sub-" + user, user, "Spoof Target", List.of("member")));
        String loc = signIn();
        String token = query("http://x/?" + loc.substring(loc.indexOf('#') + 1)).get("token");
        var me = users.findByOidcIssuerAndOidcSubject(issuer, "sub-" + user).orElseThrow();
        HttpResponse<String> r = http.send(spoofed.header("Authorization", "Bearer " + token).build(),
                HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> own = http.send(HttpRequest.newBuilder(URI.create(base + "/api/users/" + me.getId()))
                .header("Authorization", "Bearer " + token).header("X-Cloudstack-User", "chris").GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(200, own.statusCode(), "the token itself works: " + own.body());
        // signed in as a member: the spoofed admin role and user change nothing
        assertFalse(me.isAdmin());
        assertEquals(403, r.statusCode(), r.body());
    }
}
