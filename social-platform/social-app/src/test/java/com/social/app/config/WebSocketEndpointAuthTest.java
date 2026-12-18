package com.social.app.config;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Answers;
import org.mockito.Mockito;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.StompWebSocketEndpointRegistration;
import org.springframework.web.socket.server.HandshakeInterceptor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * SOCENT-7: the /ws STOMP endpoint must refuse unauthenticated handshakes (a HandshakeInterceptor must be
 * registered) and must not allow every origin.
 */
class WebSocketEndpointAuthTest {

    @Test
    void wsEndpointRegistersHandshakeAuthAndRestrictsOrigins() {
        StompEndpointRegistry registry = mock(StompEndpointRegistry.class);
        StompWebSocketEndpointRegistration endpoint =
                mock(StompWebSocketEndpointRegistration.class, Answers.RETURNS_SELF);
        when(registry.addEndpoint("/ws")).thenReturn(endpoint);

        new WebSocketConfig(mock(WebSocketAuthInterceptor.class), mock(WebSocketSubscriptionInterceptor.class),
                new String[] {"http://localhost:*"}).registerStompEndpoints(registry);

        ArgumentCaptor<HandshakeInterceptor> interceptors = ArgumentCaptor.forClass(HandshakeInterceptor.class);
        verify(endpoint, atLeastOnce()).addInterceptors(interceptors.capture());
        assertTrue(interceptors.getAllValues().stream().anyMatch(i -> i instanceof WebSocketAuthInterceptor),
                "/ws must register WebSocketAuthInterceptor so unauthenticated handshakes are refused");

        ArgumentCaptor<String> origins = ArgumentCaptor.forClass(String.class);
        verify(endpoint, atLeastOnce()).setAllowedOriginPatterns(origins.capture());
        assertFalse(origins.getAllValues().contains("*"), "/ws must not allow all origins");
    }

    @Test
    void subscriptionInterceptorIsOnTheInboundChannel() {
        WebSocketSubscriptionInterceptor sub = mock(WebSocketSubscriptionInterceptor.class);
        var reg = new org.springframework.messaging.simp.config.ChannelRegistration() {
            java.util.List<org.springframework.messaging.support.ChannelInterceptor> registered() {
                return getInterceptors();
            }
        };
        new WebSocketConfig(mock(WebSocketAuthInterceptor.class), sub, new String[] {"http://localhost:*"})
                .configureClientInboundChannel(reg);
        assertTrue(reg.registered().contains(sub),
                "SUBSCRIBE authorization must be on the client inbound channel");
    }
}
