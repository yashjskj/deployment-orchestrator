package ai.msg.deploymentorchestrator.util;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Substitutes {@code ${key}} references from an execution's metadata into build parameters, curl
 * commands and SQL, so one flow can be reused across releases: put {@code ${RELEASE_TAG}} in the
 * definition and supply the value when triggering.
 *
 * An unknown key is left untouched rather than replaced with an empty string — silently blanking
 * a parameter is a far worse failure than a visibly unresolved placeholder.
 */
public final class Placeholders {

    private static final Pattern REF = Pattern.compile("\\$\\{([A-Za-z0-9_.\\-]+)}");

    private Placeholders() {
    }

    public static String resolve(String template, Map<String, String> values) {
        if (template == null || template.isEmpty() || values == null || values.isEmpty()) return template;

        Matcher matcher = REF.matcher(template);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String replacement = values.get(matcher.group(1));
            matcher.appendReplacement(out,
                    Matcher.quoteReplacement(replacement == null ? matcher.group(0) : replacement));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /** Truncates a captured response so one chatty node cannot fill the row (and the UI). */
    public static String truncate(String text, int maxChars) {
        if (text == null) return null;
        if (text.length() <= maxChars) return text;
        return text.substring(0, maxChars) + "\n… truncated at " + maxChars + " characters";
    }
}
