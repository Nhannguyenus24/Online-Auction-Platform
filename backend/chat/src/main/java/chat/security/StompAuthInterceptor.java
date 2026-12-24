package chat.security;

import chat.service.ChatService;
import com.auction.utils.JwtUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.stereotype.Component;

import java.security.Principal;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Guards what clients send over the WebSocket: a token to connect, only
 * conversations they take part in to subscribe, and only the chat endpoint to
 * send. Sending straight to a topic would skip the server's checks.
 */
@Component
@RequiredArgsConstructor
public class StompAuthInterceptor implements ChannelInterceptor {
	private static final String SEND_DESTINATION = "/app/chat.send";
	// Digits only: the broker would expand wildcards such as /topic/chat.*
	private static final Pattern TOPIC = Pattern.compile("/topic/chat\\.(\\d+)");

	private final JwtUtils jwtUtils;
	private final ChatService chatService;

	@Override
	public Message<?> preSend(Message<?> message, MessageChannel channel) {
		StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
		if (accessor == null || accessor.getCommand() == null) {
			return message; // Heartbeat
		}

		switch (accessor.getCommand()) {
			case CONNECT, STOMP -> {
				ChatUser user = ChatUser.fromHeader(jwtUtils, accessor.getFirstNativeHeader(HttpHeaders.AUTHORIZATION));
				if (user == null) {
					throw new MessageDeliveryException(message, "Missing or invalid token");
				}
				accessor.setUser(user);
			}
			case SUBSCRIBE -> {
				if (!maySubscribe(accessor.getUser(), accessor.getDestination())) {
					throw new MessageDeliveryException(message, "Not allowed to subscribe");
				}
			}
			case SEND -> {
				if (accessor.getUser() == null || !SEND_DESTINATION.equals(accessor.getDestination())) {
					throw new MessageDeliveryException(message, "Not allowed to send");
				}
			}
			default -> { }
		}
		return message;
	}

	private boolean maySubscribe(Principal user, String destination) {
		if (user == null || destination == null) {
			return false;
		}
		Matcher topic = TOPIC.matcher(destination);
		return topic.matches() && chatService.isParticipant(topic.group(1), user.getName());
	}
}
