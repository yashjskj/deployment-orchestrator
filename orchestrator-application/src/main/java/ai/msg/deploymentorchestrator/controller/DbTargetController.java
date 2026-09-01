package ai.msg.deploymentorchestrator.controller;

import ai.msg.deploymentorchestrator.model.dto.DbEngineDto;
import ai.msg.deploymentorchestrator.service.DbTargetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** The engine/host catalogue a query node picks from. */
@Slf4j
@RequiredArgsConstructor
@RestController
@RequestMapping("/api/db")
public class DbTargetController {

    private final DbTargetService dbTargetService;

    /**
     * Every engine with its configured hosts. The designer renders this as an engine select whose
     * choice filters the host select.
     */
    @GetMapping("/engines")
    public Map<String, Object> engines() {
        List<DbEngineDto> engines = dbTargetService.engines();
        return Map.of(
                "engines", engines,
                // Surfaced so the designer can warn that query nodes will fail for a missing
                // credential, instead of leaving that to be discovered mid-release.
                "credentialsConfigured", dbTargetService.hasCredentials());
    }
}
