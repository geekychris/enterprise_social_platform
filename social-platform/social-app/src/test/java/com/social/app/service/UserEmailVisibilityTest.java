package com.social.app.service;

import com.social.app.persistence.entity.UserEntity;
import com.social.app.persistence.repository.FollowRepository;
import com.social.app.persistence.repository.UserRepository;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** SOCENT-6: email is shown to the user themself and to admins only. */
class UserEmailVisibilityTest {
    private final UserRepository users = mock(UserRepository.class);
    private final UserService svc = new UserService(users, mock(FollowRepository.class), null, null, null);

    private UserEntity user(long id, boolean admin) {
        UserEntity u = new UserEntity();
        u.setId(id);
        u.setUsername("u" + id);
        u.setEmail("u" + id + "@example.com");
        u.setAdmin(admin);
        when(users.findById(id)).thenReturn(Optional.of(u));
        return u;
    }

    @Test
    void emailHiddenFromOtherMembersAndAnonymous() {
        UserEntity target = user(2, false);
        user(1, false);
        assertNull(svc.toDtoFor(target, 1L).email());
        assertNull(svc.toDtoFor(target, null).email());
    }

    @Test
    void emailShownToSelfAndAdmin() {
        UserEntity target = user(2, false);
        user(9, true);
        assertEquals("u2@example.com", svc.toDtoFor(target, 2L).email());
        assertEquals("u2@example.com", svc.toDtoFor(target, 9L).email());
    }
}
