package ai.msg.deploymentorchestrator.mysql.entities.orchestratorEntities.converters;

import ai.msg.deploymentorchestrator.utils.ObjectMapperConfig;
import com.fasterxml.jackson.core.type.TypeReference;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.LinkedHashMap;
import java.util.Map;


/** Stores the per-execution metadata map as a JSON column. */
@Converter
public class StringMapConverter implements AttributeConverter<Map<String, String>, String> {

    @Override
    public String convertToDatabaseColumn(Map<String, String> map) {
        try {
            return ObjectMapperConfig.internalMapper()
                    .writeValueAsString(map == null ? new LinkedHashMap<>() : map);
        }
        catch (Exception e) {
            throw new IllegalArgumentException("Error serializing metadata: " + e.getMessage(), e);
        }
    }

    @Override
    public Map<String, String> convertToEntityAttribute(String json) {
        if (json == null || json.isBlank()) return new LinkedHashMap<>();
        try {
            return ObjectMapperConfig.internalMapper()
                    .readValue(json, new TypeReference<LinkedHashMap<String, String>>() {});
        }
        catch (Exception e) {
            throw new IllegalArgumentException("Error deserializing metadata: " + e.getMessage(), e);
        }
    }
}
