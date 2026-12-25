package chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import chat.model.Conversation;
import chat.model.Message;
import chat.repository.ConversationRepository;
import chat.repository.MessageRepository;
import com.auction.utils.JwtUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Runs the real server; only the database is replaced. Order 9 is between seller 2 and bidder 3. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
	"jwt.secret=" + ChatSecurityTest.SECRET,
	"spring.rabbitmq.listener.simple.auto-startup=false",
	"management.endpoint.health.validate-group-membership=false",
	"spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,"
		+ "org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration,"
		+ "org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration"
})
class ChatSecurityTest {
	static final String SECRET = "test-secret-key-minimum-32-characters-long";
	private static final int SELLER = 2, BIDDER = 3, STRANGER = 4;

	@LocalServerPort int port;
	@Autowired TestRestTemplate rest;
	@MockitoBean ConversationRepository conversations;
	@MockitoBean MessageRepository messages;
	@MockitoBean PlatformTransactionManager transactionManager;

	private final JwtUtils jwt = new JwtUtils(SECRET, 60_000, 60_000);

	@BeforeEach
	void setUp() {
		Conversation conversation = new Conversation();
		conversation.setOrderId("9");
		conversation.setSellerId("2");
		conversation.setSellerName("Real Seller");
		conversation.setBidderId("3");
		conversation.setBidderName("Real Bidder");
		when(conversations.findByOrderId(anyString())).thenReturn(Optional.empty());
		when(conversations.findByOrderId("9")).thenReturn(Optional.of(conversation));
		when(messages.findByOrderIdOrderByCreatedAtAsc(anyString())).thenReturn(List.of());
		when(messages.save(any())).thenAnswer(i -> i.getArgument(0));
	}

	private String token(int userId) {
		return "Bearer " + jwt.generateAccessToken(userId, "u" + userId + "@example.com", "bidder");
	}

	private int call(HttpMethod method, String path, String authorization) {
		HttpHeaders headers = new HttpHeaders();
		if (authorization != null) {
			headers.set(HttpHeaders.AUTHORIZATION, authorization);
		}
		return rest.exchange(path, method, new HttpEntity<>(headers), String.class).getStatusCode().value();
	}

	@Test
	void restNeedsAnAccessToken() {
		assertEquals(401, call(HttpMethod.GET, "/api/chat/9/messages", null));
		assertEquals(401, call(HttpMethod.GET, "/api/chat/9/messages", "Bearer nonsense"));
		assertEquals(401, call(HttpMethod.GET, "/api/chat/9/messages", "Bearer " + jwt.generateRefreshToken(BIDDER, "id")));
	}

	@Test
	void onlyParticipantsReadAConversation() {
		assertEquals(200, call(HttpMethod.GET, "/api/chat/9/messages", token(BIDDER)));
		assertEquals(200, call(HttpMethod.POST, "/api/chat/9/mark-read", token(SELLER)));
		assertEquals(404, call(HttpMethod.GET, "/api/chat/9/messages", token(STRANGER)));
		assertEquals(404, call(HttpMethod.POST, "/api/chat/9/mark-read", token(STRANGER)));
	}

	@Test
	void conversationListIgnoresTheUserIdParameter() {
		assertEquals(200, call(HttpMethod.GET, "/api/chat/conversations?userRole=SELLER&userId=2", token(STRANGER)));
		verify(conversations).findBySellerIdOrderByUpdatedAtDesc("4");
		verify(conversations, never()).findBySellerIdOrderByUpdatedAtDesc("2");
	}

	/** Connects like the frontend, minus the SockJS framing. */
	private StompSession connect(String authorization) throws Exception {
		WebSocketStompClient client = new WebSocketStompClient(new StandardWebSocketClient());
		client.setMessageConverter(new MappingJackson2MessageConverter());
		WebSocketHttpHeaders handshake = new WebSocketHttpHeaders();
		handshake.setOrigin("http://localhost:5173");
		StompHeaders headers = new StompHeaders();
		if (authorization != null) {
			headers.set(HttpHeaders.AUTHORIZATION, authorization);
		}
		return client.connectAsync("ws://localhost:" + port + "/ws-chat/websocket", handshake, headers,
			new StompSessionHandlerAdapter() { }).get(5, TimeUnit.SECONDS);
	}

	private BlockingQueue<Map<String, Object>> subscribe(StompSession session, String destination) {
		BlockingQueue<Map<String, Object>> received = new LinkedBlockingQueue<>();
		session.subscribe(destination, new StompFrameHandler() {
			@Override
			public Type getPayloadType(StompHeaders headers) {
				return Map.class;
			}

			@Override
			@SuppressWarnings("unchecked")
			public void handleFrame(StompHeaders headers, Object payload) {
				received.add((Map<String, Object>) payload);
			}
		});
		return received;
	}

	@Test
	void socketNeedsAnAccessToken() {
		assertThrows(Exception.class, () -> connect(null));
		assertThrows(Exception.class, () -> connect("Bearer " + jwt.generateRefreshToken(BIDDER, "id")));
	}

	@Test
	void senderIdentityComesFromTheTokenNotTheMessage() throws Exception {
		StompSession session = connect(token(BIDDER));
		BlockingQueue<Map<String, Object>> received = subscribe(session, "/topic/chat.9");
		Thread.sleep(300);

		session.send("/app/chat.send", Map.of("orderId", "9", "content", "hello",
			"senderRole", "SELLER", "senderName", "Fake Seller"));

		Map<String, Object> message = received.poll(5, TimeUnit.SECONDS);
		assertNotNull(message);
		assertEquals("BIDDER", message.get("senderRole"));
		assertEquals("Real Bidder", message.get("senderName"));
		assertEquals("u3@example.com", message.get("senderEmail"));
	}

	@Test
	void strangersCannotListenWriteOrBypassTheServer() throws Exception {
		BlockingQueue<Map<String, Object>> legitimate = subscribe(connect(token(SELLER)), "/topic/chat.9");
		BlockingQueue<Map<String, Object>> exact = subscribe(connect(token(STRANGER)), "/topic/chat.9");
		BlockingQueue<Map<String, Object>> wildcard = subscribe(connect(token(STRANGER)), "/topic/chat.*");
		Thread.sleep(300);

		connect(token(STRANGER)).send("/app/chat.send", Map.of("orderId", "9", "content", "intruder"));
		connect(token(STRANGER)).send("/topic/chat.9", Map.of("orderId", "9", "content", "forged"));
		assertNull(legitimate.poll(1, TimeUnit.SECONDS));
		verify(messages, never()).save(any(Message.class));

		connect(token(BIDDER)).send("/app/chat.send", Map.of("orderId", "9", "content", "hello"));
		assertNotNull(legitimate.poll(5, TimeUnit.SECONDS));
		assertNull(exact.poll(500, TimeUnit.MILLISECONDS));
		assertNull(wildcard.poll(500, TimeUnit.MILLISECONDS));
	}
}
