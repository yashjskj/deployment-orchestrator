package ai.msg.deploymentorchestrator.mysql.repository.orchestratorrepository;

import ai.msg.deploymentorchestrator.mysql.entities.orchestratorentities.AppUserEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AppUserRepository extends JpaRepository<AppUserEntity, Long> {

    /** Emails are stored lowercased, so callers must lowercase before looking up. */
    Optional<AppUserEntity> findByEmail(String email);

    List<AppUserEntity> findAllByOrderByEmailAsc();
}
