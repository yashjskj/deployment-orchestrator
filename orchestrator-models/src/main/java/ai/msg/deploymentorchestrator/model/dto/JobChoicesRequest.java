package ai.msg.deploymentorchestrator.model.dto;

import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;


/** The designer asking which choices a job's Active Choices parameters offer for the values picked so far. */
@Data
public class JobChoicesRequest {

    private String job;

    /** Values already picked on the node; the reactive scripts read these as their inputs. */
    private Map<String, String> values = new LinkedHashMap<>();
}
