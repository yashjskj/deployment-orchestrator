package ai.msg.deploymentorchestrator.model.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;


/**
 * The choices one Active Choices parameter offers for a given set of upstream values, evaluated
 * from the bundled job definitions (jenkins/job-params.json) — the plugin's REST representation
 * carries no choices at all, so without this the designer could only offer a text box.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DynamicChoicesDto {

    private List<String> choices;

    /** CHECKBOX and MULTI_SELECT parameters take several values, sent comma-separated. */
    private boolean multiSelect;

    /** Parameters whose value changes these choices, e.g. REGION for an ENV parameter. */
    private List<String> referencedParameters;

    /** Why the choices cannot be offered (e.g. they come from a script file on Jenkins). */
    private String error;
}
