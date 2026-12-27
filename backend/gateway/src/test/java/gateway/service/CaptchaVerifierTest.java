package gateway.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class CaptchaVerifierTest {
    private static final String EMAIL = "ann@example.com";

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final RestClient.Builder http = RestClient.builder();
    private final MockRestServiceServer google = MockRestServiceServer.bindTo(http).build();
    private final CaptchaVerifier captcha = new CaptchaVerifier(redis, http, "secret");

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(values);
    }

    private void remembered(long result) {
        when(redis.execute(any(RedisScript.class), anyList())).thenReturn(result);
    }

    private void googleSays(String answer) {
        google.expect(requestTo("https://www.google.com/recaptcha/api/siteverify"))
            .andExpect(content().formDataContains(Map.of("secret", "secret", "response", "token")))
            .andRespond(withSuccess(answer, MediaType.APPLICATION_JSON));
    }

    @Test
    void googleDecides() {
        googleSays("{\"success\": true, \"hostname\": \"localhost\"}");
        assertTrue(captcha.passes("token", EMAIL, false));
        google.reset();
        googleSays("{\"success\": false, \"error-codes\": [\"timeout-or-duplicate\"]}");
        assertFalse(captcha.passes("token", EMAIL, false));
        google.verify();
    }

    @Test
    void noTokenNoLogin() {
        assertFalse(captcha.passes(null, EMAIL, false));
        assertFalse(captcha.passes(" ", EMAIL, true));
        assertFalse(captcha.passes("x".repeat(10_000), EMAIL, false));
        google.verify();
    }

    @Test
    void theSecondStepMayUseTheTokenAgain() {
        remembered(4);
        assertTrue(captcha.passes("token", EMAIL, true));
        google.verify(); // was not asked: it would refuse the token
    }

    @Test
    void aCodeDoesNotReplaceTheCaptcha() {
        remembered(-1);
        googleSays("{\"success\": false}");
        assertFalse(captcha.passes("token", EMAIL, true));
        google.verify();
    }

    @Test
    void aTokenIsRememberedForOneAccountOnly() {
        google.expect(ExpectedCount.twice(), requestTo("https://www.google.com/recaptcha/api/siteverify"))
            .andRespond(withSuccess("{\"success\": true}", MediaType.APPLICATION_JSON));
        captcha.passes("token", EMAIL, false);
        captcha.passes("token", "bob@example.com", false);
        var keys = ArgumentCaptor.forClass(String.class);
        verify(values, times(2)).set(keys.capture(), anyString(), any(Duration.class));
        List<String> used = keys.getAllValues();
        assertFalse(used.get(0).equals(used.get(1)));
        assertFalse(used.get(0).contains("token"));
    }

    @Test
    void peopleCanLogInWhileGoogleIsDown() {
        google.expect(requestTo("https://www.google.com/recaptcha/api/siteverify")).andRespond(withServerError());
        assertTrue(captcha.passes("token", EMAIL, false));
    }

    @Test
    void withoutAKeyNothingIsChecked() {
        StringRedisTemplate unused = mock(StringRedisTemplate.class);
        assertTrue(new CaptchaVerifier(unused, RestClient.builder(), "").passes(null, EMAIL, false));
        verifyNoInteractions(unused);
    }
}
