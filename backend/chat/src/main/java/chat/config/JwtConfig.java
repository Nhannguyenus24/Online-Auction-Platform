package chat.config;

import com.auction.config.ConfigConstants;
import com.auction.utils.JwtUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class JwtConfig {

	/** Only verifies tokens issued by the user service, so JWT_SECRET must be the same there. */
	@Bean
	public JwtUtils jwtUtils(@Value("${jwt.secret}") String secret) {
		return new JwtUtils(secret,
			ConfigConstants.Jwt.DEFAULT_ACCESS_TOKEN_EXPIRATION_MS,
			ConfigConstants.Jwt.DEFAULT_REFRESH_TOKEN_EXPIRATION_MS);
	}
}
