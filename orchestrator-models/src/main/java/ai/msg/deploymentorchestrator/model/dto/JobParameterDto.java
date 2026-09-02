package ai.msg.deploymentorchestrator.model.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;


/**
 * One live build-parameter definition read from Jenkins, used to render the right input in the
 * designer: {@code choices} becomes a select, a Boolean type becomes a checkbox, everything else
 * a text field.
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
}
