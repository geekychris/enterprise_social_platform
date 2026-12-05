package com.social.app.service;

import com.social.app.config.OidcRoleMapper;
import com.social.app.persistence.entity.UserEntity;
import com.social.app.persistence.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Turns a successful OIDC login into a local user profile (SOCENT-2).
 * Matching is by (issuer, subject), then by VERIFIED email only; never by username.
 */
@Service
public class OidcUserProvisioningService {

    private static final int MAX_USERNAME = 64;

    private final UserRepository userRepository;
    private final UserService userService;
    private final OidcRoleMapper roleMapper;

    public OidcUserProvisioningService(UserRepository userRepository, UserService userService,
                                       OidcRoleMapper roleMapper) {
        this.userRepository = userRepository;
        this.userService = userService;
        this.roleMapper = roleMapper;
    }

    @Transactional
    public UserEntity provision(String issuer, String subject, Map<String, Object> claims) {
        if (issuer == null || issuer.isBlank() || subject == null || subject.isBlank()) {
            throw new OidcAccessDeniedException("ID token has no issuer/subject");
        }
        OidcRoleMapper.Access access = roleMapper.resolve(claims);
        if (access == OidcRoleMapper.Access.NONE) {
            throw new OidcAccessDeniedException("No grant for this application");
        }
        boolean admin = access == OidcRoleMapper.Access.ADMIN;

        String email = str(claims, "email");
        String name = str(claims, "name");

        UserEntity user = userRepository.findByOidcIssuerAndOidcSubject(issuer, subject).orElse(null);
        if (user == null) {
            if (email == null) {
                throw new OidcAccessDeniedException("ID token has no email");
            }
            Optional<UserEntity> sameEmail = userRepository.findByEmailIgnoreCase(email);
            if (sameEmail.isPresent()) {
                UserEntity existing = sameEmail.get();
                if (!Boolean.TRUE.equals(emailVerified(claims))) {
                    throw new OidcAccessDeniedException("Email matches an existing account but is not verified");
                }
                if (existing.getOidcSubject() != null) {
                    throw new OidcAccessDeniedException("Email belongs to an account linked to another identity");
                }
                user = existing;
                user.setOidcIssuer(issuer);
                user.setOidcSubject(subject);
            } else {
                String username = uniqueUsername(str(claims, "preferred_username"), email);
                user = userService.create(username, name != null ? name : username, email, null, null);
                user.setOidcIssuer(issuer);
                user.setOidcSubject(subject);
            }
        } else {
            if (name != null) {
                user.setDisplayName(name);
            }
            if (email != null && !email.equalsIgnoreCase(user.getEmail())
                    && userRepository.findByEmailIgnoreCase(email).isEmpty()) {
                user.setEmail(email);
            }
        }
        user.setAdmin(admin);
        return userRepository.save(user);
    }

    private String uniqueUsername(String preferred, String email) {
        String base = sanitize(preferred);
        if (base.isEmpty()) {
            base = sanitize(email.contains("@") ? email.substring(0, email.indexOf('@')) : email);
        }
        if (base.isEmpty()) {
            base = "user";
        }
        if (base.length() > MAX_USERNAME - 8) {
            base = base.substring(0, MAX_USERNAME - 8);
        }
        String candidate = base;
        for (int i = 2; userRepository.findByUsername(candidate).isPresent(); i++) {
            candidate = i < 1000 ? base + i : base + "_" + UUID.randomUUID().toString().substring(0, 6);
        }
        return candidate;
    }

    static String sanitize(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static String str(Map<String, Object> claims, String key) {
        Object v = claims == null ? null : claims.get(key);
        if (v == null || v.toString().isBlank()) {
            return null;
        }
        return v.toString().trim();
    }

    private static Boolean emailVerified(Map<String, Object> claims) {
        Object v = claims.get("email_verified");
        if (v instanceof Boolean b) {
            return b;
        }
        return v != null && Boolean.parseBoolean(v.toString());
    }
}
