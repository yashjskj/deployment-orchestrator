package ai.msg.deploymentorchestrator.util;

import ai.msg.deploymentorchestrator.util.LoggerEnums.JSON_LOGGER_FIELDS;
import ai.msg.deploymentorchestrator.util.LoggerEnums.MODULE_NAME;
import ai.msg.domain.logger.JsonLogger;

import java.util.Map;


/**
 * Thin fluent wrapper over npm-service's {@link JsonLogger}: one JSON line per event, keyed by
 * {@link JSON_LOGGER_FIELDS}.
 *
 * What it adds over calling the builder directly: every field goes through {@link SecretMasker},
 * null fields are dropped instead of written as {@code "x":null}, and long values (a Jenkins
 * console tail, a result set) are cut at {@link #MAX_FIELD_CHARS} so one node cannot emit a
 * multi-megabyte log line.
 */
public final class JsonEvent {

    public static final int MAX_FIELD_CHARS = 4000;

    private final JsonLogger.JsonLoggerBuilder builder;

    private JsonEvent(MODULE_NAME module, String event) {
        this.builder = JsonLogger.builder()
                .context(JSON_LOGGER_FIELDS.module.name(), module.name())
                .context(JSON_LOGGER_FIELDS.event.name(), event);
    }

    public static JsonEvent of(MODULE_NAME module, String event) {
        return new JsonEvent(module, event);
    }

    public JsonEvent field(JSON_LOGGER_FIELDS field, Object value) {
        if (value == null) return this;
        if (value instanceof Enum<?> e) value = e.name();
        // Mask before truncating, so a cut can never leave half a secret behind unmasked.
        if (value instanceof String s) value = Placeholders.truncate(SecretMasker.maskText(s), MAX_FIELD_CHARS);
        if (value instanceof Map<?, ?> map) value = SecretMasker.maskParameters(map);
        builder.context(field.name(), value);
        return this;
    }

    public JsonEvent fields(Map<JSON_LOGGER_FIELDS, Object> fields) {
        if (fields != null) fields.forEach(this::field);
        return this;
    }

    public JsonEvent exception(Throwable e) {
        builder.exception(e);
        return this;
    }

    public void debug(String message) {
        log("DEBUG", message);
    }

    public void info(String message) {
        log("INFO", message);
    }

    public void warn(String message) {
        log("WARN", message);
    }

    public void error(String message) {
        log("ERROR", message);
    }

    private void log(String level, String message) {
        builder.level(level).message(message).build().log();
    }
}
