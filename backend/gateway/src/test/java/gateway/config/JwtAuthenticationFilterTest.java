package gateway.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.auction.utils.JwtUtils;

class JwtAuthenticationFilterTest {
    private static final String SECRET = "test-secret-key-minimum-32-characters-long";

    /** The frontend renews its token on 401 only, and sendError() ends up as 403. */
    @Test
    void expiredOrWrongTokensGetAPlain401() throws Exception {
        String expired = new JwtUtils(SECRET, -1_000, 60_000).generateAccessToken(1, "a@b.co", "bidder");
        String refresh = new JwtUtils(SECRET, 60_000, 60_000).generateRefreshToken(1, "id");

        for (String token : new String[] {expired, refresh}) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/bidder/bids");
            request.addHeader("Authorization", "Bearer " + token);
            MockHttpServletResponse response = new MockHttpServletResponse();
            MockFilterChain chain = new MockFilterChain();

            new JwtAuthenticationFilter(new JwtUtils(SECRET, 60_000, 60_000), Set.of()).doFilter(request, response, chain);

            assertEquals(401, response.getStatus());
            assertNull(response.getErrorMessage(), "sendError() was used");
            assertNull(chain.getRequest(), "the request went through");
        }
    }
}
