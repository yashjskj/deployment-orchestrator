package ai.msg.deploymentorchestrator.security;

import ai.msg.deploymentorchestrator.config.AuthConfig;
import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.model.enums.UserRole;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;


/**
 * Supplies the local administrator identity used by the no-login dashboard.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final AuthConfig authConfig;

    public JwtAuthenticationFilter(AuthConfig authConfig) {
        this.authConfig = authConfig;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {

        String email = authConfig.getLocalUserEmail();
        authenticate(AuthUser.builder()
                .email(email)
                .name("local@localhost".equalsIgnoreCase(email) ? "Local user" : email)
                .role(UserRole.RELEASE_MANAGER)
                .build());
        chain.doFilter(request, response);
    }

    private void authenticate(AuthUser user) {
        var authorities = List.of(
                new SimpleGrantedAuthority("ROLE_SRE"),
                new SimpleGrantedAuthority("ROLE_RELEASE_MANAGER"));
        var authentication = new UsernamePasswordAuthenticationToken(user, null, authorities);
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
