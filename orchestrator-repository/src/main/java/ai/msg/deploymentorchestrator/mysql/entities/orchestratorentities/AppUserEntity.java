package ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities;

import ai.msg.deploymentorchestrator.model.dto.UserDto;
import ai.msg.deploymentorchestrator.model.enums.UserRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;


/**
 * The allow-list Google SSO checks against. Signing in with a valid Google account is not
 * enough — there has to be an enabled row here, and its role is what the caller gets.
 */
@Data
@Entity
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table(name = "app_user", schema = "deployment_orchestrator")
public class AppUserEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "email", length = 191, nullable = false, unique = true)
    private String email;

    @Column(name = "name", length = 191)
    private String name;

    @Column(name = "picture_url", length = 512)
    private String pictureUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", length = 32, nullable = false)
    private UserRole role;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public UserDto toDto() {
        return UserDto.builder()
                .id(id)
                .email(email)
                .name(name)
                .role(role)
                .enabled(enabled)
                .pictureUrl(pictureUrl)
                .lastLoginAt(lastLoginAt)
                .createdAt(createdAt)
                .build();
    }
}
