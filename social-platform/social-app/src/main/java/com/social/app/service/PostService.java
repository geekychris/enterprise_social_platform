package com.social.app.service;

import com.social.app.persistence.entity.PostEntity;
import com.social.app.persistence.repository.AttachmentRepository;
import com.social.app.persistence.repository.CommentRepository;
import com.social.app.persistence.repository.PollRepository;
import com.social.app.persistence.repository.FollowRepository;
import com.social.app.persistence.repository.MembershipRepository;
import com.social.app.persistence.repository.PageMembershipRepository;
import com.social.app.persistence.repository.PostRepository;
import com.social.app.persistence.repository.ReactionRepository;
import com.social.core.dto.AttachmentDto;
import com.social.core.dto.CreatePostRequest;
import com.social.core.dto.PollDto;
import com.social.core.dto.PostDto;
import com.social.core.dto.UserSummaryDto;
import com.social.core.id.GlobalIdGenerator;
import com.social.core.id.ObjectType;
import com.social.core.model.TargetType;
import com.social.core.model.Visibility;
import com.fasterxml.jackson.core.type.TypeReference;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
public class PostService {

    private final PostRepository postRepository;
    private final ReactionRepository reactionRepository;
    private final CommentRepository commentRepository;
    private final AttachmentRepository attachmentRepository;
    private final AttachmentService attachmentService;
    private final PollRepository pollRepository;
    private final PollService pollService;
    private final GlobalIdGenerator idGenerator;
    private final ApplicationEventPublisher eventPublisher;
    private final UserService userService;
    private final JdbcTemplate jdbc;
    private final CacheService cacheService;
    private final EntityEventService entityEventService;
    private final AppService appService;
    private final MembershipRepository membershipRepository;
    private final PageMembershipRepository pageMembershipRepository;
    private final FollowRepository followRepository;

    public PostService(PostRepository postRepository,
                       ReactionRepository reactionRepository,
                       CommentRepository commentRepository,
                       AttachmentRepository attachmentRepository,
                       AttachmentService attachmentService,
                       PollRepository pollRepository,
                       PollService pollService,
                       GlobalIdGenerator idGenerator,
                       ApplicationEventPublisher eventPublisher,
                       UserService userService,
                       JdbcTemplate jdbc,
                       CacheService cacheService,
                       EntityEventService entityEventService,
                       AppService appService,
                       MembershipRepository membershipRepository,
                       PageMembershipRepository pageMembershipRepository,
                       FollowRepository followRepository) {
        this.postRepository = postRepository;
        this.pollRepository = pollRepository;
        this.pollService = pollService;
        this.reactionRepository = reactionRepository;
        this.commentRepository = commentRepository;
        this.attachmentRepository = attachmentRepository;
        this.attachmentService = attachmentService;
        this.idGenerator = idGenerator;
        this.eventPublisher = eventPublisher;
        this.userService = userService;
        this.jdbc = jdbc;
        this.cacheService = cacheService;
        this.entityEventService = entityEventService;
        this.appService = appService;
        this.membershipRepository = membershipRepository;
        this.pageMembershipRepository = pageMembershipRepository;
        this.followRepository = followRepository;
    }

    @Transactional
    public PostEntity create(long authorId, CreatePostRequest request) {
        var entity = new PostEntity();
        entity.setId(idGenerator.next(ObjectType.POST).value());
        entity.setAuthorId(authorId);
        entity.setContent(request.content());
        entity.setVisibility(request.visibility() != null ? request.visibility().name() : Visibility.PUBLIC.name());
        if (request.targetType() != null) {
            entity.setTargetType(request.targetType().name());
            entity.setTargetId(request.targetId());
        }
        PostEntity saved = postRepository.save(entity);

        if (request.attachmentIds() != null && !request.attachmentIds().isEmpty()) {
            int order = 0;
            for (Long attId : request.attachmentIds()) {
                jdbc.update("INSERT INTO post_attachments (post_id, attachment_id, sort_order) VALUES (?, ?, ?)",
                        saved.getId(), attId, order++);
            }
        }

        try {
            eventPublisher.publishEvent(new PostCreatedEvent(
                    saved.getId(), authorId,
                    saved.getTargetType(), saved.getTargetId()
            ));
        } catch (Exception e) { /* graph sync may fail on duplicate edges — don't block */ }

        try {
            entityEventService.publishPostEvent("CREATE", saved.getId(), saved.getAuthorId(),
                saved.getContent(), saved.getVisibility(), saved.getTargetType(),
                saved.getTargetId(), saved.getCreatedAt());
        } catch (Exception e) { /* don't affect main flow */ }

        try {
            if (saved.getTargetType() != null && saved.getTargetId() != null) {
                appService.publishEvent("POST_CREATED", saved.getTargetType(),
                    saved.getTargetId(), Map.of(
                        "postId", saved.getId(),
                        "authorId", saved.getAuthorId(),
                        "content", saved.getContent() != null ? saved.getContent() : "",
                        "targetType", saved.getTargetType(),
                        "targetId", saved.getTargetId()
                    ));
            }
        } catch (Exception e) { /* don't block post creation */ }

        return saved;
    }

    public Optional<PostEntity> getById(long id) {
        return postRepository.findById(id);
    }

    /**
     * Single read check for a post (SOCENT-6). PRIVATE: author only. Posts targeted at a
     * group/team/project: members only. RESTRICTED: author's followers. TEAM_VISIBLE: members of the
     * target group only (no target: author only). The author always sees their own post. Admins get
     * no bypass (decision recorded in SOCENT-6). Anonymous viewers see nothing. Used by REST, GraphQL,
     * the feed, group/page lists and AI context.
     */
    public boolean canView(Long viewerId, PostEntity post) {
        if (viewerId == null || post == null) return false;
        if (viewerId.equals(post.getAuthorId())) return true;
        String vis = post.getVisibility() != null ? post.getVisibility() : Visibility.PUBLIC.name();
        if (Visibility.PRIVATE.name().equals(vis)) return false;
        if (Visibility.TEAM_VISIBLE.name().equals(vis) && (post.getTargetId() == null || post.getTargetType() == null)) return false;
        String tt = post.getTargetType();
        Long tid = post.getTargetId();
        if (tt != null && tid != null) {
            if ("GROUP_FEED".equals(tt) || "TEAM_FEED".equals(tt) || "PROJECT_FEED".equals(tt)) {
                if (!membershipRepository.findByUserIdAndGroupId(viewerId, tid)
                        .filter(m -> "APPROVED".equals(m.getStatus())).isPresent()) return false;
            } else if ("PAGE_FEED".equals(tt) && !Visibility.PUBLIC.name().equals(vis)) {
                if (!pageMembershipRepository.findByUserIdAndPageId(viewerId, tid)
                        .filter(m -> "APPROVED".equals(m.getStatus())).isPresent()) return false;
            }
        }
        if (Visibility.RESTRICTED.name().equals(vis)) {
            return followRepository.existsByFollowerIdAndFollowedId(viewerId, post.getAuthorId());
        }
        return true;
    }

    /** Visibility of a reaction/comment target: a post, or a comment (follows its post). Other targets are not gated here. */
    public boolean canViewTarget(Long viewerId, long targetId) {
        var post = postRepository.findById(targetId);
        if (post.isPresent()) return canView(viewerId, post.get());
        return commentRepository.findById(targetId)
                .map(c -> postRepository.findById(c.getPostId()).map(p -> canView(viewerId, p)).orElse(false))
                .orElse(true);
    }

    /** Ids of the posts an attachment is attached to (post_attachments). */
    public List<Long> postIdsForAttachment(long attachmentId) {
        return jdbc.queryForList("SELECT post_id FROM post_attachments WHERE attachment_id = ?", Long.class, attachmentId);
    }

    /**
     * Attachment read check: follows the post(s) it is attached to (visible if any of them is visible
     * to the viewer). An attachment not on any post is visible only to its uploader.
     */
    public boolean canViewAttachment(Long viewerId, long attachmentId, Long uploaderId) {
        if (viewerId == null) return false;
        if (viewerId.equals(uploaderId)) return true;
        List<Long> postIds = postIdsForAttachment(attachmentId);
        List<Long> commentPostIds = commentPostIdsForAttachment(attachmentId);
        boolean onPost = !postIds.isEmpty() || !commentPostIds.isEmpty();
        boolean onMessage = isMessageAttachmentReadable(viewerId, attachmentId);
        if (onPost && java.util.stream.Stream.concat(postIds.stream(), commentPostIds.stream())
                .anyMatch(pid -> postRepository.findById(pid).filter(p -> canView(viewerId, p)).isPresent())) return true;
        return onMessage;
    }

    /** Post ids of the comments an attachment is attached to (comment_attachments); the attachment follows that post. */
    public List<Long> commentPostIdsForAttachment(long attachmentId) {
        return jdbc.queryForList("SELECT c.post_id FROM comment_attachments ca JOIN comments c ON c.id = ca.comment_id "
                + "WHERE ca.attachment_id = ?", Long.class, attachmentId);
    }

    /** True when the attachment is on a message of a conversation (or direct message) the viewer takes part in. */
    public boolean isMessageAttachmentReadable(Long viewerId, long attachmentId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM message_attachments ma JOIN messages m ON m.id = ma.message_id "
                + "WHERE ma.attachment_id = ? AND (m.sender_id = ? OR m.recipient_id = ? OR EXISTS ("
                + "SELECT 1 FROM conversation_participants cp WHERE cp.conversation_id = m.conversation_id AND cp.user_id = ?))",
                Integer.class, attachmentId, viewerId, viewerId, viewerId);
        return n != null && n > 0;
    }

    /** The post if it exists and the viewer may read it. */
    public Optional<PostEntity> getVisible(long id, Long viewerId) {
        return postRepository.findById(id).filter(p -> canView(viewerId, p));
    }

    public List<PostEntity> getFeedPosts(List<Long> authorIds, List<String> targetTypes, List<Long> targetIds) {
        if (authorIds.isEmpty() && targetIds.isEmpty()) {
            return List.of();
        }
        if (targetIds.isEmpty()) {
            return postRepository.findByAuthorIdInOrderByCreatedAtDesc(authorIds);
        }
        return postRepository.findFeedPosts(authorIds, targetTypes, targetIds);
    }

    public PostDto toDto(PostEntity entity, Long currentUserId) {
        String cacheKey = "post:" + entity.getId() + ":v:" + (currentUserId != null ? currentUserId : 0);
        return cacheService.get(cacheKey, PostDto.class, Duration.ofSeconds(60), () -> {
            UserSummaryDto author = userService.getCachedSummary(entity.getAuthorId());

            Map<String, Long> reactionCounts = getReactionCounts(entity.getId());
            long commentCount = commentRepository.countByPostId(entity.getId());

            String currentUserReaction = null;
            if (currentUserId != null) {
                currentUserReaction = reactionRepository.findByTargetIdAndUserId(entity.getId(), currentUserId)
                        .map(r -> r.getReactionType())
                        .orElse(null);
            }

            List<Long> attachmentIds = jdbc.queryForList(
                    "SELECT attachment_id FROM post_attachments WHERE post_id = ? ORDER BY sort_order",
                    Long.class, entity.getId());
            List<AttachmentDto> attachments = attachmentIds.isEmpty() ? List.of() :
                    attachmentRepository.findByIdIn(attachmentIds).stream()
                            .map(attachmentService::toDto)
                            .toList();

            // Check for attached poll
            PollDto pollDto = pollRepository.findByPostId(entity.getId())
                    .map(poll -> pollService.toDto(poll.getId(), currentUserId))
                    .orElse(null);

            return new PostDto(
                    entity.getId(),
                    author,
                    entity.getContent(),
                    entity.getTargetType() != null ? TargetType.valueOf(entity.getTargetType()) : null,
                    entity.getTargetId() != null ? entity.getTargetId() : 0L,
                    Visibility.valueOf(entity.getVisibility()),
                    attachments,
                    reactionCounts,
                    currentUserReaction,
                    commentCount,
                    entity.getCreatedAt(),
                    false,
                    null,
                    pollDto
            );
        });
    }

    private Map<String, Long> getReactionCounts(long targetId) {
        String cacheKey = "reactions:" + targetId;
        return cacheService.getWithType(cacheKey, new TypeReference<Map<String, Long>>() {},
                Duration.ofSeconds(30), () -> {
            Map<String, Long> counts = new HashMap<>();
            for (Object[] row : reactionRepository.countGroupedByReactionType(targetId)) {
                counts.put((String) row[0], (Long) row[1]);
            }
            return counts;
        });
    }

    @Transactional
    public PostEntity update(PostEntity entity, String content) {
        entity.setContent(content);
        PostEntity saved = postRepository.save(entity);
        cacheService.evictPattern("post:" + entity.getId() + ":*");
        try {
            entityEventService.publishPostEvent("UPDATE", saved.getId(), saved.getAuthorId(),
                saved.getContent(), saved.getVisibility(), saved.getTargetType(),
                saved.getTargetId(), saved.getCreatedAt());
        } catch (Exception e) { /* don't affect main flow */ }
        return saved;
    }

    @Transactional
    public void delete(long postId) {
        postRepository.deleteById(postId);
        cacheService.evictPattern("post:" + postId + ":*");
        try {
            entityEventService.publishPostEvent("DELETE", postId, 0, null, null, null, null, null);
        } catch (Exception e) { /* don't affect main flow */ }
    }
}
