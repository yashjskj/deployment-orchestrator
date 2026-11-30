package ai.msg.deploymentorchestrator.model.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CmrBuildDto {
    private String serviceName;
    private String jobName;
    private String buildNumber;
}
