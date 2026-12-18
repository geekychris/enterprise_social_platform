package com.social.app.controller.rest;

import com.social.app.persistence.entity.CommentEntity;
import com.social.app.persistence.entity.MembershipEntity;
import com.social.app.persistence.entity.PostEntity;
import com.social.app.persistence.repository.*;
import com.social.app.service.AttachmentService;
import com.social.app.service.CommentService;
import com.social.app.service.PostService;
import com.social.core.dto.PostDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SOCENT-6: member 1 reading member 2's posts over REST, with the real PostService.canView
 * (only repositories are mocked) so a denial and an allowance are both exercised.
 */
class PostVisibilityReadTest {

    private final PostRepository postRepo = mock(PostRepository.class);
    private final CommentRepository commentRepo = mock(CommentRepository.class);
    private final MembershipRepository memberships = mock(MembershipRepository.class);
    private final PageMembershipRepository pages = mock(PageMembershipRepository.class);
    private final FollowRepository follows = mock(FollowRepository.class);
    private final CommentService comments = mock(CommentService.class);
    private final AttachmentService attachments = mock(AttachmentService.class);
    private PostService posts;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        posts = Mockito.spy(new PostService(postRepo, null, commentRepo, null, null, null, null, null, null, null,
                null, null, null, null, memberships, pages, follows));
        doReturn(mock(PostDto.class)).when(posts).toDto(any(), any());
        when(comments.getForPost(anyLong())).thenReturn(List.of());
        mvc = MockMvcBuilders.standaloneSetup(new PostController(posts, comments),
                new AttachmentController(attachments, posts),
                new GroupController(null, posts, postRepo),
                new PageController(null, posts, postRepo, null, null)).build();
    }

    private UsernamePasswordAuthenticationToken member(long id) {
        return new UsernamePasswordAuthenticationToken(id, null, List.of());
    }

    private PostEntity post(long id, String vis, String targetType, Long targetId) {
        PostEntity p = new PostEntity();
        p.setId(id);
        p.setAuthorId(2L);
        p.setVisibility(vis);
        p.setTargetType(targetType);
        p.setTargetId(targetId);
        when(postRepo.findById(id)).thenReturn(Optional.of(p));
        return p;
    }

    @Test
    void otherMembersPrivatePostIs404() throws Exception {
        post(100L, "PRIVATE", null, null);
        mvc.perform(get("/api/posts/100").principal(member(1L))).andExpect(status().isNotFound());
        mvc.perform(get("/api/posts/100/comments").principal(member(1L))).andExpect(status().isNotFound());
    }

    @Test
    void authorReadsOwnPrivatePost() throws Exception {
        post(100L, "PRIVATE", null, null);
        mvc.perform(get("/api/posts/100").principal(member(2L))).andExpect(status().isOk());
    }

    @Test
    void otherMembersPublicPostAndCommentsAre200() throws Exception {
        post(101L, "PUBLIC", null, null);
        mvc.perform(get("/api/posts/101").principal(member(1L))).andExpect(status().isOk());
        mvc.perform(get("/api/posts/101/comments").principal(member(1L))).andExpect(status().isOk());
    }

    @Test
    void groupPostIs404ForNonMemberAnd200ForMember() throws Exception {
        post(102L, "PUBLIC", "GROUP_FEED", 9L);
        mvc.perform(get("/api/posts/102").principal(member(1L))).andExpect(status().isNotFound());
        mvc.perform(get("/api/posts/102/comments").principal(member(1L))).andExpect(status().isNotFound());
        MembershipEntity m = new MembershipEntity();
        m.setStatus("APPROVED");
        when(memberships.findByUserIdAndGroupId(1L, 9L)).thenReturn(Optional.of(m));
        mvc.perform(get("/api/posts/102").principal(member(1L))).andExpect(status().isOk());
        mvc.perform(get("/api/posts/102/comments").principal(member(1L))).andExpect(status().isOk());
    }

    @Test
    void teamPostIs404ForNonMember() throws Exception {
        post(103L, "PUBLIC", "TEAM_FEED", 8L);
        mvc.perform(get("/api/posts/103").principal(member(1L))).andExpect(status().isNotFound());
    }

    private com.social.app.persistence.entity.AttachmentEntity attachment(long id, long uploader, Long... postIds) {
        var a = new com.social.app.persistence.entity.AttachmentEntity();
        a.setId(id);
        a.setOwnerId(uploader);
        when(attachments.getById(id)).thenReturn(Optional.of(a));
        doReturn(List.of(postIds)).when(posts).postIdsForAttachment(id);
        doReturn(List.of()).when(posts).commentPostIdsForAttachment(id);
        doReturn(false).when(posts).isMessageAttachmentReadable(any(), org.mockito.ArgumentMatchers.eq(id));
        return a;
    }

    @Test
    void messageAndCommentAttachmentsFollowTheirContainer() throws Exception {
        post(100L, "PRIVATE", null, null);
        attachment(20L, 2L);                       // on a message viewer 1 takes part in
        doReturn(true).when(posts).isMessageAttachmentReadable(1L, 20L);
        attachment(21L, 2L);                       // on a message viewer 1 is not part of
        attachment(22L, 2L);                       // on a comment of a private post
        doReturn(List.of(100L)).when(posts).commentPostIdsForAttachment(22L);
        when(attachments.toDto(any())).thenReturn(mock(com.social.core.dto.AttachmentDto.class));
        mvc.perform(get("/api/attachments/20").principal(member(1L))).andExpect(status().isOk());
        mvc.perform(get("/api/attachments/21").principal(member(1L))).andExpect(status().isNotFound());
        mvc.perform(get("/api/attachments/22").principal(member(1L))).andExpect(status().isNotFound());
    }

    @Test
    void attachmentFollowsItsPostNotItsUploader() throws Exception {
        post(100L, "PRIVATE", null, null);
        post(101L, "PUBLIC", null, null);
        post(102L, "PUBLIC", "GROUP_FEED", 9L);
        // uploader is member 2; viewer is member 1
        attachment(7L, 2L, 100L);   // private post
        attachment(8L, 2L, 101L);   // public post: non-uploader can read
        attachment(9L, 2L, 102L);   // private group's post: non-member cannot read
        attachment(10L, 2L);        // unattached: uploader only
        when(attachments.toDto(any())).thenReturn(mock(com.social.core.dto.AttachmentDto.class));
        mvc.perform(get("/api/attachments/7").principal(member(1L))).andExpect(status().isNotFound());
        mvc.perform(get("/api/attachments/8").principal(member(1L))).andExpect(status().isOk());
        mvc.perform(get("/api/attachments/9").principal(member(1L))).andExpect(status().isNotFound());
        mvc.perform(get("/api/attachments/10").principal(member(1L))).andExpect(status().isNotFound());
        mvc.perform(get("/api/attachments/10").principal(member(2L))).andExpect(status().isOk());
        mvc.perform(get("/api/attachments/7").principal(member(2L))).andExpect(status().isOk());
    }

    @Test
    void canViewTargetFollowsPostAndComment() {
        post(100L, "PRIVATE", null, null);
        CommentEntity c = new CommentEntity();
        c.setPostId(100L);
        when(commentRepo.findById(500L)).thenReturn(Optional.of(c));
        org.junit.jupiter.api.Assertions.assertFalse(posts.canViewTarget(1L, 100L));
        org.junit.jupiter.api.Assertions.assertFalse(posts.canViewTarget(1L, 500L));
        org.junit.jupiter.api.Assertions.assertTrue(posts.canViewTarget(2L, 500L));
        // neither a post nor a comment (e.g. a user id): not gated here
        org.junit.jupiter.api.Assertions.assertTrue(posts.canViewTarget(1L, 999L));
    }

    private PostEntity listed(long id, String vis, String tt, Long tid) {
        PostEntity p = new PostEntity();
        p.setId(id);
        p.setAuthorId(2L);
        p.setVisibility(vis);
        p.setTargetType(tt);
        p.setTargetId(tid);
        return p;
    }

    @Test
    void groupPostListHidesPostsFromNonMembers() throws Exception {
        when(postRepo.findByTargetIdOrderByCreatedAtDesc(9L)).thenReturn(List.of(
                listed(1L, "PUBLIC", "GROUP_FEED", 9L), listed(2L, "PRIVATE", "GROUP_FEED", 9L)));
        mvc.perform(get("/api/groups/9/posts").principal(member(1L)))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.length()").value(0));
        MembershipEntity m = new MembershipEntity();
        m.setStatus("APPROVED");
        when(memberships.findByUserIdAndGroupId(1L, 9L)).thenReturn(Optional.of(m));
        // member sees the PUBLIC group post but not the author's PRIVATE one
        mvc.perform(get("/api/groups/9/posts").principal(member(1L)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.length()").value(1));
    }

    @Test
    void pagePostListHidesPrivatePosts() throws Exception {
        when(postRepo.findByTargetIdOrderByCreatedAtDesc(5L)).thenReturn(List.of(
                listed(1L, "PUBLIC", "PAGE_FEED", 5L), listed(2L, "PRIVATE", "PAGE_FEED", 5L)));
        mvc.perform(get("/api/pages/5/posts").principal(member(1L)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.length()").value(1));
    }
}
