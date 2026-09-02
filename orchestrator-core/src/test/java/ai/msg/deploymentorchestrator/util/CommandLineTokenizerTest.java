package ai.msg.deploymentorchestrator.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;


/**
 * The tokenizer is the only thing standing between a pasted curl command and a shell, so its
 * behaviour on hostile and merely awkward input is worth pinning down precisely.
 */
class CommandLineTokenizerTest {

    @Test
    void splitsOnWhitespaceAndCollapsesRuns() {
        assertEquals(List.of("curl", "-s", "https://host/api"),
                CommandLineTokenizer.tokenize("curl   -s\t https://host/api"));
    }

    @Test
    void keepsQuotedArgumentsWhole() {
        assertEquals(List.of("curl", "-H", "Content-Type: application/json", "https://host"),
                CommandLineTokenizer.tokenize("curl -H 'Content-Type: application/json' https://host"));
    }

    @Test
    void keepsAJsonBodyIntact() {
        assertEquals(List.of("curl", "-d", "{\"name\":\"a b\",\"n\":1}"),
                CommandLineTokenizer.tokenize("curl -d '{\"name\":\"a b\",\"n\":1}'"));
    }

    @Test
    void shellMetacharactersBecomeOrdinaryArgumentText() {
        // This is the whole point: none of these can start a second process, because the tokens go
        // to ProcessBuilder and never to a shell.
        assertEquals(List.of("curl", "https://host", ";", "rm", "-rf", "/"),
                CommandLineTokenizer.tokenize("curl https://host ; rm -rf /"));
        assertEquals(List.of("curl", "$(whoami)"), CommandLineTokenizer.tokenize("curl $(whoami)"));
        assertEquals(List.of("curl", "a&&b"), CommandLineTokenizer.tokenize("curl a&&b"));
    }

    @Test
    void handlesTheLineContinuationsPeopleActuallyPaste() {
        assertEquals(List.of("curl", "-X", "POST", "https://host"),
                CommandLineTokenizer.tokenize("curl -X POST \\\n  https://host"));
    }

    @Test
    void backslashEscapesInsideDoubleQuotesButNotSingle() {
        assertEquals(List.of("a\"b"), CommandLineTokenizer.tokenize("\"a\\\"b\""));
        assertEquals(List.of("a\\b"), CommandLineTokenizer.tokenize("'a\\b'"));
    }

    @Test
    void anEmptyQuotedStringIsStillAnArgument() {
        // curl -d '' has to pass one empty argument, not drop it — dropping it changes a POST with
        // an empty body into a GET.
        assertEquals(List.of("curl", "-d", ""), CommandLineTokenizer.tokenize("curl -d ''"));
    }

    @Test
    void emptyAndNullInputProduceNoTokens() {
        assertEquals(List.of(), CommandLineTokenizer.tokenize(""));
        assertEquals(List.of(), CommandLineTokenizer.tokenize("   "));
        assertEquals(List.of(), CommandLineTokenizer.tokenize(null));
    }
}
