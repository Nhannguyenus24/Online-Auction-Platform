package com.auction.utils;
import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.text.ParseException;
import java.time.Instant;
import java.util.Date;
import java.util.Set;

public class JwtUtils {

    /** Claim that says what a token may be used for, so one kind cannot stand in for another. */
    private static final String TYPE_CLAIM = "type";
    private static final String TYPE_ACCESS = "access";
    private static final String TYPE_REFRESH = "refresh";

    /** True if the user logged in with a second step. */
    public static final String MFA_CLAIM = "mfa";

    private static final int MIN_SECRET_BYTES = 32;

    /** Example values published in this repository: anyone could sign tokens with them. */
    private static final Set<String> PUBLISHED_SECRETS = Set.of(
        "your-jwt-secret-key-minimum-32-characters-long",
        "dev-secret-key-minimum-32-characters-long-for-testing",
        "your_long_secret_key_minimum_32_characters_for_production",
        "your_secure_jwt_secret_minimum_32_characters",
        "your-secret-key-minimum-32-chars");

    private String jwtSecret;
    private long accessTokenExpirationMs;
    private long refreshTokenExpirationMs;

    public JwtUtils(String jwtSecret, long accessTokenExpirationMs, long refreshTokenExpirationMs) {
        if (jwtSecret == null || jwtSecret.getBytes().length < MIN_SECRET_BYTES) {
            throw new IllegalArgumentException("JWT_SECRET must be at least " + MIN_SECRET_BYTES + " bytes long");
        }
        if (PUBLISHED_SECRETS.contains(jwtSecret)) {
            throw new IllegalArgumentException("JWT_SECRET is an example value from the documentation; generate your own");
        }
        this.jwtSecret = jwtSecret;
        this.accessTokenExpirationMs = accessTokenExpirationMs;
        this.refreshTokenExpirationMs = refreshTokenExpirationMs;
    }

    /**
     * Generate access token (15 minutes)
     */
    public String generateAccessToken(Integer userId, String email, String role) {
        return generateAccessToken(userId, email, role, false);
    }

    /**
     * Generate access token (15 minutes)
     * @param mfa whether the login needed a second step
     */
    public String generateAccessToken(Integer userId, String email, String role, boolean mfa) {
        try {
            Instant now = Instant.now();
            Instant expiryDate = now.plusMillis(accessTokenExpirationMs);

            JWTClaimsSet claimsSet = new JWTClaimsSet.Builder()
                    .subject(String.valueOf(userId))
                    .claim("email", email)
                    .claim("role", role)
                    .claim(MFA_CLAIM, mfa)
                    .claim(TYPE_CLAIM, TYPE_ACCESS)
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(expiryDate))
                    .build();

            SignedJWT signedJWT = new SignedJWT(
                    new JWSHeader(JWSAlgorithm.HS256),
                    claimsSet
            );

            JWSSigner signer = new MACSigner(jwtSecret.getBytes());
            signedJWT.sign(signer);

            return signedJWT.serialize();
        } catch (JOSEException e) {
            throw new RuntimeException("Error generating access token", e);
        }
    }

    /**
     * Generate refresh token (7 days)
     * @param tokenId identifies the token, so the issuer can revoke it
     */
    public String generateRefreshToken(Integer userId, String tokenId) {
        try {
            Instant now = Instant.now();
            Instant expiryDate = now.plusMillis(refreshTokenExpirationMs);

            JWTClaimsSet claimsSet = new JWTClaimsSet.Builder()
                    .subject(String.valueOf(userId))
                    .jwtID(tokenId)
                    .claim(TYPE_CLAIM, TYPE_REFRESH)
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(expiryDate))
                    .build();

            SignedJWT signedJWT = new SignedJWT(
                    new JWSHeader(JWSAlgorithm.HS256),
                    claimsSet
            );

            JWSSigner signer = new MACSigner(jwtSecret.getBytes());
            signedJWT.sign(signer);

            return signedJWT.serialize();
        } catch (JOSEException e) {
            throw new RuntimeException("Error generating refresh token", e);
        }
    }

    /**
     * Generate email verification token (24 hours)
     */
    public String generateEmailVerificationToken(Integer userId) {
        try {
            Instant now = Instant.now();
            Instant expiryDate = now.plusMillis(24 * 60 * 60 * 1000L); // 24 hours

            JWTClaimsSet claimsSet = new JWTClaimsSet.Builder()
                    .subject(String.valueOf(userId))
                    .claim("type", "email_verification")
                    .issueTime(Date.from(now))
                    .expirationTime(Date.from(expiryDate))
                    .build();

            SignedJWT signedJWT = new SignedJWT(
                    new JWSHeader(JWSAlgorithm.HS256),
                    claimsSet
            );

            JWSSigner signer = new MACSigner(jwtSecret.getBytes());
            signedJWT.sign(signer);

            return signedJWT.serialize();
        } catch (JOSEException e) {
            throw new RuntimeException("Error generating email verification token", e);
        }
    }

    /**
     * Validate an access token and return its claims
     */
    public JWTClaimsSet validateAccessToken(String token) {
        return validateToken(token, TYPE_ACCESS);
    }

    /**
     * Validate a refresh token. Only the issuer knows whether it was revoked.
     */
    public RefreshClaims validateRefreshToken(String token) {
        JWTClaimsSet claims = validateToken(token, TYPE_REFRESH);
        if (claims.getJWTID() == null) {
            throw new RuntimeException("Token has no id");
        }
        return new RefreshClaims(Integer.parseInt(claims.getSubject()), claims.getJWTID());
    }

    public record RefreshClaims(int userId, String tokenId) {}

    private JWTClaimsSet validateToken(String token, String expectedType) {
        try {
            SignedJWT signedJWT = SignedJWT.parse(token);
            JWSVerifier verifier = new MACVerifier(jwtSecret.getBytes());

            if (!signedJWT.verify(verifier)) {
                throw new RuntimeException("Invalid token signature");
            }

            JWTClaimsSet claims = signedJWT.getJWTClaimsSet();

            // Check expiration
            Date expirationTime = claims.getExpirationTime();
            if (expirationTime != null && expirationTime.before(new Date())) {
                throw new RuntimeException("Token has expired");
            }

            if (!expectedType.equals(claims.getClaim(TYPE_CLAIM))) {
                throw new RuntimeException("Wrong token type");
            }

            return claims;
        } catch (ParseException | JOSEException e) {
            throw new RuntimeException("Error validating token", e);
        }
    }

    /**
     * Get user ID from an access token
     */
    public Integer getUserIdFromToken(String token) {
        JWTClaimsSet claims = validateAccessToken(token);
        return Integer.valueOf(claims.getSubject());
    }

    /**
     * Get email from an access token
     */
    public String getEmailFromToken(String token) {
        JWTClaimsSet claims = validateAccessToken(token);
        return (String) claims.getClaim("email");
    }

    /**
     * Get role from an access token
     */
    public String getRoleFromToken(String token) {
        JWTClaimsSet claims = validateAccessToken(token);
        return (String) claims.getClaim("role");
    }

    /**
     * Check if an access token is expired or otherwise invalid
     */
    public boolean isTokenExpired(String token) {
        try {
            JWTClaimsSet claims = validateAccessToken(token);
            Date expirationTime = claims.getExpirationTime();
            return expirationTime != null && expirationTime.before(new Date());
        } catch (Exception e) {
            return true;
        }
    }
}
