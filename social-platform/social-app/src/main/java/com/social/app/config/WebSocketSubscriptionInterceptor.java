package com.social.app.config;

import com.social.app.persistence.repository.ConversationParticipantRepository;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SOCENT-7: authenticates STOMP sessions from the handshake attributes and only lets a conversation's
 * participants subscribe to its topics. Any other /topic or /queue destination is refused.
 */
@Component
public class WebSocketSubscriptionInterceptor implements ChannelInterceptor {

    private static final Pattern CONVERSATION_TOPIC = Pattern.compile("^/topic/conversation\\.(\\d+)(\\..+)?$");

    private final ConversationParticipantRepository participantRepository;

    public WebSocketSubscriptionInterceptor(ConversationParticipantRepository participantRepository) {
        this.participantRepository = participantRepository;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) {
            return message;
        }
        StompCommand command = accessor.getCommand();
        Long userId = userId(accessor);

        if (StompCommand.CONNECT.equals(command)) {
            if (userId == null) {
                throw new MessagingException("Authentication required");
            }
            accessor.setUser(principal(accessor, userId));
            return message;
        }
        if (StompCommand.SUBSCRIBE.equals(command)) {
            if (userId == null) {
                throw new MessagingException("Authentication required");
            }
            String destination = accessor.getDestination();
            if (destination == null) {
                throw new MessagingException("Subscription destination required");
            }
            if (destination.startsWith("/user/")) {
                return message;
            }
            Matcher m = CONVERSATION_TOPIC.matcher(destination);
            if (!m.matches()) {
                throw new MessagingException("Subscription not permitted: " + destination);
            }
            long conversationId;
            try {
                conversationId = Long.parseLong(m.group(1));
            } catch (NumberFormatException e) {
                throw new MessagingException("Subscription not permitted: " + destination);
            }
            if (participantRepository.findByConversationIdAndUserId(conversationId, userId).isEmpty()) {
                throw new MessagingException("Not a participant of conversation " + conversationId);
            }
        }
        return message;
    }

    private static Long userId(StompHeaderAccessor accessor) {
        Map<String, Object> attrs = accessor.getSessionAttributes();
        if (attrs == null) return null;
        Object v = attrs.get("userId");
        if (v instanceof Long l) return l;
        if (v instanceof String s) {
            try { return Long.parseLong(s); } catch (NumberFormatException e) { return null; }
        }
        return null;
    }

    private static Principal principal(StompHeaderAccessor accessor, long userId) {
        Object p = accessor.getSessionAttributes().get("principal");
        return p instanceof Principal pr ? pr : new WebSocketAuthInterceptor.WebSocketPrincipal(userId);
    }
}
