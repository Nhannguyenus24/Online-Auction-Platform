package gateway.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.auction.entities.dto.LoginRequest;
import com.auction.proto.auth.RefreshTokenResponse;

import gateway.grpc.RatingGrpcClient;
import gateway.grpc.UserGrpcClient;
import gateway.service.CaptchaVerifier;
import gateway.service.GoogleOAuthService;
import io.grpc.Status;
import jakarta.servlet.http.Cookie;
import reactor.core.publisher.Mono;

class AuthControllerTest {
    private final UserGrpcClient users = mock(UserGrpcClient.class);
    private final CaptchaVerifier captcha = mock(CaptchaVerifier.class);
    private final AuthController controller = new AuthController(users, mock(RatingGrpcClient.class),
        mock(GoogleOAuthService.class), captcha);
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    private int refresh() {
        var request = new MockHttpServletRequest();
        request.setCookies(new Cookie("refresh_token", "old-refresh-token"));
        return controller.refreshToken(request, response).block().getStatusCode().value();
    }

    @Test
    void anOutageDoesNotLogPeopleOut() {
        when(users.refreshToken(any())).thenReturn(Mono.error(Status.UNAVAILABLE.asRuntimeException()));
        assertEquals(503, refresh());
        when(users.refreshToken(any())).thenReturn(
            Mono.error(Status.INVALID_ARGUMENT.withDescription("Invalid refresh token").asRuntimeException()));
        assertEquals(401, refresh());
    }

    @Test
    void otherSitesCannotUseTheRefreshCookie() {
        when(users.refreshToken(any())).thenReturn(Mono.just(
            RefreshTokenResponse.newBuilder().setAccessToken("a").setRefreshToken("new").build()));
        assertEquals(200, refresh());
        String cookie = response.getHeader("Set-Cookie");
        for (String part : new String[] {"refresh_token=new", "HttpOnly", "Secure", "SameSite=Strict"}) {
            assertTrue(cookie.contains(part), cookie);
        }
    }

    @Test
    void aLoginWithoutACaptchaDoesNotReachTheUserService() {
        when(captcha.passes(any(), any(), anyBoolean())).thenReturn(false);
        LoginRequest login = new LoginRequest();
        login.setEmail("ann@example.com");
        login.setPassword("Passw0rd!X");
        assertEquals(400, controller.login(login, response).block().getStatusCode().value());
        verify(users, never()).login(any());
    }
}
