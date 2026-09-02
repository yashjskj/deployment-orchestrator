package ai.msg.deploymentorchestrator.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;


/** A Jenkins job offered in the node editor's job picker. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JenkinsJobDto {

    private String name;

    private String url;

    /** Jenkins' own ball colour: blue = last build passed, red = failed, notbuilt, disabled, ... */
    private String color;
}
