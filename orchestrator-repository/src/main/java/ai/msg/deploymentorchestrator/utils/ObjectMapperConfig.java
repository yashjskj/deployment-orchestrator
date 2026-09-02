package ai.msg.deploymentorchestrator.utils;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.module.blackbird.BlackbirdModule;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;


/**
 * Explicit Jackson 2 mapper for internal serialization — the JSON columns and the definition
 * snapshots. Spring Boot 4 auto-configures Jackson 3 for the web layer; this bean is separate
 * from that on purpose, so a change to the API's serialization settings cannot silently change
 * how rows already in the database are read back.
 *
 * Static so the JPA {@code AttributeConverter}s, which JPA instantiates itself and which are
 * therefore outside the Spring context, can use exactly the same configuration.
 */
@Configuration
public class ObjectMapperConfig {

    private static final ObjectMapper INTERNAL_MAPPER = JsonMapper.builder()
            .addModule(new BlackbirdModule())
            .configure(JsonParser.Feature.ALLOW_SINGLE_QUOTES, true)
            // Old rows must stay readable after a model gains or loses a field.
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            // Jackson 3 (Spring Boot 4) flipped FAIL_ON_NULL_FOR_PRIMITIVES to enabled by
            // default; restore the prior behaviour so null/absent values map to 0/false.
            .configure(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES, false)
            .serializationInclusion(JsonInclude.Include.NON_NULL)
            .build();

    /** The same mapper the entity converters use. */
    public static ObjectMapper internalMapper() {
        return INTERNAL_MAPPER;
    }

    @Bean("internalObjectMapper")
    @Scope(ConfigurableBeanFactory.SCOPE_SINGLETON)
    public ObjectMapper internalObjectMapper() {
        return INTERNAL_MAPPER;
    }
}
