package chat.security;

import com.auction.utils.JwtUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

/** Requires an access token on the REST endpoints and hands the user to the controller. */
@Component
@RequiredArgsConstructor
public class RestAuthInterceptor implements HandlerInterceptor {
	public static final String USER_ATTRIBUTE = "chatUser";

	private final JwtUtils jwtUtils;

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
		ChatUser user = ChatUser.fromHeader(jwtUtils, request.getHeader(HttpHeaders.AUTHORIZATION));
		if (user == null) {
			response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Missing or invalid token");
			return false;
		}
		request.setAttribute(USER_ATTRIBUTE, user);
		return true;
	}
}
