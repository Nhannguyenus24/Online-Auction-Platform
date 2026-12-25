package gateway.config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Locale;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import com.auction.utils.JwtUtils;
import com.nimbusds.jwt.JWTClaimsSet;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Custom JWT Authentication Filter using JwtUtils
 * Only validates JWT for protected endpoints, skips public endpoints
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    /** The user's role may only be used after a two-step login, and this was none. */
    static final GrantedAuthority MFA_MISSING = new SimpleGrantedAuthority("MFA_MISSING");

    private final JwtUtils jwtUtils;
    private final Set<String> mfaRequiredRoles;
    private static final Logger log =  LoggerFactory.getLogger(JwtAuthenticationFilter.class);
    public  JwtAuthenticationFilter(JwtUtils jwtUtils, Set<String> mfaRequiredRoles) {
        this.jwtUtils = jwtUtils;
        this.mfaRequiredRoles = mfaRequiredRoles;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                   HttpServletResponse response,
                                   FilterChain filterChain)
            throws ServletException, IOException {

        // Skip JWT validation for OPTIONS requests (CORS preflight)
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        // Get Authorization header
        String authHeader = request.getHeader("Authorization");
        String requestPath = request.getRequestURI();
        // Check if this is a protected endpoint
        boolean isProtectedEndpoint = isProtectedEndpoint(requestPath);
        
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            try {
                String token = authHeader.substring(7);
                
                // Validate and decode JWT using JwtUtils
                JWTClaimsSet claims = jwtUtils.validateAccessToken(token);
                
                // Extract claims
                String userId = claims.getSubject();
                String role = (String) claims.getClaim("role");
                
                // Build authorities
                Collection<GrantedAuthority> authorities = new ArrayList<>();
                if (role != null && mfaRequiredRoles.contains(role.toLowerCase(Locale.ROOT))
                        && !Boolean.TRUE.equals(claims.getClaim(JwtUtils.MFA_CLAIM))) {
                    // Without the role instead of refusing the request, so the user can still turn it on
                    authorities.add(MFA_MISSING);
                    role = "bidder";
                }
                if (role != null) {
                    // Add ROLE_ prefix if not already present
                    String roleName = role.startsWith("ROLE_") ? role.toUpperCase() : "ROLE_" + role.toUpperCase();
                    authorities.add(new SimpleGrantedAuthority(roleName));
                    log.info("Added authority: {} for user: {}", roleName, userId);
                }
                
                // Create authentication token
                Authentication auth = new UsernamePasswordAuthenticationToken(
                    userId,
                    null,
                    authorities
                );
                
                SecurityContextHolder.getContext().setAuthentication(auth);
                log.info("JWT validated for user: {} with role: {} (authorities: {})", userId, role, authorities);
                
            } catch (Exception e) {
                log.warn("JWT validation failed: {}", e.getMessage());
                // Return 401 Unauthorized for invalid token
                reject(response, "Invalid or expired token");
                return;
            }
        } else if (isProtectedEndpoint) {
            // Return 401 Unauthorized if token is missing for protected endpoint
            log.warn("Missing authorization token for protected endpoint: {}", requestPath);
            reject(response, "Missing authorization token");
            return;
        }
        
        filterChain.doFilter(request, response);
    }
    
    /**
     * Answer 401 directly. sendError() would forward to /error, which needs a
     * login itself and turns the answer into 403, so clients would not refresh
     * their token.
     */
    private static void reject(HttpServletResponse response, String message) throws IOException {
        SecurityContextHolder.clearContext();
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.getWriter().write("{\"success\":false,\"statusCode\":401,\"message\":\"" + message + "\"}");
    }

    /**
     * Check if the request path is a protected endpoint
     */
    private boolean isProtectedEndpoint(String requestPath) {
        return requestPath.startsWith("/api/admin/") ||
               requestPath.startsWith("/api/seller/") ||
               requestPath.startsWith("/api/bidder/");
    }
}
