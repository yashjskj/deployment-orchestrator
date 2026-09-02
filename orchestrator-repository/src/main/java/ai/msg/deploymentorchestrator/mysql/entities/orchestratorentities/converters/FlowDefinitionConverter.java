package ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.converters;

import ai.msg.deploymentorchestrator.model.flow.FlowDefinition;
import ai.msg.deploymentorchestrator.utils.ObjectMapperConfig;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;


/** Stores a whole designer document in the `definition` / `definition_snapshot` JSON columns. */
@Converter
public class FlowDefinitionConverter implements AttributeConverter<FlowDefinition, String> {

    @Override
    public String convertToDatabaseColumn(FlowDefinition definition) {
        try {
            return ObjectMapperConfig.internalMapper()
                    .writeValueAsString(definition == null ? new FlowDefinition() : definition);
        }
        catch (Exception e) {
            throw new IllegalArgumentException("Error serializing flow definition: " + e.getMessage(), e);
        }
    }

    @Override
    public FlowDefinition convertToEntityAttribute(String json) {
        if (json == null || json.isBlank()) return new FlowDefinition();
        try {
            return ObjectMapperConfig.internalMapper().readValue(json, FlowDefinition.class);
        }
        catch (Exception e) {
            throw new IllegalArgumentException("Error deserializing flow definition: " + e.getMessage(), e);
        }
    }
}
