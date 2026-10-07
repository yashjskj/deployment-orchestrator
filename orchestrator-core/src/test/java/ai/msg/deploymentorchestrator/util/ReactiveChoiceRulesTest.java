package ai.msg.deploymentorchestrator.util;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;


class ReactiveChoiceRulesTest {

    private static final String REGION_SCRIPT = "if ( CLOUD == 'AWS') { \n    return ['us-east-1', 'us-west-2'] \n}"
            + " else if ( CLOUD == 'AZURE' ) { \n    return ['us-east-1'] \n}";

    @Test
    void picksTheBranchWhoseConditionHolds() {
        ReactiveChoiceRules rules = ReactiveChoiceRules.parse(REGION_SCRIPT);
        assertEquals(List.of("us-east-1", "us-west-2"), rules.evaluate(Map.of("CLOUD", "AWS")));
        assertEquals(List.of("us-east-1"), rules.evaluate(Map.of("CLOUD", "AZURE")));
    }

    @Test
    void noMatchingBranchOffersNothing() {
        // Groovy returns null there, which Active Choices renders as an empty list.
        assertEquals(List.of(), ReactiveChoiceRules.parse(REGION_SCRIPT).evaluate(Map.of()));
    }

    @Test
    void everyAndedConditionMustHold() {
        ReactiveChoiceRules rules = ReactiveChoiceRules.parse(
                "if (CLOUD == 'AWS' && REGION == \"us-east-1\") { return ['qa', 'usprod'] }");
        assertEquals(List.of("qa", "usprod"), rules.evaluate(Map.of("CLOUD", "AWS", "REGION", "us-east-1")));
        assertEquals(List.of(), rules.evaluate(Map.of("CLOUD", "AWS", "REGION", "us-west-2")));
    }

    @Test
    void acceptsAnElseCatchAllAndABareReturn() {
        ReactiveChoiceRules withElse = ReactiveChoiceRules.parse(
                "if (A == 'x') { return ['1'] } else { return ['2']; }");
        assertEquals(List.of("2"), withElse.evaluate(Map.of("A", "y")));
        assertEquals(List.of("a", "b"), ReactiveChoiceRules.parse("return ['a', \"b\"]").evaluate(Map.of()));
    }

    @Test
    void rejectsAnythingThatWouldNeedExecuting() {
        assertThrows(IllegalArgumentException.class,
                () -> ReactiveChoiceRules.parse("return 'ls'.execute().text.readLines()"));
        assertThrows(IllegalArgumentException.class,
                () -> ReactiveChoiceRules.parse("if (A != 'x') { return ['1'] }"));
        assertThrows(IllegalArgumentException.class,
                () -> ReactiveChoiceRules.parse("if (A == 'x') { return [B] }"));
        assertThrows(IllegalArgumentException.class,
                () -> ReactiveChoiceRules.parse("if (A == 'x') { return ['1'] } println 'hi'"));
    }
}
