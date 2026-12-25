package chat.controller;

import chat.dto.ConversationDto;
import chat.dto.MessageDto;
import chat.dto.SendMessageRequest;
import chat.security.ChatUser;
import chat.security.RestAuthInterceptor;
import chat.service.ChatService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

@RestController
@RequestMapping("/api/chat")
@CrossOrigin(origins = "http://localhost:5173")
@RequiredArgsConstructor
@Tag(name = "Chat", description = "Chat service endpoints for conversations and messages")
public class ChatController {
	private static final Logger log = LoggerFactory.getLogger(ChatController.class);

	private final ChatService chatService;
	private final SimpMessagingTemplate messagingTemplate;

	@GetMapping("/conversations")
	@Operation(summary = "Get conversations", description = "Get the caller's conversations by role (SELLER or BIDDER)")
	@ApiResponses(value = {
		@ApiResponse(responseCode = "200", description = "Successfully retrieved conversations"),
		@ApiResponse(responseCode = "400", description = "Invalid userRole parameter")
	})
	public ResponseEntity<List<ConversationDto>> getConversations(
		@Parameter(description = "User role (SELLER or BIDDER)", required = true, example = "SELLER")
		@RequestParam String userRole,
		@Parameter(hidden = true) @RequestAttribute(RestAuthInterceptor.USER_ATTRIBUTE) ChatUser user
	) {
		try {
			List<ConversationDto> conversations = chatService.getConversations(userRole, user.id());
			return ResponseEntity.ok(conversations);
		} catch (IllegalArgumentException e) {
			return ResponseEntity.badRequest().build();
		} catch (Exception e) {
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
		}
	}

	@GetMapping("/{orderId}/messages")
	@Operation(summary = "Get messages", description = "Get all messages for a specific order/conversation")
	@ApiResponses(value = {
		@ApiResponse(responseCode = "200", description = "Successfully retrieved messages"),
		@ApiResponse(responseCode = "500", description = "Internal server error")
	})
	public ResponseEntity<List<MessageDto>> getMessages(
		@Parameter(description = "Order ID", required = true, example = "ORDER123")
		@PathVariable String orderId,
		@Parameter(hidden = true) @RequestAttribute(RestAuthInterceptor.USER_ATTRIBUTE) ChatUser user) {
		try {
			List<MessageDto> messages = chatService.getMessagesByOrderId(orderId, user.id());
			return ResponseEntity.ok(messages);
		} catch (IllegalArgumentException e) {
			return ResponseEntity.notFound().build();
		} catch (Exception e) {
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
		}
	}

	@PostMapping("/{orderId}/mark-read")
	@Operation(summary = "Mark messages as read", description = "Mark the conversation as read for the caller")
	@ApiResponses(value = {
		@ApiResponse(responseCode = "200", description = "Successfully marked as read"),
		@ApiResponse(responseCode = "404", description = "No such conversation for this user"),
		@ApiResponse(responseCode = "500", description = "Internal server error")
	})
	public ResponseEntity<Void> markAsRead(
		@Parameter(description = "Order ID", required = true, example = "ORDER123")
		@PathVariable String orderId,
		@Parameter(hidden = true) @RequestAttribute(RestAuthInterceptor.USER_ATTRIBUTE) ChatUser user
	) {
		try {
			chatService.markAsRead(orderId, user.id());
			return ResponseEntity.ok().build();
		} catch (IllegalArgumentException e) {
			return ResponseEntity.notFound().build();
		} catch (Exception e) {
			return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
		}
	}

	@MessageMapping("/chat.send")
	public void sendMessage(@Payload SendMessageRequest request, Principal principal) {
		try {
			MessageDto savedMessage = chatService.saveMessage(request, (ChatUser) principal);
			// Broadcast to all subscribers of this order's topic
			messagingTemplate.convertAndSend("/topic/chat." + savedMessage.getOrderId(), savedMessage);
		} catch (IllegalArgumentException e) {
			// Do not broadcast invalid messages
			log.warn("Message rejected: {}", e.getMessage());
		} catch (Exception e) {
			log.error("Unexpected error sending message: {}", e.getMessage(), e);
		}
	}
}
