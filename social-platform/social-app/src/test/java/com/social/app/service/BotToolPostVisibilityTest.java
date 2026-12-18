package com.social.app.service;

import com.social.app.persistence.entity.MembershipEntity;
import com.social.app.persistence.entity.PostEntity;
import com.social.app.persistence.repository.*;
import com.social.core.dto.PostDto;
import com.social.core.dto.UserSummaryDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * SOCENT-6 rework: bot tool post reads must apply the same PostService.canView as REST/GraphQL.
 * Member 1 asks the bot for posts of a group/page; member 2's PRIVATE post there must not appear.
 */
class BotToolPostVisibilityTest {

    private final PostRepository postRepo = mock(PostRepository.class);
    private final MembershipRepository memberships = mock(MembershipRepository.class);
    private final PageMembershipRepository pageMemberships = mock(PageMembershipRepository.class);
    private final FollowRepository follows = mock(FollowRepository.class);
    private PostService posts;
    private BotToolService bot;

    @BeforeEach
    void setUp() {
        posts = Mockito.spy(new PostService(postRepo, null, mock(CommentRepository.class), null, null, null, null,
                null, null, null, null, null, null, null, memberships, pageMemberships, follows));
        doAnswer(inv -> {
            PostEntity p = inv.getArgument(0);
            PostDto dto = mock(PostDto.class);
            when(dto.author()).thenReturn(mock(UserSummaryDto.class));
            when(dto.content()).thenReturn(p.getContent());
            return dto;
        }).when(posts).toDto(any(), any());
        bot = new BotToolService(postRepo, posts, null, null, memberships, mock(GroupRepository.class),
                mock(PageRepository.class), null, null, null, null);
    }

    private PostEntity post(long id, String content, String vis, String targetType, long targetId) {
        PostEntity p = new PostEntity();
        p.setId(id);
        p.setAuthorId(2L);
        p.setContent(content);
        p.setVisibility(vis);
        p.setTargetType(targetType);
        p.setTargetId(targetId);
        return p;
    }

    @Test
    void groupPostsOmitOtherMembersPrivatePost() {
        MembershipEntity m = new MembershipEntity();
        m.setStatus("APPROVED");
        when(memberships.findByUserIdAndGroupId(1L, 9L)).thenReturn(Optional.of(m));
        when(postRepo.findByTargetIdOrderByCreatedAtDesc(9L)).thenReturn(List.of(
                post(1L, "SECRET-PRIVATE", "PRIVATE", "GROUP_FEED", 9L),
                post(2L, "visible-group-post", "PUBLIC", "GROUP_FEED", 9L)));
        String out = bot.getGroupPosts(9L, 1L);
        assertFalse(out.contains("SECRET-PRIVATE"), out);
        assertTrue(out.contains("visible-group-post"), out);
    }

    @Test
    void pagePostsOmitOtherMembersPrivatePost() {
        when(postRepo.findByTargetIdOrderByCreatedAtDesc(7L)).thenReturn(List.of(
                post(3L, "SECRET-PRIVATE", "PRIVATE", "PAGE_FEED", 7L),
                post(4L, "visible-page-post", "PUBLIC", "PAGE_FEED", 7L)));
        String out = bot.getPagePosts(7L, 1L);
        assertFalse(out.contains("SECRET-PRIVATE"), out);
        assertTrue(out.contains("visible-page-post"), out);
    }
}
