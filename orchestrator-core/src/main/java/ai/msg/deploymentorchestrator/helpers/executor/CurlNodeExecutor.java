package ai.msg.deploymentorchestrator.helpers.executor;

import ai.msg.deploymentorchestrator.config.ExecutionConfig;
import ai.msg.deploymentorchestrator.model.enums.NodeType;
import ai.msg.deploymentorchestrator.model.flow.CurlSpec;
import ai.msg.deploymentorchestrator.model.flow.FlowNode;
import ai.msg.deploymentorchestrator.util.CommandLineTokenizer;
import ai.msg.deploymentorchestrator.util.Placeholders;
import lombok.RequiredArgsConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;


/**
 * Runs a curl step: the pasted command line is tokenized and handed to the {@code curl} binary
 * directly, never to a shell.
 *
 * That is deliberate. A flow definition is written by an SRE and executed by the backend process,
 * so if the command went through {@code bash -c} then a curl step would be a remote shell for
 * anyone who can edit a flow — and a mistyped {@code &&} or a {@code $(...)} inside a JSON body
 * would run as code. Tokenizing instead means shell metacharacters stay literal argument text.
 *
 * Two extra headers are appended so the HTTP status is knowable: {@code -w} writes a trailer the
 * executor parses back out, and {@code -s} keeps the progress meter out of the captured body.
 */
@RequiredArgsConstructor
@Component
public class CurlNodeExecutor implements NodeExecutor {

    private static final Logger log = LogManager.getLogger(CurlNodeExecutor.class);

    /** Marker curl writes after the body so the status code can be split back off. */
    private static final String STATUS_MARKER = "\n__ORCHESTRATOR_HTTP_STATUS__:";

    private final ExecutionConfig executionConfig;

    @Override
    public NodeType supportedType() {
        return NodeType.CURL;
    }

    @Override
    public NodeOutcome execute(FlowNode node, NodeExecutionContext context) {
        CurlSpec spec = node.getCurl();
        if (spec == null || spec.getCommand() == null || spec.getCommand().isBlank()) {
            return NodeOutcome.failed(null, null, "Node '" + node.getName() + "' has no curl command", null);
        }

        String command = Placeholders.resolve(spec.getCommand().trim(), context.metadata());
        List<String> argv = CommandLineTokenizer.tokenize(command);
        if (argv.isEmpty()) {
            return NodeOutcome.failed(command, null, "curl command is empty after parsing", null);
        }
        if (!argv.get(0).equals("curl") && !argv.get(0).endsWith("/curl")) {
            // Refusing anything else is what keeps this a curl step rather than a general
            // command runner; the tokenizer alone would happily hand off any binary.
            return NodeOutcome.failed(command, null,
                    "A curl step must start with 'curl' (got '" + argv.get(0) + "')", null);
        }

        List<String> effective = new ArrayList<>(argv);
        effective.add("-s");
        effective.add("-S");
        effective.add("-w");
        effective.add(STATUS_MARKER + "%{http_code}");

        int timeoutSeconds = node.getTimeoutSeconds() > 0
                ? node.getTimeoutSeconds()
                : executionConfig.getCurlTimeoutSeconds();

        String requestedUrl = firstUrl(argv);

        try {
            ProcessBuilder builder = new ProcessBuilder(effective);
            builder.redirectErrorStream(true);
            Process process = builder.start();

            String raw = readOutput(process);
            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return NodeOutcome.failed(command, raw,
                        "curl timed out after " + timeoutSeconds + "s", requestedUrl);
            }

            int exitCode = process.exitValue();
            Split split = split(raw);
            String response = "HTTP status: " + (split.status.isBlank() ? "(unknown)" : split.status)
                    + "\ncurl exit: " + exitCode
                    + "\n\n--- response body ---\n" + split.body;
            response = Placeholders.truncate(response, executionConfig.getMaxResponseChars());

            if (exitCode != 0) {
                return NodeOutcome.failed(command, response,
                        "curl exited " + exitCode + " (transport error, not an HTTP status)", requestedUrl);
            }
            if (spec.isFailOnHttpError() && isHttpError(split.status)) {
                return NodeOutcome.failed(command, response,
                        "HTTP " + split.status + " response", requestedUrl);
            }
            if (spec.getExpectedResponseContains() != null && !spec.getExpectedResponseContains().isBlank()) {
                String expected = Placeholders.resolve(spec.getExpectedResponseContains(), context.metadata());
                if (!split.body.contains(expected)) {
                    return NodeOutcome.failed(command, response,
                            "Response did not contain the expected text: " + expected, requestedUrl);
                }
            }
            return NodeOutcome.ok(command, response, requestedUrl);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return NodeOutcome.failed(command, null, "curl step interrupted", requestedUrl);
        }
        catch (Exception e) {
            log.warn("curl step '{}' failed: {}", node.getName(), e.getMessage());
            return NodeOutcome.failed(command, null, e.getMessage(), requestedUrl);
        }
    }

    private String readOutput(Process process) throws Exception {
        int cap = executionConfig.getMaxResponseChars();
        StringBuilder output = new StringBuilder();
        try (BufferedReader reader =
                     new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            char[] chunk = new char[4096];
            int read;
            // Read to EOF even past the cap, otherwise a chatty endpoint fills the pipe buffer and
            // curl blocks on write forever, which would look like a hung node.
            while ((read = reader.read(chunk)) != -1) {
                if (output.length() < cap * 2) output.append(chunk, 0, read);
            }
        }
        return output.toString();
    }

    private record Split(String body, String status) {
    }

    private Split split(String raw) {
        int marker = raw.lastIndexOf(STATUS_MARKER);
        if (marker < 0) return new Split(raw, "");
        return new Split(raw.substring(0, marker), raw.substring(marker + STATUS_MARKER.length()).trim());
    }

    private boolean isHttpError(String status) {
        try {
            return Integer.parseInt(status) >= 400;
        }
        catch (NumberFormatException e) {
            // No status at all means curl never completed a request; the exit code covers that.
            return false;
        }
    }

    private String firstUrl(List<String> argv) {
        return argv.stream()
                .filter(token -> token.startsWith("http://") || token.startsWith("https://"))
                .findFirst()
                .orElse(null);
    }
}
