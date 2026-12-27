package chat.service;

import chat.dto.ConversationDto;
import chat.dto.MessageDto;
import chat.dto.SendMessageRequest;
import chat.model.Conversation;
import chat.model.Message;
import chat.repository.ConversationRepository;
import chat.repository.MessageRepository;
import chat.security.ChatUser;
import com.auction.constants.ServiceConstants;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ChatService {
	private final MessageRepository messageRepository;
	private final ConversationRepository conversationRepository;
	private static final Logger log = LoggerFactory.getLogger(ChatService.class);
	public List<MessageDto> getMessagesByOrderId(String orderId, String userId) {
		requireConversation(orderId, userId);
		log.info("Fetching messages for orderId: {}", orderId);
		List<MessageDto> messages = messageRepository.findByOrderIdOrderByCreatedAtAsc(orderId)
			.stream()
			.map(MessageDto::fromEntity)
			.collect(Collectors.toList());
		log.debug("Retrieved {} messages for orderId: {}", messages.size(), orderId);
		return messages;
	}

	public List<ConversationDto> getConversations(String userRole, String userId) {
		log.info("Fetching conversations for userId: {}, userRole: {}", userId, userRole);

		List<Conversation> conversations;
		if (ServiceConstants.ROLE_SELLER_UPPER.equalsIgnoreCase(userRole)) {
			conversations = conversationRepository.findBySellerIdOrderByUpdatedAtDesc(userId);
		} else if (ServiceConstants.ROLE_BIDDER_UPPER.equalsIgnoreCase(userRole)) {
			conversations = conversationRepository.findByBidderIdOrderByUpdatedAtDesc(userId);
		} else {
			log.warn("Invalid user role for fetching conversations: {}", userRole);
			return List.of();
		}

		log.debug("Retrieved {} conversations for userId: {}", conversations.size(), userId);
		return conversations.stream()
			.map(ConversationDto::fromEntity)
			.collect(Collectors.toList());
	}

	@Transactional
	public MessageDto saveMessage(SendMessageRequest request, ChatUser sender) {
		log.info("Saving message for orderId: {}, senderId: {}", request.getOrderId(), sender.id());

		// Validate content
		if (request.getContent() == null || request.getContent().trim().isEmpty()) {
			log.warn("Message save failed - content is empty for orderId: {}", request.getOrderId());
			throw new IllegalArgumentException(ServiceConstants.ERROR_MESSAGE_CONTENT_EMPTY);
		}

		String content = request.getContent().trim();
		if (content.length() > ServiceConstants.MAX_MESSAGE_LENGTH) {
			log.warn("Message save failed - content exceeds max length for orderId: {}", request.getOrderId());
			throw new IllegalArgumentException(
				String.format("Message content exceeds maximum length of %d characters", ServiceConstants.MAX_MESSAGE_LENGTH)
			);
		}

		// Who is speaking comes from the token and the conversation, never from the request
		Conversation conversation = requireConversation(request.getOrderId(), sender.id());
		Message.SenderRole senderRole = roleOf(conversation, sender.id());
		boolean fromSeller = senderRole == Message.SenderRole.SELLER;

		Message message = new Message();
		message.setOrderId(request.getOrderId());
		message.setSenderRole(senderRole);
		message.setSenderName(fromSeller ? conversation.getSellerName() : conversation.getBidderName());
		message.setSenderEmail(sender.email());
		message.setContent(content);
		message.setCreatedAt(null);

		log.debug("Persisting message for orderId: {}", request.getOrderId());
		Message saved = messageRepository.save(message);

		conversation.setLastMessageContent(content);
		conversation.setLastMessageSenderRole(senderRole.name());
		conversation.setLastMessageTime(LocalDateTime.now());
		conversation.setUpdatedAt(LocalDateTime.now());

		// Update unread counts (only for receiver, not sender)
		if (fromSeller) {
			conversation.setUnreadCountBidder((conversation.getUnreadCountBidder() != null ? conversation.getUnreadCountBidder() : 0) + 1);
			log.debug("Incremented bidder unread count for orderId: {}", request.getOrderId());
		} else {
			conversation.setUnreadCountSeller((conversation.getUnreadCountSeller() != null ? conversation.getUnreadCountSeller() : 0) + 1);
			log.debug("Incremented seller unread count for orderId: {}", request.getOrderId());
		}

		conversationRepository.save(conversation);
		log.info("Message saved successfully for orderId: {}", request.getOrderId());

		return MessageDto.fromEntity(saved);
	}

	@Transactional
	public void markAsRead(String orderId, String userId) {
		Conversation conversation = requireConversation(orderId, userId);

		if (roleOf(conversation, userId) == Message.SenderRole.SELLER) {
			conversation.setUnreadCountSeller(0);
		} else {
			conversation.setUnreadCountBidder(0);
		}

		conversationRepository.save(conversation);
		log.info("Conversation marked as read successfully - orderId: {}", orderId);
	}

	public boolean isParticipant(String orderId, String userId) {
		return conversationRepository.findByOrderId(orderId)
			.map(conversation -> roleOf(conversation, userId) != null)
			.orElse(false);
	}

	/** Load a conversation the user takes part in. Reads the same for a missing one, so IDs cannot be probed. */
	private Conversation requireConversation(String orderId, String userId) {
		return conversationRepository.findByOrderId(orderId)
			.filter(conversation -> roleOf(conversation, userId) != null)
			.orElseThrow(() -> {
				log.warn("User {} has no access to a conversation for orderId: {}", userId, orderId);
				return new IllegalArgumentException(
					String.format(ServiceConstants.ERROR_CONVERSATION_NOT_FOUND, orderId));
			});
	}

	private static Message.SenderRole roleOf(Conversation conversation, String userId) {
		if (userId.equals(conversation.getSellerId())) {
			return Message.SenderRole.SELLER;
		}
		return userId.equals(conversation.getBidderId()) ? Message.SenderRole.BIDDER : null;
	}
}
