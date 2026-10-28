package ai.msg.deploymentorchestrator.mysql.repository.orchestratorRepository;

import ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.UserJenkinsTokenEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;


/** Keyed by lowercased email, like app_user. */
@Repository
public interface UserJenkinsTokenRepository extends JpaRepository<UserJenkinsTokenEntity, String> {
}
