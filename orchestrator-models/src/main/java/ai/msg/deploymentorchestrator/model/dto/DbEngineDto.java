package ai.msg.deploymentorchestrator.model.dto;

import ai.msg.deploymentorchestrator.model.enums.DbEngine;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;


/** An engine plus the hosts central config says are reachable for it. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DbEngineDto {

    private DbEngine engine;

    private String label;

    private int defaultPort;

    private List<String> hosts;
}
