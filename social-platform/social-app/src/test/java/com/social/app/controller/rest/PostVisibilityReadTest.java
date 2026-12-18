package com.social.app.controller.rest;

import com.social.app.persistence.entity.PostEntity;
import com.social.app.service.CommentService;
import com.social.app.service.PostService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SOCENT-6: member 1 must not read member 2's PRIVATE post, or its comments, over REST.
 * Today GET /api/posts/{id} and /{id}/comments answer 200 to any signed-in member.
 */
class PostVisibilityReadTest {

    private final PostService posts = Mockito.mock(PostService.class);
    private final CommentService comments = Mockito.mock(CommentService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new PostController(posts, comments)).build();

    private UsernamePasswordAuthenticationToken member(long id) {
        return new UsernamePasswordAuthenticationToken(id, null, List.of());
    }

    private void privatePostByMember2() {
        PostEntity p = new PostEntity();
        p.setId(100L);
        p.setAuthorId(2L);
        p.setVisibility("PRIVATE");
        when(posts.getById(100L)).thenReturn(Optional.of(p));
        when(posts.toDto(any(), any())).thenReturn(Mockito.mock(com.social.core.dto.PostDto.class));
        when(comments.getForPost(anyLong())).thenReturn(List.of());
    }

    @Test
    void otherMembersPrivatePostIs404() throws Exception {
        privatePostByMember2();
        mvc.perform(get("/api/posts/100").principal(member(1L))).andExpect(status().isNotFound());
    }

    @Test
    void otherMembersPrivatePostCommentsAre404() throws Exception {
        privatePostByMember2();
        mvc.perform(get("/api/posts/100/comments").principal(member(1L))).andExpect(status().isNotFound());
    }
}
