package ai.msg.deploymentorchestrator.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;


/** Our own session token, handed out once the Google id_token and the DB allow-list both check out. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoginResponse {

    private String token;

    private Instant expiresAt;

    private UserDto user;
}
