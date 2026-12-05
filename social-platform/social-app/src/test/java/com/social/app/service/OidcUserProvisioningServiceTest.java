package com.social.app.service;

import com.social.app.config.OidcProperties;
import com.social.app.config.OidcRoleMapper;
import com.social.app.persistence.entity.UserEntity;
import com.social.app.persistence.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class OidcUserProvisioningServiceTest {

    static final String ISS = "https://auth.example.test";

    UserRepository repo = mock(UserRepository.class);
    UserService userService = mock(UserService.class);
    OidcUserProvisioningService service;

    @BeforeEach
    void setUp() {
        service = new OidcUserProvisioningService(repo, userService, new OidcRoleMapper(new OidcProperties()));
        when(repo.findByOidcIssuerAndOidcSubject(anyString(), anyString())).thenReturn(Optional.empty());
        when(repo.findByEmailIgnoreCase(anyString())).thenReturn(Optional.empty());
        when(repo.findByUsername(anyString())).thenReturn(Optional.empty());
        when(repo.save(any(UserEntity.class))).thenAnswer(i -> i.getArgument(0));
        when(userService.create(anyString(), anyString(), anyString(), any(), any())).thenAnswer(i -> {
            UserEntity u = new UserEntity();
            u.setId(7L);
            u.setUsername(i.getArgument(0));
            u.setDisplayName(i.getArgument(1));
            u.setEmail(i.getArgument(2));
            return u;
        });
    }

    private Map<String, Object> claims(Object roles) {
        Map<String, Object> c = new HashMap<>();
        c.put("preferred_username", "ada");
        c.put("email", "ada@example.test");
        c.put("email_verified", true);
        c.put("name", "Ada L");
        if (roles != null) {
            c.put("roles", roles);
        }
        return c;
    }

    @Test
    void firstLoginCreatesProfileFromClaims() {
        UserEntity u = service.provision(ISS, "sub-1", claims(List.of("member")));
        assertEquals("ada", u.getUsername());
        assertEquals("Ada L", u.getDisplayName());
        assertEquals("ada@example.test", u.getEmail());
        assertEquals("sub-1", u.getOidcSubject());
        assertEquals(ISS, u.getOidcIssuer());
        assertFalse(u.isAdmin());
        verify(userService).create("ada", "Ada L", "ada@example.test", null, null);
    }

    @Test
    void adminRoleSetsAdminAndIsRevokedLater() {
        UserEntity u = service.provision(ISS, "sub-1", claims(List.of("admin")));
        assertTrue(u.isAdmin());
        when(repo.findByOidcIssuerAndOidcSubject(ISS, "sub-1")).thenReturn(Optional.of(u));
        UserEntity again = service.provision(ISS, "sub-1", claims(List.of("member")));
        assertFalse(again.isAdmin());
        verify(userService, times(1)).create(anyString(), anyString(), anyString(), any(), any());
    }

    @Test
    void secondLoginReusesProfileAndUpdatesDisplayName() {
        UserEntity existing = new UserEntity();
        existing.setId(5L);
        existing.setUsername("ada");
        existing.setEmail("ada@example.test");
        existing.setDisplayName("Old");
        when(repo.findByOidcIssuerAndOidcSubject(ISS, "sub-1")).thenReturn(Optional.of(existing));
        UserEntity u = service.provision(ISS, "sub-1", claims(List.of("member")));
        assertSame(existing, u);
        assertEquals("Ada L", u.getDisplayName());
        verify(userService, never()).create(anyString(), anyString(), anyString(), any(), any());
    }

    @Test
    void noGrantIsRefusedAndCreatesNothing() {
        assertThrows(OidcAccessDeniedException.class, () -> service.provision(ISS, "sub-1", claims(List.of("viewer"))));
        assertThrows(OidcAccessDeniedException.class, () -> service.provision(ISS, "sub-1", claims(null)));
        verify(userService, never()).create(anyString(), anyString(), anyString(), any(), any());
        verify(repo, never()).save(any(UserEntity.class));
    }

    @Test
    void takenUsernameGetsSuffix() {
        when(repo.findByUsername("ada")).thenReturn(Optional.of(new UserEntity()));
        service.provision(ISS, "sub-1", claims(List.of("member")));
        verify(userService).create(eq("ada2"), anyString(), anyString(), any(), any());
    }

    @Test
    void verifiedEmailLinksExistingUnlinkedAccount() {
        UserEntity existing = new UserEntity();
        existing.setId(3L);
        existing.setEmail("ada@example.test");
        when(repo.findByEmailIgnoreCase("ada@example.test")).thenReturn(Optional.of(existing));
        UserEntity u = service.provision(ISS, "sub-1", claims(List.of("member")));
        assertSame(existing, u);
        assertEquals("sub-1", u.getOidcSubject());
        verify(userService, never()).create(anyString(), anyString(), anyString(), any(), any());
    }

    @Test
    void unverifiedEmailNeverLinks() {
        UserEntity existing = new UserEntity();
        existing.setEmail("ada@example.test");
        when(repo.findByEmailIgnoreCase("ada@example.test")).thenReturn(Optional.of(existing));
        Map<String, Object> c = claims(List.of("member"));
        c.put("email_verified", false);
        assertThrows(OidcAccessDeniedException.class, () -> service.provision(ISS, "sub-1", c));
        assertNull(existing.getOidcSubject());
    }

    @Test
    void emailOfAccountLinkedToAnotherIdentityIsRefused() {
        UserEntity existing = new UserEntity();
        existing.setOidcSubject("someone-else");
        when(repo.findByEmailIgnoreCase("ada@example.test")).thenReturn(Optional.of(existing));
        assertThrows(OidcAccessDeniedException.class,
                () -> service.provision(ISS, "sub-1", claims(List.of("member"))));
    }
}
