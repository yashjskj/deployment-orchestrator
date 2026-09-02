package ai.msg.deploymentorchestrator.config;

import ai.msg.deploymentorchestrator.security.JwtAuthenticationFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.util.Map;


/**
 * Stateless bearer-token security.
 *
 * CSRF protection is off because there is no cookie or session to ride on — the credential is an
 * Authorization header the frontend attaches explicitly, which a cross-site form post cannot do.
 *
 * Role checks live on the controller methods as {@code @PreAuthorize}, next to the endpoints they
 * govern, rather than as URL patterns here. Keeping "only a release manager may approve" beside
 * the approve method is much harder to get accidentally out of step than a matcher list.
 */
@Configuration
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        ObjectMapper errorMapper = new ObjectMapper();

        http
                .csrf(csrf -> csrf.disable())
                .cors(cors -> {
                })
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // Sign-in itself, and the client id the browser needs to start sign-in.
                        .requestMatchers("/api/auth/google", "/api/auth/config").permitAll()
                        // Liveness/readiness for the load balancer and compose healthchecks.
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().permitAll())
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint((request, response, exception) ->
                                writeError(response, errorMapper, HttpStatus.UNAUTHORIZED,
                                        "Sign in to continue"))
                        .accessDeniedHandler((request, response, exception) ->
                                writeError(response, errorMapper, HttpStatus.FORBIDDEN,
                                        "Your role does not allow this action")))
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    private void writeError(jakarta.servlet.http.HttpServletResponse response, ObjectMapper mapper,
                            HttpStatus status, String message) throws java.io.IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        mapper.writeValue(response.getWriter(), Map.of(
                "status", status.value(),
                "error", status.getReasonPhrase(),
                "message", message));
    }
}
