package com.social.app.config;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.social.app.config.OidcRoleMapper.Access.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class OidcRoleMapperTest {

    private OidcRoleMapper mapper(String claim) {
        OidcProperties p = new OidcProperties();
        p.setRoleClaim(claim);
        return new OidcRoleMapper(p);
    }

    @Test
    void memberAndAdminFromArray() {
        OidcRoleMapper m = mapper("roles");
        assertEquals(MEMBER, m.resolve(Map.of("roles", List.of("member"))));
        assertEquals(ADMIN, m.resolve(Map.of("roles", List.of("member", "admin"))));
    }

    @Test
    void spaceAndCommaSeparatedString() {
        OidcRoleMapper m = mapper("roles");
        assertEquals(ADMIN, m.resolve(Map.of("roles", "member admin")));
        assertEquals(MEMBER, m.resolve(Map.of("roles", "other,member")));
    }

    @Test
    void noGrantIsNone() {
        OidcRoleMapper m = mapper("roles");
        assertEquals(NONE, m.resolve(Map.of("roles", List.of("viewer"))));
        assertEquals(NONE, m.resolve(Map.of("sub", "x")));
        assertEquals(NONE, m.resolve(Map.of("roles", 42)));
        assertEquals(NONE, m.resolve(null));
    }

    @Test
    void customAndNestedClaim() {
        assertEquals(ADMIN, mapper("groups").resolve(Map.of("groups", List.of("admin"))));
        assertEquals(MEMBER, mapper("realm_access.roles")
                .resolve(Map.of("realm_access", Map.of("roles", List.of("member")))));
    }
}
