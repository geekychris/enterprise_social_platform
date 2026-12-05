package com.social.app.config;

import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Maps the provider's role claim to the app's access level. */
@Component
public class OidcRoleMapper {

    public enum Access { NONE, MEMBER, ADMIN }

    private final OidcProperties props;

    public OidcRoleMapper(OidcProperties props) {
        this.props = props;
    }

    public Access resolve(Map<String, Object> claims) {
        Set<String> roles = rolesFrom(claims);
        if (roles.contains(props.getAdminRole())) {
            return Access.ADMIN;
        }
        if (roles.contains(props.getMemberRole())) {
            return Access.MEMBER;
        }
        return Access.NONE;
    }

    /** Accepts a JSON array, a space/comma separated string, or a nested claim path (a.b.c). */
    Set<String> rolesFrom(Map<String, Object> claims) {
        Set<String> out = new LinkedHashSet<>();
        if (claims == null) {
            return out;
        }
        Object value = lookup(claims, props.getRoleClaim());
        if (value instanceof Collection<?> c) {
            for (Object o : c) {
                if (o != null && !o.toString().isBlank()) {
                    out.add(o.toString().trim());
                }
            }
        } else if (value instanceof String s) {
            for (String part : s.split("[\\s,]+")) {
                if (!part.isBlank()) {
                    out.add(part);
                }
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Object lookup(Map<String, Object> claims, String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        if (claims.containsKey(path)) {
            return claims.get(path);
        }
        Object current = claims;
        for (String part : path.split("\\.")) {
            if (!(current instanceof Map<?, ?> m)) {
                return null;
            }
            current = ((Map<String, Object>) m).get(part);
        }
        return current;
    }
}
