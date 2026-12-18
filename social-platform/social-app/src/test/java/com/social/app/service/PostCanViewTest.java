package com.social.app.service;

import com.social.app.persistence.entity.MembershipEntity;
import com.social.app.persistence.entity.PostEntity;
import com.social.app.persistence.repository.*;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** SOCENT-6: the single read check. */
class PostCanViewTest {
    private final MembershipRepository memberships = mock(MembershipRepository.class);
    private final PageMembershipRepository pages = mock(PageMembershipRepository.class);
    private final FollowRepository follows = mock(FollowRepository.class);
    private final PostService svc = new PostService(null, null, null, null, null, null, null, null, null, null, null,
            null, null, null, memberships, pages, follows);

    private PostEntity post(String vis, String tt, Long tid) {
        PostEntity p = new PostEntity();
        p.setId(1L);
        p.setAuthorId(2L);
        p.setVisibility(vis);
        p.setTargetType(tt);
        p.setTargetId(tid);
        return p;
    }

    @Test void publicVisibleToAnyMember() { assertTrue(svc.canView(1L, post("PUBLIC", null, null))); }
    @Test void anonymousSeesNothing() { assertFalse(svc.canView(null, post("PUBLIC", null, null))); }
    @Test void privateOnlyAuthor() {
        assertFalse(svc.canView(1L, post("PRIVATE", null, null)));
        assertTrue(svc.canView(2L, post("PRIVATE", null, null)));
    }
    @Test void groupPostNeedsApprovedMembership() {
        PostEntity p = post("PUBLIC", "GROUP_FEED", 9L);
        assertFalse(svc.canView(1L, p));
        MembershipEntity m = new MembershipEntity();
        m.setStatus("APPROVED");
        when(memberships.findByUserIdAndGroupId(1L, 9L)).thenReturn(Optional.of(m));
        assertTrue(svc.canView(1L, p));
        m.setStatus("PENDING");
        assertFalse(svc.canView(1L, p));
    }
    @Test void restrictedNeedsFollow() {
        PostEntity p = post("RESTRICTED", null, null);
        assertFalse(svc.canView(1L, p));
        when(follows.existsByFollowerIdAndFollowedId(1L, 2L)).thenReturn(true);
        assertTrue(svc.canView(1L, p));
    }
    @Test void teamVisibleWithoutTargetIsAuthorOnly() {
        assertFalse(svc.canView(1L, post("TEAM_VISIBLE", null, null)));
        assertTrue(svc.canView(2L, post("TEAM_VISIBLE", null, null)));
    }
}
