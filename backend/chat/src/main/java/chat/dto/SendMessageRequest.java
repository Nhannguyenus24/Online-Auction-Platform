package chat.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** The sender is not part of the request: it comes from the token. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SendMessageRequest {
	private String orderId;
	private String content;
}
