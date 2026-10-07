package ai.msg.deploymentorchestrator.model.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;


/**
 * One live build-parameter definition read from Jenkins, used to render the right input in the
 * designer: {@code choices} becomes a select (a checkbox list when {@code multiSelect}), a Boolean
 * type becomes a checkbox, everything else a text field.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class JobParameterDto {

    private String name;

    /** e.g. StringParameterDefinition, ChoiceParameterDefinition, BooleanParameterDefinition. */
    private String type;

    private List<String> choices;

    /** Serialized as "default" — "default" is not a legal Java field name. */
    @JsonProperty("default")
    private String defaultValue;

    private String description;

    /**
     * True for an Active Choices parameter whose {@code choices} may change when a
     * {@code referencedParameters} value changes — the designer re-asks via
     * /api/jenkins/job-parameters/choices.
     */
    private boolean dynamic;

    private boolean multiSelect;

    private List<String> referencedParameters;

    /** Why an Active Choices parameter has no choices to offer, shown as the field's hint. */
    private String choicesError;
}
