package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.model.dto.SaveUserRequest;
import ai.msg.deploymentorchestrator.model.dto.UserDto;
import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.AppUserEntity;

import java.util.List;
import java.util.Optional;


/** The allowed-user list: who can sign in, and with which role. */
public interface UserHelper {

    List<UserDto> list();

    Optional<AppUserEntity> findByEmail(String email);

    UserDto save(SaveUserRequest request, AuthUser actor);

    void delete(Long id, AuthUser actor);

    /** Stamped on every successful login so a stale account is easy to spot in the user list. */
    void recordLogin(AppUserEntity user, String name, String pictureUrl);
}
