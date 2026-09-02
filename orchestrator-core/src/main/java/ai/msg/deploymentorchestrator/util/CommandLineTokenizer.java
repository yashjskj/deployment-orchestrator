package ai.msg.deploymentorchestrator.util;

import java.util.ArrayList;
import java.util.List;


/**
 * Splits a pasted command line into argv the way a shell would — honouring single quotes, double
 * quotes and backslash escapes — without involving a shell.
 *
 * That distinction is the point. The tokens go straight to {@code ProcessBuilder}, so a pasted
 * command containing {@code ; rm -rf /} or {@code $(...)} ends up as literal arguments to curl
 * instead of being interpreted. A curl step is meant to make an HTTP call, not to be a shell.
 */
public final class CommandLineTokenizer {

    private CommandLineTokenizer() {
    }

    public static List<String> tokenize(String commandLine) {
        List<String> tokens = new ArrayList<>();
        if (commandLine == null) return tokens;

        StringBuilder current = new StringBuilder();
        boolean inToken = false;
        char quote = 0;

        for (int i = 0; i < commandLine.length(); i++) {
            char c = commandLine.charAt(i);

            if (quote != 0) {
                // Inside double quotes a backslash escapes the next character; inside single
                // quotes it does not, matching POSIX shell quoting.
                if (c == '\\' && quote == '"' && i + 1 < commandLine.length()) {
                    i = appendEscaped(commandLine, i, current);
                }
                else if (c == quote) {
                    quote = 0;
                }
                else {
                    current.append(c);
                }
                continue;
            }

            switch (c) {
                case '\'', '"' -> {
                    quote = c;
                    // An empty quoted string is still a token: curl -d '' must pass one argument.
                    inToken = true;
                }
                case '\\' -> {
                    if (i + 1 < commandLine.length()) {
                        int before = current.length();
                        i = appendEscaped(commandLine, i, current);
                        // A backslash-newline continuation appends nothing, and must not start a
                        // token either — otherwise a pasted multi-line curl command gains a stray
                        // whitespace argument between the lines.
                        if (current.length() > before) inToken = true;
                    }
                }
                case ' ', '\t', '\n', '\r' -> {
                    if (inToken) {
                        tokens.add(current.toString());
                        current.setLength(0);
                        inToken = false;
                    }
                }
                default -> {
                    current.append(c);
                    inToken = true;
                }
            }
        }

        if (inToken) tokens.add(current.toString());
        return tokens;
    }

    /**
     * Consumes the character a backslash escapes.
     *
     * A backslash-newline is a line continuation: it contributes nothing at all, which is what
     * makes the multi-line curl commands people paste out of a terminal tokenize the same way the
     * terminal would.
     *
     * @return the index of the last character consumed
     */
    private static int appendEscaped(String commandLine, int backslashIndex, StringBuilder current) {
        int next = backslashIndex + 1;
        char escaped = commandLine.charAt(next);
        if (escaped == '\n') return next;
        if (escaped == '\r') {
            // Windows line endings: swallow the \n of a \r\n pair too.
            if (next + 1 < commandLine.length() && commandLine.charAt(next + 1) == '\n') return next + 1;
            return next;
        }
        current.append(escaped);
        return next;
    }
}
