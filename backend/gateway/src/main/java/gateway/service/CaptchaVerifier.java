package gateway.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Asks Google whether a reCAPTCHA was solved. Without a secret key every request passes, for
 * local development. It also passes when Google cannot be reached: the rate limits still hold,
 * and nobody could log in otherwise.
 */
@Component
public class CaptchaVerifier {
    private static final Logger log = LoggerFactory.getLogger(CaptchaVerifier.class);
    private static final String VERIFY_URL = "https://www.google.com/recaptcha/api/siteverify";
    private static final int MAX_TOKEN_LENGTH = 8192;
    private static final Duration TIMEOUT = Duration.ofSeconds(3);

    /** Google accepts a token once, but a login with two steps sends it with each of them. */
    private static final Duration SECOND_STEP_TIME = Duration.ofMinutes(5);
    private static final int SECOND_STEP_TRIES = 5;
    private static final RedisScript<Long> USE_AGAIN = RedisScript.of("""
        if redis.call('EXISTS', KEYS[1]) == 0 then return -1 end
        return redis.call('DECR', KEYS[1])
        """, Long.class);

    private final StringRedisTemplate redis;
    private final RestClient http;
    private final String secretKey;

    record Answer(boolean success, @JsonProperty("error-codes") List<String> errorCodes) {}

    @Autowired
    public CaptchaVerifier(StringRedisTemplate redis, @Value("${recaptcha.secret-key:}") String secretKey) {
        this(redis, RestClient.builder().requestFactory(requestFactory()), secretKey);
    }

    CaptchaVerifier(StringRedisTemplate redis, RestClient.Builder http, String secretKey) {
        this.redis = redis;
        this.http = http.build();
        this.secretKey = secretKey;
        if (secretKey.isBlank()) {
            log.warn("RECAPTCHA_SECRET_KEY is empty: robots can register and guess passwords");
        }
    }

    private static SimpleClientHttpRequestFactory requestFactory() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(TIMEOUT);
        factory.setReadTimeout(TIMEOUT);
        return factory;
    }

    /**
     * @param email      the account the request is about; a token cannot be used for another one
     * @param secondStep the request also has the code of a two-step login
     */
    public boolean passes(String token, String email, boolean secondStep) {
        if (secretKey.isBlank()) {
            return true;
        }
        if (token == null || token.isBlank() || token.length() > MAX_TOKEN_LENGTH) {
            return false;
        }
        String key = "captcha:" + hash(token + "\n" + email.trim().toLowerCase(Locale.ROOT));
        try {
            if (secondStep && redis.execute(USE_AGAIN, List.of(key)) >= 0) {
                return true;
            }
        } catch (DataAccessException e) {
            log.error("Redis is not available, not checking the reCAPTCHA of a second step: {}", e.getMessage());
            return true;
        }
        if (!solved(token)) {
            return false;
        }
        try {
            redis.opsForValue().set(key, String.valueOf(SECOND_STEP_TRIES), SECOND_STEP_TIME);
        } catch (DataAccessException e) {
            log.error("Redis is not available, could not remember a reCAPTCHA: {}", e.getMessage());
        }
        return true;
    }

    private boolean solved(String token) {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("secret", secretKey);
        form.add("response", token);
        try {
            // Without the type Spring sends multipart, which Google does not read
            Answer answer = http.post().uri(VERIFY_URL).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form).retrieve().body(Answer.class);
            if (answer != null && !answer.success()) {
                // "invalid-input-secret" here means that RECAPTCHA_SECRET_KEY is wrong
                log.warn("reCAPTCHA refused: {}", answer.errorCodes());
                return false;
            }
        } catch (RestClientException e) {
            log.error("Google did not verify a reCAPTCHA, letting the request pass: {}", e.getMessage());
        }
        return true;
    }

    private static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
