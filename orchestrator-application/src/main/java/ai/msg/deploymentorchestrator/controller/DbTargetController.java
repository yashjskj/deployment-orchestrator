package ai.msg.deploymentorchestrator.controller;

import ai.msg.deploymentorchestrator.helpers.DbTargetHelper;
import ai.msg.deploymentorchestrator.model.dto.DbEngineDto;
import ai.msg.deploymentorchestrator.model.enums.DbEngine;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;


/** The engine/host catalogue a query node picks from. */
@RequiredArgsConstructor
@RestController
@RequestMapping("/api/db")
public class DbTargetController {

    private static final Logger log = LogManager.getLogger(DbTargetController.class);

    private final DbTargetHelper dbTargetHelper;

    /**
     * Every engine with its configured hosts. The designer renders this as an engine select whose
     * choice filters the host select.
     */
    @GetMapping("/engines")
    public Map<String, Object> engines() {
        List<DbEngineDto> engines = dbTargetHelper.engines();
        return Map.of(
                "engines", engines,
                // Surfaced so the designer can warn that query nodes will fail for a missing
                // credential, instead of leaving that to be discovered mid-release.
                "credentialsConfigured", dbTargetHelper.hasCredentials());
    }

    /**
     * Databases on one configured host, so the designer can offer a database select once a host
     * is picked. Only hosts from {@link #engines()} are accepted.
     */
    @GetMapping("/databases")
    public List<String> databases(@RequestParam DbEngine engine, @RequestParam String host) {
        return dbTargetHelper.databases(engine, host);
    }
}
