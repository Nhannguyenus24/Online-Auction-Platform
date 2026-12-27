package chat.security;

import com.auction.utils.JwtUtils;
import com.nimbusds.jwt.JWTClaimsSet;

import java.security.Principal;

/** The user an access token was issued to. */
public record ChatUser(String id, String email) implements Principal {

	private static final String BEARER = "Bearer ";

	/** @return the user, or null if the header does not hold a valid access token */
	public static ChatUser fromHeader(JwtUtils jwtUtils, String authorization) {
		if (authorization == null || !authorization.startsWith(BEARER)) {
			return null;
		}
		try {
			JWTClaimsSet claims = jwtUtils.validateAccessToken(authorization.substring(BEARER.length()));
			return new ChatUser(claims.getSubject(), (String) claims.getClaim("email"));
		} catch (RuntimeException e) {
			return null;
		}
	}

	@Override
	public String getName() {
		return id;
	}
}
