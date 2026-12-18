package com.social.app.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.social.app.persistence.entity.OrgAssignmentEntity;
import com.social.app.persistence.entity.PostEntity;
import com.social.app.persistence.entity.UserEntity;
import com.social.app.persistence.repository.*;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class FeedReadPathsVisibilityTest {

    @Test
    void teamActivityOmitsPostsTheViewerCannotSee() {
        var assignments = mock(OrgAssignmentRepository.class);
        var users = mock(UserRepository.class);
        var postRepo = mock(PostRepository.class);
        var postService = mock(PostService.class);
        var a = mock(OrgAssignmentEntity.class);
        when(a.getUserId()).thenReturn(2L);
        when(assignments.findByOrgUnitId(5L)).thenReturn(List.of(a));
        PostEntity secret = post(1L, "SECRETCONTENT");
        PostEntity open = post(2L, "OPENCONTENT");
        when(postRepo.findByAuthorIdInOrderByCreatedAtDesc(any())).thenReturn(List.of(secret, open));
        when(postService.canView(7L, secret)).thenReturn(false);
        when(postService.canView(7L, open)).thenReturn(true);
        UserEntity u = new UserEntity();
        u.setUsername("bob");
        when(users.findById(2L)).thenReturn(Optional.of(u));
        var svc = new OrgService(mock(OrgUnitRepository.class), assignments, users, postRepo, null, postService);
        String out = svc.getTeamActivity(5L, 7L);
        assertTrue(out.contains("OPENCONTENT"));
        assertFalse(out.contains("SECRETCONTENT"));
    }

    private static PostEntity post(long id, String content) {
        PostEntity p = new PostEntity();
        p.setId(id);
        p.setAuthorId(2L);
        p.setContent(content);
        p.setCreatedAt(Instant.now());
        return p;
    }
}
