package ai.msg.deploymentorchestrator.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * The choices an Active Choices reactive parameter offers, read out of its Groovy script as data.
 *
 * The scripts in the Jenkins job definitions are almost all one shape — an if / else-if chain of
 * {@code NAME == 'value'} conditions joined by {@code &&}, each branch returning a literal list —
 * so they are parsed into rules and evaluated here rather than executed. Nothing is ever run: a
 * script outside that shape is rejected by {@link #parse} and the designer falls back to a text box.
 *
 * Accepted:
 * <pre>
 * if (CLOUD == 'AWS' &amp;&amp; REGION == 'us-east-1') { return ['a', 'b'] }
 * else if (CLOUD == 'AZURE') { return ['c'] }
 * else { return ['d'] }          // optional catch-all
 * return ['e']                   // or a bare list on its own
 * </pre>
 */
public final class ReactiveChoiceRules {

    /** One branch: every condition must hold for {@code choices} to apply. Empty conditions = else. */
    public record Rule(Map<String, String> conditions, List<String> choices) {
    }

    private static final Pattern IF_BRANCH = Pattern.compile(
            "if\\s*\\(([^)]*)\\)\\s*\\{\\s*return\\s*\\[([^\\]]*)]\\s*;?\\s*}\\s*");

    private static final Pattern ELSE_BRANCH = Pattern.compile(
            "\\{\\s*return\\s*\\[([^\\]]*)]\\s*;?\\s*}\\s*");

    private static final Pattern BARE_RETURN = Pattern.compile("return\\s*\\[([^\\]]*)]\\s*;?\\s*");

    private static final Pattern ELSE = Pattern.compile("else\\s*");

    private static final Pattern CONDITION = Pattern.compile("\\s*(\\w+)\\s*==\\s*(?:'([^']*)'|\"([^\"]*)\")\\s*");

    private static final Pattern ITEM = Pattern.compile("\\s*(?:'([^']*)'|\"([^\"]*)\")\\s*");

    private final List<Rule> rules;

    private ReactiveChoiceRules(List<Rule> rules) {
        this.rules = List.copyOf(rules);
    }

    public List<Rule> rules() {
        return rules;
    }

    /**
     * @throws IllegalArgumentException when the script is not the if / else-if shape above
     */
    public static ReactiveChoiceRules parse(String script) {
        if (script == null || script.isBlank()) throw new IllegalArgumentException("script is empty");
        String source = script.strip();
        Matcher bare = BARE_RETURN.matcher(source);
        if (bare.matches()) return new ReactiveChoiceRules(List.of(new Rule(Map.of(), items(bare.group(1)))));

        List<Rule> rules = new ArrayList<>();
        int position = 0;
        while (position < source.length()) {
            if (!rules.isEmpty()) {
                Matcher elseKeyword = ELSE.matcher(source).region(position, source.length());
                if (!elseKeyword.lookingAt()) throw unsupported(source, position);
                position = elseKeyword.end();
            }

            Matcher branch = IF_BRANCH.matcher(source).region(position, source.length());
            if (branch.lookingAt()) {
                rules.add(new Rule(conditions(branch.group(1)), items(branch.group(2))));
                position = branch.end();
                continue;
            }

            Matcher catchAll = ELSE_BRANCH.matcher(source).region(position, source.length());
            if (!rules.isEmpty() && catchAll.lookingAt() && catchAll.end() == source.length()) {
                rules.add(new Rule(Map.of(), items(catchAll.group(1))));
                position = catchAll.end();
                continue;
            }
            throw unsupported(source, position);
        }
        return new ReactiveChoiceRules(rules);
    }

    /** The first branch whose conditions all hold, as Groovy would pick it; empty when none does. */
    public List<String> evaluate(Map<String, String> values) {
        for (Rule rule : rules) {
            boolean matches = rule.conditions().entrySet().stream()
                    .allMatch(condition -> Objects.equals(values.get(condition.getKey()), condition.getValue()));
            if (matches) return rule.choices();
        }
        return List.of();
    }

    private static Map<String, String> conditions(String expression) {
        Map<String, String> conditions = new LinkedHashMap<>();
        for (String part : expression.split("&&")) {
            Matcher condition = CONDITION.matcher(part);
            if (!condition.matches()) {
                throw new IllegalArgumentException("unsupported condition '" + part.strip()
                        + "' — only NAME == 'value' joined by && is understood");
            }
            String value = condition.group(2) != null ? condition.group(2) : condition.group(3);
            conditions.put(condition.group(1), value);
        }
        return conditions;
    }

    private static List<String> items(String list) {
        List<String> items = new ArrayList<>();
        if (list.isBlank()) return items;
        for (String part : list.split(",")) {
            Matcher item = ITEM.matcher(part);
            if (!item.matches()) {
                throw new IllegalArgumentException("unsupported list item '" + part.strip()
                        + "' — only quoted string literals are understood");
            }
            items.add(item.group(1) != null ? item.group(1) : item.group(2));
        }
        return items;
    }

    private static IllegalArgumentException unsupported(String source, int position) {
        String near = source.substring(position, Math.min(source.length(), position + 40)).replaceAll("\\s+", " ");
        return new IllegalArgumentException("unsupported script near '" + near + "'");
    }
}
