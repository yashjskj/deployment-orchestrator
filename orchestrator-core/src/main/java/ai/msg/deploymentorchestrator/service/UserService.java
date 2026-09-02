package ai.msg.deploymentorchestrator.service;

import ai.msg.deploymentorchestrator.config.OrchestratorProperties;
import ai.msg.deploymentorchestrator.exception.BadRequestException;
import ai.msg.deploymentorchestrator.exception.NotFoundException;
import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.model.dto.SaveUserRequest;
import ai.msg.deploymentorchestrator.model.dto.UserDto;
import ai.msg.deploymentorchestrator.model.enums.UserRole;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorentities.AppUserEntity;
import ai.msg.deploymentorchestrator.mysql.repository.orchestratorrepository.AppUserRepository;
import ai.msg.deploymentorchestrator.util.EmailDomains;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** The allowed-user list: who can sign in, and with which role. */
@Slf4j
@RequiredArgsConstructor
@Service
public class UserService {

    private final AppUserRepository appUserRepository;

    private final OrchestratorProperties props;

    private final AuditService auditService;

    /**
     * Seeds the release managers named in config when the table is empty.
     *
     * Without this there is a bootstrap deadlock on a fresh database: logging in requires a row,
     * and creating a row requires a logged-in release manager. Seeding only happens when the
     * table is empty, so it can never quietly re-grant access that somebody revoked.
     */
    @PostConstruct
    @Transactional(transactionManager = "orchestratorTransactionManager")
    public void seedBootstrapReleaseManagers() {
        List<String> bootstrap = props.getAuth().getBootstrapReleaseManagers();
        if (bootstrap == null || bootstrap.isEmpty()) return;

        try {
            if (appUserRepository.count() > 0) {
                log.info("app_user already populated — skipping bootstrap seeding");
                return;
            }
            Instant now = Instant.now();
            for (String rawEmail : bootstrap) {
                String email = normalize(rawEmail);
                if (email.isBlank()) continue;
                appUserRepository.save(AppUserEntity.builder()
                        .email(email)
                        .name(email)
                        .role(UserRole.RELEASE_MANAGER)
                        .enabled(true)
                        .createdAt(now)
                        .updatedAt(now)
                        .build());
                log.info("Seeded bootstrap RELEASE_MANAGER {}", email);
            }
        }
        catch (Exception e) {
            // A database that is not reachable yet must not stop the app from starting; the
            // seeding is idempotent and can be redone by restarting once the DB is up.
            log.warn("Bootstrap user seeding skipped: {}", e.getMessage());
        }
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", readOnly = true)
    public List<UserDto> list() {
        return appUserRepository.findAllByOrderByEmailAsc().stream().map(AppUserEntity::toDto).toList();
    }

    @Transactional(transactionManager = "orchestratorTransactionManager", readOnly = true)
    public Optional<AppUserEntity> findByEmail(String email) {
        return appUserRepository.findByEmail(normalize(email));
    }

    @Transactional(transactionManager = "orchestratorTransactionManager")
    public UserDto save(SaveUserRequest request, AuthUser actor) {
        String email = normalize(request.getEmail());
        if (email.isBlank()) throw new BadRequestException("Email is required");

        Instant now = Instant.now();
        AppUserEntity entity = appUserRepository.findByEmail(email).orElseGet(() -> AppUserEntity.builder()
                .email(email)
                .createdAt(now)
                .build());

        boolean isNew = entity.getId() == null;
        // Only new grants are domain-checked. An existing out-of-domain row — seeded before the
        // rule, or bootstrapped from config — must stay editable, or the one action that fixes it
        // (disabling it) would be blocked by the rule it violates.
        if (isNew) requireAllowedDomain(email);

        // Guard against a release manager locking everyone out by demoting or disabling the last
        // one, which would leave the user list unmanageable without a DB console.
        if (!isNew && entity.getRole() == UserRole.RELEASE_MANAGER
                && (request.getRole() != UserRole.RELEASE_MANAGER || !request.isEnabled())
                && countEnabledReleaseManagers() <= 1) {
            throw new BadRequestException(
                    "This is the last enabled release manager — promote another one before changing this account");
        }

        entity.setName(request.getName() == null || request.getName().isBlank() ? email : request.getName());
        entity.setRole(request.getRole());
        entity.setEnabled(request.isEnabled());
        entity.setUpdatedAt(now);

        AppUserEntity saved = appUserRepository.save(entity);
        auditService.record(actor, isNew ? "USER_CREATE" : "USER_UPDATE", "app_user", email,
                "role=" + saved.getRole() + " enabled=" + saved.isEnabled());
        return saved.toDto();
    }

    @Transactional(transactionManager = "orchestratorTransactionManager")
    public void delete(Long id, AuthUser actor) {
        AppUserEntity entity = appUserRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("No such user: " + id));

        if (entity.getRole() == UserRole.RELEASE_MANAGER && entity.isEnabled() && countEnabledReleaseManagers() <= 1) {
            throw new BadRequestException(
                    "This is the last enabled release manager — promote another one before deleting this account");
        }
        if (actor != null && entity.getEmail().equalsIgnoreCase(actor.getEmail())) {
            throw new BadRequestException("You cannot delete your own account");
        }

        appUserRepository.delete(entity);
        auditService.record(actor, "USER_DELETE", "app_user", entity.getEmail(), null);
    }

    /** Stamped on every successful login so a stale account is easy to spot in the user list. */
    @Transactional(transactionManager = "orchestratorTransactionManager")
    public void recordLogin(AppUserEntity user, String name, String pictureUrl) {
        try {
            Instant now = Instant.now();
            user.setLastLoginAt(now);
            user.setUpdatedAt(now);
            // Keep the display name and avatar in step with Google, but never overwrite with blanks.
            if (name != null && !name.isBlank()) user.setName(name);
            if (pictureUrl != null && !pictureUrl.isBlank()) user.setPictureUrl(pictureUrl);
            appUserRepository.save(user);
        }
        catch (Exception e) {
            log.warn("Could not stamp last_login_at for {}: {}", user.getEmail(), e.getMessage());
        }
    }

    /**
     * The same domain rule sign-in applies, enforced when access is granted rather than only when
     * it is first used — otherwise an outside address can sit in the list looking authorised and
     * fail at login, which reads as a bug to whoever was added.
     */
    private void requireAllowedDomain(String email) {
        List<String> allowed = props.getAuth().getAllowedDomains();
        if (!EmailDomains.isAllowed(email, allowed)) {
            throw new BadRequestException("Access can only be granted to an address at: "
                    + String.join(", ", allowed));
        }
    }

    private long countEnabledReleaseManagers() {
        return appUserRepository.findAllByOrderByEmailAsc().stream()
                .filter(user -> user.isEnabled() && user.getRole() == UserRole.RELEASE_MANAGER)
                .count();
    }

    private String normalize(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }
}
