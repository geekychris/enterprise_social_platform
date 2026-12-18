package com.social.app.config;

import com.social.app.persistence.entity.ConversationParticipantEntity;
import com.social.app.persistence.repository.ConversationParticipantRepository;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WebSocketSubscriptionInterceptorTest {

    private final ConversationParticipantRepository repo = mock(ConversationParticipantRepository.class);
    private final WebSocketSubscriptionInterceptor interceptor = new WebSocketSubscriptionInterceptor(repo);

    private Message<byte[]> msg(StompCommand cmd, String dest, Long userId) {
        StompHeaderAccessor a = StompHeaderAccessor.create(cmd);
        if (dest != null) a.setDestination(dest);
        Map<String, Object> attrs = new HashMap<>();
        if (userId != null) attrs.put("userId", userId);
        a.setSessionAttributes(attrs);
        a.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], a.getMessageHeaders());
    }

    @Test
    void participantMaySubscribeToConversationTopics() {
        when(repo.findByConversationIdAndUserId(5L, 7L))
                .thenReturn(Optional.of(mock(ConversationParticipantEntity.class)));
        assertNotNull(interceptor.preSend(msg(StompCommand.SUBSCRIBE, "/topic/conversation.5.typing", 7L), null));
    }

    @Test
    void nonParticipantCannotSubscribe() {
        when(repo.findByConversationIdAndUserId(5L, 8L)).thenReturn(Optional.empty());
        assertThrows(MessagingException.class,
                () -> interceptor.preSend(msg(StompCommand.SUBSCRIBE, "/topic/conversation.5.typing", 8L), null));
    }

    @Test
    void anonymousSessionCannotConnectOrSubscribe() {
        assertThrows(MessagingException.class, () -> interceptor.preSend(msg(StompCommand.CONNECT, null, null), null));
        assertThrows(MessagingException.class,
                () -> interceptor.preSend(msg(StompCommand.SUBSCRIBE, "/topic/conversation.5.typing", null), null));
    }

    @Test
    void otherTopicsAreRefused() {
        assertThrows(MessagingException.class,
                () -> interceptor.preSend(msg(StompCommand.SUBSCRIBE, "/topic/anything", 7L), null));
    }

    @Test
    void handshakeWithoutValidTokenIsRefused() {
        JwtUtil jwt = mock(JwtUtil.class);
        WebSocketAuthInterceptor auth = new WebSocketAuthInterceptor(jwt, false, new MockEnvironment());
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/ws/123/abc/websocket");
        assertFalse(auth.beforeHandshake(new ServletServerHttpRequest(req),
                new ServletServerHttpResponse(new MockHttpServletResponse()), null, new HashMap<>()));

        req.setQueryString("token=bogus");
        when(jwt.getUserIdFromToken("bogus")).thenReturn(null);
        assertFalse(auth.beforeHandshake(new ServletServerHttpRequest(req),
                new ServletServerHttpResponse(new MockHttpServletResponse()), null, new HashMap<>()));
    }
}
