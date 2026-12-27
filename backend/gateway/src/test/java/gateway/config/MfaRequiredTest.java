package gateway.config;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.auction.proto.admin.product.SuspiciousBiddersResponse;
import com.auction.proto.auth.MfaStatusResponse;
import com.auction.utils.JwtUtils;

import gateway.grpc.AdminProductGrpcClient;
import gateway.grpc.UserGrpcClient;
import reactor.core.publisher.Mono;

@SpringBootTest(properties = {
    "jwt.secret=test-secret-key-minimum-32-characters-long",
    "grpc.internal-token=test-token-with-at-least-32-characters",
    "mfa.required-roles=admin",
    "management.server.port=0",
    "spring.rabbitmq.listener.simple.auto-startup=false"
})
@AutoConfigureMockMvc
class MfaRequiredTest {
    private static final String REPORT = "/api/admin/suspicious-bidders";

    @Autowired MockMvc web;
    @Autowired JwtUtils jwt;
    @MockitoBean RateLimiter limiter;
    @MockitoBean AdminProductGrpcClient products;
    @MockitoBean UserGrpcClient users;

    @BeforeEach
    void setUp() {
        when(limiter.count(anyString(), anyInt())).thenReturn(new RateLimiter.Result(10, 0));
        when(products.getSuspiciousBidders(any())).thenReturn(Mono.just(SuspiciousBiddersResponse.getDefaultInstance()));
        when(users.getMfaStatus(any())).thenReturn(Mono.just(MfaStatusResponse.getDefaultInstance()));
    }

    private MockHttpServletRequestBuilder as(String role, boolean mfa, String path) {
        return get(path).header("Authorization", "Bearer " + jwt.generateAccessToken(1, "a@b.co", role, mfa));
    }

    @Test
    void anAdminNeedsATwoStepLogin() throws Exception {
        web.perform(as("admin", false, REPORT)).andExpect(status().isForbidden())
            .andExpect(jsonPath("$.data.mfaMissing").value(true));
        web.perform(as("ADMIN", false, REPORT)).andExpect(status().isForbidden());
        web.perform(as("admin", true, REPORT)).andExpect(status().isOk());
        web.perform(as("bidder", true, REPORT)).andExpect(status().isForbidden())
            .andExpect(content().string(containsString("Access denied")));
    }

    @Test
    void anAdminWithoutItCanStillTurnItOn() throws Exception {
        var pending = web.perform(as("admin", false, "/api/auth/mfa")).andReturn();
        web.perform(asyncDispatch(pending)).andExpect(status().isOk()).andExpect(jsonPath("$.data.enabled").value(false));
        web.perform(get("/api/auth/mfa")).andExpect(status().isForbidden());
    }

    @Test
    void valuesOutsideTheLimitsAreABadRequest() throws Exception {
        web.perform(as("admin", true, REPORT + "?days=0")).andExpect(status().isBadRequest());
    }
}
