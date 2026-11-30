package com.source.open.config;

import java.util.Map;

import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

/**
 * Captures the client's remote address at handshake time and stores it in
 * the WebSocket session attributes, which Spring copies into the STOMP
 * session's attributes - the only place a @MessageMapping handler can read
 * the IP from, since the original HTTP request is gone by then.
 */
public class SenderIpHandshakeInterceptor implements HandshakeInterceptor {

    public static final String SENDER_IP_ATTRIBUTE = "senderIp";

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
            WebSocketHandler wsHandler, Map<String, Object> attributes) {
        if (request instanceof ServletServerHttpRequest servletRequest) {
            attributes.put(SENDER_IP_ATTRIBUTE, servletRequest.getServletRequest().getRemoteAddr());
        }
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler wsHandler,
            Exception exception) {
    }
}
