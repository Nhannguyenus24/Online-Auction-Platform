package chat.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;

import com.fasterxml.jackson.databind.ObjectMapper;

import chat.model.Conversation;
import chat.repository.ConversationRepository;

class OrderListenerTest {
	private static final Message ORDER = new Message(("""
		{"orderId":9,"sellerId":2,"sellerName":"%s","buyerId":3,"buyerName":"Ann","productTitle":"Lamp",
		 "productImage":"","amount":310000,"addedLater":true}""".formatted("S".repeat(150))).getBytes());

	private final ConversationRepository conversations = mock(ConversationRepository.class);
	private final OrderListener listener = new OrderListener(conversations, new ObjectMapper());

	@Test
	void anOrderOpensAConversation() throws Exception {
		when(conversations.findByOrderId("9")).thenReturn(Optional.empty());
		listener.onOrderCreated(ORDER);

		ArgumentCaptor<Conversation> saved = ArgumentCaptor.forClass(Conversation.class);
		verify(conversations).save(saved.capture());
		assertEquals("2", saved.getValue().getSellerId());
		assertEquals("3", saved.getValue().getBidderId());
		assertEquals(100, saved.getValue().getSellerName().length());
		assertEquals(new BigDecimal("310000"), saved.getValue().getAmount());
	}

	@Test
	void theSameEventTwiceOpensOne() throws Exception {
		when(conversations.findByOrderId("9")).thenReturn(Optional.of(new Conversation()));
		listener.onOrderCreated(ORDER);
		verify(conversations, never()).save(any());
	}
}
