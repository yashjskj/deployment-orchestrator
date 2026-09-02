package ai.msg.deploymentorchestrator.security;

import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.security.AuthService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;


/**
 * Turns a {@code Authorization: Bearer <token>} header into an authenticated request.
 *
 * The user is re-read from the database on every request rather than trusted from the token's
 * claims. That costs one indexed lookup and buys immediate revocation: disabling an account or
 * demoting a release manager takes effect on their next request instead of whenever their
 * multi-hour token happens to expire.
 *
 * An absent or invalid token is not an error here — the request simply stays anonymous and the
 * authorization rules decide what happens, so public endpoints keep working.
 */
@RequiredArgsConstructor
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LogManager.getLogger(JwtAuthenticationFilter.class);

    private static final String BEARER_PREFIX = "Bearer ";

    private final AuthService authService;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {

        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith(BEARER_PREFIX)
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            String token = header.substring(BEARER_PREFIX.length()).trim();
            try {
                authService.resolveActiveUser(token).ifPresent(this::authenticate);
            }
            catch (Exception e) {
                // A database blip must not turn into a 500 on every request; the request continues
                // unauthenticated and the authorization rules reject it with a 401.
                log.warn("Could not resolve bearer token: {}", e.getMessage());
            }
        }
        chain.doFilter(request, response);
    }

    private void authenticate(AuthUser user) {
        var authority = new SimpleGrantedAuthority("ROLE_" + user.getRole().name());
        var authentication = new UsernamePasswordAuthenticationToken(user, null, List.of(authority));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
