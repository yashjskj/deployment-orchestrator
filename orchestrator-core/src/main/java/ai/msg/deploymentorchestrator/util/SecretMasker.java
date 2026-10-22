package ai.msg.deploymentorchestrator.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;


/**
 * Masks secrets before they reach the log stream. Applied by {@link JsonEvent} to every field, so
 * a new call site cannot forget it. Only logs are masked — the execution record keeps what was
 * actually sent.
 *
 * Three rules, from most to least certain:
 * <ul>
 *   <li>a parameter whose <i>name</i> looks sensitive (password, token, secret, api key …) is
 *       masked whole;</li>
 *   <li>a parameter whose <i>value</i> is JSON keeps its keys and loses every value. This is the
 *       rule that matters in practice: config-manager's JSON_STRING is the payload written to
 *       AWS Secrets Manager, and its keys are arbitrary ({@code pin}, {@code company}), so no
 *       key-name list could catch them. The keys stay visible so the log still shows what was set;</li>
 *   <li>free text (curl commands, Jenkins error bodies, responses) is scrubbed of auth headers,
 *       {@code curl -u user:pass}, and {@code name=value} / {@code "name":"value"} pairs whose
 *       name looks sensitive.</li>
 * </ul>
 */
public final class SecretMasker {

    public static final String MASK = "****";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String SENSITIVE =
            "[\\w.-]*(?:pass(?:word|wd|phrase)?|pwd|secret|token|api[_-]?key|apikey|credential|"
                    + "private[_-]?key|access[_-]?key|auth|cookie|session|signature|bearer)[\\w.-]*";

    private static final Pattern SENSITIVE_NAME = Pattern.compile("(?i)" + SENSITIVE);

    /**
     * Names that only <i>refer to</i> a secret — SECRET_NAME, TOKEN_ARN, SECRET_VERSION — and are
     * exactly what you want to see when reading a log. {@code _ID} is deliberately not here: a
     * session id is itself a credential.
     */
    private static final Pattern REFERENCE_NAME = Pattern.compile("(?i).*[_.-]?(name|arn|version|path)");

    private static final Pattern AUTH_HEADER = Pattern.compile(
            "(?i)\\b(authorization|proxy-authorization|x-api-key|x-auth-token|cookie|set-cookie)(\\s*:\\s*)[^'\"\\r\\n]+");

    private static final Pattern CURL_USER = Pattern.compile(
            "(?<![\\w-])(-u|--user)(\\s+['\"]?)([^:\\s'\"]+):([^\\s'\"]+)");

    private static final Pattern JSON_PAIR = Pattern.compile(
            "(?i)(\"" + SENSITIVE + "\"\\s*:\\s*)\"(?:[^\"\\\\]|\\\\.)*\"");

    private static final Pattern KEY_VALUE = Pattern.compile(
            "(?i)(?<![\\w.-])(" + SENSITIVE + ")(\\s*[=:]\\s*)(?!" + Pattern.quote(MASK) + ")[^\\s&,;'\"]+");

    private SecretMasker() {
    }

    public static boolean isSensitiveName(String name) {
        return name != null && SENSITIVE_NAME.matcher(name).matches() && !REFERENCE_NAME.matcher(name).matches();
    }

    /** Build parameters as they should appear in a log line. */
    public static Map<String, Object> maskParameters(Map<?, ?> parameters) {
        Map<String, Object> masked = new LinkedHashMap<>();
        parameters.forEach((key, value) -> {
            String name = String.valueOf(key);
            if (value == null) masked.put(name, null);
            else if (isSensitiveName(name)) masked.put(name, MASK);
            else masked.put(name, value instanceof String s ? maskValue(s) : value);
        });
        return masked;
    }

    /** One parameter value: JSON keeps its shape and loses its values; anything else is text-scrubbed. */
    public static String maskValue(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            try {
                JsonNode json = MAPPER.readTree(trimmed);
                if (json != null && json.isContainerNode()) return MAPPER.writeValueAsString(maskJson(json));
            }
            catch (Exception e) {
                // Not JSON after all (or truncated) — fall through to the text rules.
            }
        }
        return maskText(value);
    }

    public static String maskText(String text) {
        if (text == null || text.isEmpty()) return text;
        String out = AUTH_HEADER.matcher(text).replaceAll("$1$2" + MASK);
        out = CURL_USER.matcher(out).replaceAll("$1$2$3:" + MASK);
        out = JSON_PAIR.matcher(out).replaceAll("$1\"" + MASK + "\"");
        return KEY_VALUE.matcher(out).replaceAll("$1$2" + MASK);
    }

    private static JsonNode maskJson(JsonNode node) {
        if (node instanceof ObjectNode object) {
            for (Map.Entry<String, JsonNode> field : object.properties()) field.setValue(maskJson(field.getValue()));
            return object;
        }
        if (node instanceof ArrayNode array) {
            for (int i = 0; i < array.size(); i++) array.set(i, maskJson(array.get(i)));
            return array;
        }
        return node.isNull() ? node : TextNode.valueOf(MASK);
    }
}
