package chat.messaging;

import java.math.BigDecimal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.annotation.Argument;
import org.springframework.amqp.rabbit.annotation.Exchange;
import org.springframework.amqp.rabbit.annotation.Queue;
import org.springframework.amqp.rabbit.annotation.QueueBinding;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import chat.model.Conversation;
import chat.repository.ConversationRepository;

/** Opens the conversation of every new order. The queues match RabbitTopology in lib_rabbitmq. */
@Component
public class OrderListener {
	private static final Logger log = LoggerFactory.getLogger(OrderListener.class);

	record OrderCreated(int orderId, int sellerId, String sellerName, int buyerId, String buyerName,
			String productTitle, String productImage, BigDecimal amount) {}

	private final ConversationRepository conversations;
	private final ObjectMapper json;

	public OrderListener(ConversationRepository conversations, ObjectMapper json) {
		this.conversations = conversations;
		this.json = json.copy().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
	}

	@Configuration
	static class DeadQueue {
		/** Messages that keep failing. Anything in here needs a human. */
		@Bean
		org.springframework.amqp.core.Queue chatOrdersDead() {
			return QueueBuilder.durable("chat.orders.dead").build();
		}
	}

	@RabbitListener(bindings = @QueueBinding(
		exchange = @Exchange(name = "auction.events", type = "topic"),
		key = "order.created",
		value = @Queue(name = "chat.orders", durable = "true", arguments = {
			@Argument(name = "x-dead-letter-exchange", value = ""),
			@Argument(name = "x-dead-letter-routing-key", value = "chat.orders.dead")})))
	void onOrderCreated(Message message) throws java.io.IOException {
		OrderCreated order = json.readValue(message.getBody(), OrderCreated.class);
		String orderId = String.valueOf(order.orderId());
		// The same event can arrive twice. Two at once are stopped by the unique order id
		if (conversations.findByOrderId(orderId).isPresent()) {
			return;
		}
		Conversation conversation = new Conversation();
		conversation.setOrderId(orderId);
		conversation.setSellerId(String.valueOf(order.sellerId()));
		conversation.setSellerName(shorten(order.sellerName(), 100));
		conversation.setBidderId(String.valueOf(order.buyerId()));
		conversation.setBidderName(shorten(order.buyerName(), 100));
		conversation.setProductTitle(shorten(order.productTitle(), 500));
		conversation.setProductImage(shorten(order.productImage(), 500));
		conversation.setAmount(order.amount());
		conversations.save(conversation);
		log.info("Opened the conversation of order {}", orderId);
	}

	private static String shorten(String text, int length) {
		return text == null || text.length() <= length ? text : text.substring(0, length);
	}
}
