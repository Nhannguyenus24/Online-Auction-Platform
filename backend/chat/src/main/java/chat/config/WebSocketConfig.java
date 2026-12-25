package chat.config;

import chat.security.StompAuthInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {
	private final StompAuthInterceptor stompAuthInterceptor;

	@Value("${cors.allowed-origins}")
	private String[] allowedOrigins;

	@Override
	public void configureClientInboundChannel(ChannelRegistration registration) {
		registration.interceptors(stompAuthInterceptor);
	}

	@Override
	public void configureMessageBroker(MessageBrokerRegistry config) {
		// Enable simple broker for topics
		config.enableSimpleBroker("/topic");
		// Prefix for messages from client to server
		config.setApplicationDestinationPrefixes("/app");
	}

	@Override
	public void registerStompEndpoints(StompEndpointRegistry registry) {
		// Register WebSocket endpoint
		registry.addEndpoint("/ws-chat")
			.setAllowedOrigins(allowedOrigins)
			.withSockJS();
	}
}

