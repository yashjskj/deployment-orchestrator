package ai.msg.deploymentorchestrator.controller;

import ai.msg.deploymentorchestrator.helpers.UserHelper;
import ai.msg.deploymentorchestrator.model.AuthUser;
import ai.msg.deploymentorchestrator.model.dto.SaveUserRequest;
import ai.msg.deploymentorchestrator.model.dto.UserDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;


/**
 * The allowed-user list. Managing access is release-manager only — an SRE who could grant
 * themselves release-manager could approve their own deployments, which would make the separation
 * between the two roles decorative.
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/api/users")
@PreAuthorize("hasRole('RELEASE_MANAGER')")
public class UserController {

    private static final Logger log = LogManager.getLogger(UserController.class);

    private final UserHelper userHelper;

    @GetMapping
    public List<UserDto> list() {
        return userHelper.list();
    }

    /** Upsert by email, so re-adding somebody updates their role instead of failing. */
    @PostMapping
    public UserDto save(@Valid @RequestBody SaveUserRequest request, @AuthenticationPrincipal AuthUser user) {
        return userHelper.save(request, user);
    }

    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id, @AuthenticationPrincipal AuthUser user) {
        userHelper.delete(id, user);
    }
}
