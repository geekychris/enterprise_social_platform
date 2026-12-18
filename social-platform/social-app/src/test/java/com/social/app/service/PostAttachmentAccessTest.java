package com.social.app.service;

import com.social.app.persistence.entity.MembershipEntity;
import com.social.app.persistence.entity.PostEntity;
import com.social.app.persistence.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * SOCENT-6 rework: attachment reads follow the post they belong to, through the real
 * PostService.canViewAttachment (only repositories and JdbcTemplate are mocked). A schema guard checks
 * the columns referenced by the raw SQL against the Flyway migrations, since no Postgres is available
 * in every environment (a dropped column such as messages.recipient_id must fail the build).
 */
class PostAttachmentAccessTest {

    private final PostRepository postRepo = mock(PostRepository.class);
    private final MembershipRepository memberships = mock(MembershipRepository.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private PostService posts;

    @BeforeEach
    void setUp() {
        posts = new PostService(postRepo, null, mock(CommentRepository.class), null, null, null, null, null, null,
                null, jdbc, null, null, null, memberships, mock(PageMembershipRepository.class), mock(FollowRepository.class));
    }

    private void post(long id, String vis, String tt, Long tid) {
        PostEntity p = new PostEntity();
        p.setId(id);
        p.setAuthorId(2L);
        p.setVisibility(vis);
        p.setTargetType(tt);
        p.setTargetId(tid);
        when(postRepo.findById(id)).thenReturn(Optional.of(p));
    }

    private void attachedTo(long attachmentId, Long... postIds) {
        when(jdbc.queryForList(startsWith("SELECT post_id FROM post_attachments"), eq(Long.class), eq(attachmentId)))
                .thenReturn(List.of(postIds));
        when(jdbc.queryForList(contains("comment_attachments"), eq(Long.class), eq(attachmentId))).thenReturn(List.of());
        when(jdbc.queryForObject(contains("message_attachments"), eq(Integer.class), any(Object[].class))).thenReturn(0);
    }

    @Test
    void nonUploaderReadsPublicPostAttachment() {
        post(101L, "PUBLIC", null, null);
        attachedTo(8L, 101L);
        assertTrue(posts.canViewAttachment(1L, 8L, 2L));
    }

    @Test
    void nonMemberCannotReadPrivatePostOrPrivateGroupAttachment() {
        post(100L, "PRIVATE", null, null);
        post(102L, "PUBLIC", "GROUP_FEED", 9L);
        attachedTo(7L, 100L);
        attachedTo(9L, 102L);
        assertFalse(posts.canViewAttachment(1L, 7L, 2L));
        assertFalse(posts.canViewAttachment(1L, 9L, 2L));
        MembershipEntity m = new MembershipEntity();
        m.setStatus("APPROVED");
        when(memberships.findByUserIdAndGroupId(1L, 9L)).thenReturn(Optional.of(m));
        assertTrue(posts.canViewAttachment(1L, 9L, 2L));
    }

    @Test
    void uploaderLosesAccessToAnAttachmentOnAPostTheyCannotSee() {
        post(100L, "PRIVATE", null, null);
        attachedTo(7L, 100L);
        assertFalse(posts.canViewAttachment(5L, 7L, 5L));
    }

    @Test
    void unattachedAttachmentIsUploaderOnly() {
        attachedTo(10L);
        assertTrue(posts.canViewAttachment(2L, 10L, 2L));
        assertFalse(posts.canViewAttachment(1L, 10L, 2L));
    }

    @Test
    void publicPostReadDoesNotTouchMessageSql() {
        post(101L, "PUBLIC", null, null);
        attachedTo(8L, 101L);
        posts.canViewAttachment(1L, 8L, 2L);
        verify(jdbc, never()).queryForObject(anyString(), eq(Integer.class), any(Object[].class));
    }

    /** Every table.column the attachment SQL references must exist in the migrations (and not be dropped). */
    @Test
    void attachmentSqlOnlyReferencesColumnsInTheMigratedSchema() throws Exception {
        attachedTo(1L);
        posts.canViewAttachment(1L, 1L, 2L);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, atLeastOnce()).queryForList(sql.capture(), eq(Long.class), any(Object[].class));
        verify(jdbc).queryForObject(sql.capture(), eq(Integer.class), any(Object[].class));

        String migrations;
        try (Stream<Path> files = Files.walk(Path.of("src/main/resources/db/migration"))) {
            migrations = files.filter(f -> f.toString().endsWith(".sql")).map(f -> {
                try { return Files.readString(f); } catch (Exception e) { throw new RuntimeException(e); }
            }).collect(Collectors.joining("\n"));
        }
        assertTrue(migrations.contains("DROP COLUMN recipient_id"), "fixture sanity: recipient_id is dropped");
        List<String> missing = new ArrayList<>();
        for (String s : sql.getAllValues()) {
            assertFalse(s.contains("recipient_id"), "messages.recipient_id was dropped in V13: " + s);
            Matcher m = Pattern.compile("\\b[a-z]{1,2}\\.([a-z_]+)\\b").matcher(s);
            while (m.find()) {
                if (!Pattern.compile("\\b" + m.group(1) + "\\b").matcher(migrations).find()) missing.add(m.group(1));
            }
        }
        assertTrue(missing.isEmpty(), "columns not in migrations: " + missing);
    }
}
