package ai.msg.deploymentorchestrator.helpers;

import ai.msg.deploymentorchestrator.model.dto.DynamicChoicesDto;
import ai.msg.deploymentorchestrator.model.dto.JobParameterDto;
import ai.msg.deploymentorchestrator.util.ReactiveChoiceRules;
import ai.msg.deploymentorchestrator.utils.ObjectMapperConfig;
import com.fasterxml.jackson.databind.JsonNode;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * Job parameter definitions bundled with the orchestrator (jenkins/job-params.json), in the same
 * format as the Jenkins seed config, for the jobs whose Active Choices parameters the designer
 * should render as selects.
 *
 * Needed because the Active Choices plugin publishes no choices over the Jenkins REST api: they
 * exist only as Groovy evaluated on the build page. Rather than run that Groovy (here or through
 * the Jenkins script console), the common if / else-if shape is read as data by
 * {@link ReactiveChoiceRules}.
 *
 * A parameter whose choices come from a separate Scriptler file ({@code paramScriptId}) is
 * reproduced only when jenkins/script-sources.json says what that script reads — today, always a
 * GitHub folder listing, e.g. the service files under {ClusterName}-existing. Anything else stays a
 * text box, with a hint saying why.
 */
@Component
public class JobParamCatalogue {

    private static final Logger log = LogManager.getLogger(JobParamCatalogue.class);

    static final String RESOURCE = "jenkins/job-params.json";

    static final String SCRIPT_SOURCES = "jenkins/script-sources.json";

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\w+)}");

    private static final Set<String> MULTI_SELECT_TYPES = Set.of("CHECKBOX", "MULTI_SELECT");

    /** One parameter as declared in the seed config, with its reactive script already parsed. */
    record Param(String name, String paramType, List<String> choices, String defaultValue, String description,
                 boolean multiSelect, List<String> referencedParameters, ReactiveChoiceRules rules,
                 ScriptSource source, String choicesError) {

        boolean isActiveChoice() {
            return paramType.startsWith("activeChoice");
        }
    }

    /**
     * What a Scriptler script lists: the files in {@code path} of GitHub {@code repo}, where
     * {Name} in the path is replaced by that parameter's value.
     */
    record ScriptSource(String repo, String path) {
    }

    private final Map<String, List<Param>> jobs;

    private final GithubContentsClient githubContents;

    /** Marked because the package-private test constructor otherwise leaves Spring with two to choose from. */
    @Autowired
    public JobParamCatalogue(GithubContentsClient githubContents) {
        this(load(), githubContents);
    }

    JobParamCatalogue(Map<String, List<Param>> jobs, GithubContentsClient githubContents) {
        this.jobs = jobs;
        this.githubContents = githubContents;
    }

    public boolean covers(String jobName) {
        return jobName != null && jobs.containsKey(jobName);
    }

    /** The job's parameters as the designer should render them, choices evaluated for the defaults. */
    public List<JobParameterDto> parameters(String jobName) {
        List<Param> params = jobs.getOrDefault(jobName, List.of());
        Map<String, DynamicChoicesDto> evaluated = choices(jobName, Map.of());
        List<JobParameterDto> parameters = new ArrayList<>();
        for (Param param : params) {
            JobParameterDto parameter = JobParameterDto.builder()
                    .name(param.name())
                    .type(jenkinsType(param.paramType()))
                    .choices(param.choices())
                    .defaultValue(param.defaultValue())
                    .description(param.description())
                    .build();
            applyDynamic(parameter, evaluated.get(param.name()));
            parameters.add(parameter);
        }
        return parameters;
    }

    /**
     * Folds the catalogue's Active Choices information into parameters read live from Jenkins, which
     * stay the source of truth for which parameters exist and their plain defaults.
     */
    public List<JobParameterDto> enrich(String jobName, List<JobParameterDto> live) {
        Map<String, DynamicChoicesDto> evaluated = choices(jobName, Map.of());
        for (JobParameterDto parameter : live) {
            applyDynamic(parameter, evaluated.get(parameter.getName()));
        }
        return live;
    }

    /**
     * Choices of every Active Choices parameter of the job for the values picked so far, keyed by
     * parameter name.
     *
     * Parameters are walked in declaration order, the way Jenkins renders the build page, so a
     * plain choice parameter the user has not touched contributes its default (its first choice) to
     * the scripts below it. An unpicked reactive parameter contributes nothing: the designer shows it
     * as unselected, and pretending otherwise would offer downstream choices for a value nobody chose.
     */
    public Map<String, DynamicChoicesDto> choices(String jobName, Map<String, String> picked) {
        Map<String, String> values = new HashMap<>(picked == null ? Map.of() : picked);
        values.values().removeIf(value -> value == null || value.isEmpty());
        Map<String, DynamicChoicesDto> result = new LinkedHashMap<>();
        for (Param param : jobs.getOrDefault(jobName, List.of())) {
            if (!param.isActiveChoice()) {
                if (!values.containsKey(param.name()) && !param.defaultValue().isEmpty()) {
                    values.put(param.name(), param.defaultValue());
                }
                continue;
            }
            result.put(param.name(), evaluate(param, values));
        }
        return result;
    }

    private DynamicChoicesDto evaluate(Param param, Map<String, String> values) {
        List<String> choices = param.choices();
        String error = param.choicesError();
        if (param.rules() != null) {
            choices = param.rules().evaluate(values);
        }
        else if (param.source() != null) {
            ScriptSource source = param.source();
            String path = fillPlaceholders(source.path(), values);
            if (!githubContents.configured()) {
                error = "Its choices are listed from GitHub " + source.repo() + ", but no GitHub token is configured "
                        + "(GITHUB_TOKEN) — " + typeHint(param);
            }
            else if (path == null) {
                // An upstream value is still unpicked: nothing to list yet, same as a rule with no match.
                choices = List.of();
            }
            else {
                try {
                    choices = githubContents.fileNames(source.repo(), path);
                }
                catch (IllegalStateException e) {
                    log.warn("Listing {}/{} for parameter '{}' failed: {}", source.repo(), path, param.name(),
                            e.getMessage());
                    error = "Could not list its choices from GitHub (" + e.getMessage() + ") — " + typeHint(param);
                }
            }
        }
        return DynamicChoicesDto.builder()
                .choices(error == null ? choices : List.of())
                .multiSelect(param.multiSelect())
                .referencedParameters(param.referencedParameters())
                .error(error)
                .build();
    }

    /** @return null when a placeholder's parameter has no value yet */
    static String fillPlaceholders(String template, Map<String, String> values) {
        Matcher placeholder = PLACEHOLDER.matcher(template);
        StringBuilder filled = new StringBuilder();
        while (placeholder.find()) {
            String value = values.get(placeholder.group(1));
            if (value == null || value.isEmpty()) return null;
            placeholder.appendReplacement(filled, Matcher.quoteReplacement(value));
        }
        placeholder.appendTail(filled);
        return filled.toString();
    }

    private static String typeHint(Param param) {
        return param.multiSelect() ? "type the values, comma-separated." : "type the value.";
    }

    private static void applyDynamic(JobParameterDto parameter, DynamicChoicesDto choices) {
        if (choices == null) return;
        parameter.setDynamic(choices.getError() == null);
        parameter.setChoices(choices.getChoices());
        parameter.setMultiSelect(choices.isMultiSelect());
        parameter.setReferencedParameters(choices.getReferencedParameters());
        parameter.setChoicesError(choices.getError());
    }

    private static String jenkinsType(String paramType) {
        return switch (paramType) {
            case "choiceParam" -> "ChoiceParameterDefinition";
            case "booleanParam" -> "BooleanParameterDefinition";
            case "textParam" -> "TextParameterDefinition";
            case "activeChoiceParam" -> "ChoiceParameter";
            case "activeChoiceReactiveParam" -> "CascadeChoiceParameter";
            default -> "StringParameterDefinition";
        };
    }

    private static Map<String, List<Param>> load() {
        try (InputStream jobs = new ClassPathResource(RESOURCE).getInputStream();
             InputStream sources = new ClassPathResource(SCRIPT_SOURCES).getInputStream()) {
            return parse(ObjectMapperConfig.internalMapper().readTree(jobs),
                    scriptSources(ObjectMapperConfig.internalMapper().readTree(sources)));
        }
        catch (IOException e) {
            log.warn("No bundled job parameter catalogue at {}: {}", RESOURCE, e.getMessage());
            return Map.of();
        }
    }

    static Map<String, ScriptSource> scriptSources(JsonNode root) {
        Map<String, ScriptSource> sources = new HashMap<>();
        root.fields().forEachRemaining(entry -> sources.put(entry.getKey(), new ScriptSource(
                entry.getValue().path("repo").asText(""), entry.getValue().path("path").asText(""))));
        return sources;
    }

    static Map<String, List<Param>> parse(JsonNode root, Map<String, ScriptSource> sources) {
        Map<String, List<Param>> jobs = new LinkedHashMap<>();
        for (JsonNode job : root) {
            String jobName = job.path("jobName").asText("");
            if (jobName.isBlank()) continue;
            List<Param> params = new ArrayList<>();
            for (JsonNode node : job.path("jobParams")) {
                params.add(param(jobName, node, sources));
            }
            jobs.put(jobName, params);
        }
        log.info("Job parameter catalogue: {} job(s) with bundled definitions", jobs.size());
        return jobs;
    }

    private static Param param(String jobName, JsonNode node, Map<String, ScriptSource> sources) {
        String name = node.path("paramDisplayName").asText("");
        String paramType = node.path("paramType").asText("stringParam");
        String description = node.path("paramDescription").asText("");

        // paramName is overloaded by the seed format: the choice list for a choice parameter, the
        // default value for a string/text one.
        JsonNode paramName = node.path("paramName");
        List<String> choices = new ArrayList<>();
        String defaultValue = "";
        if (paramName.isArray()) {
            paramName.forEach(choice -> choices.add(choice.asText()));
            if (!choices.isEmpty()) defaultValue = choices.get(0);
        }
        else if (!paramName.isMissingNode() && !paramName.isNull()) {
            defaultValue = paramName.asText();
        }

        List<String> referenced = new ArrayList<>();
        for (String reference : node.path("paramReferencedParameter").asText("").split(",")) {
            if (!reference.isBlank()) referenced.add(reference.strip());
        }

        boolean multiSelect = MULTI_SELECT_TYPES.contains(node.path("paramChoiceType").asText("SINGLE_SELECT"));
        ReactiveChoiceRules rules = null;
        ScriptSource source = null;
        String choicesError = null;
        if (paramType.startsWith("activeChoice")) {
            String script = node.path("paramGroovyScript").asText("");
            String scriptId = node.path("paramScriptId").asText("");
            if (!script.isBlank()) {
                try {
                    rules = ReactiveChoiceRules.parse(script);
                }
                catch (IllegalArgumentException e) {
                    log.warn("Job '{}' parameter '{}': {} — it will be a text box", jobName, name, e.getMessage());
                    choicesError = "Its Groovy script is not a simple if / else-if list, so the choices cannot "
                            + "be shown here — type the value.";
                }
            }
            else if (sources.containsKey(scriptId)) {
                source = sources.get(scriptId);
            }
            else if (!scriptId.isBlank()) {
                choicesError = "Its choices come from " + scriptId + " on Jenkins, which the orchestrator does "
                        + "not run — type the value" + (multiSelect ? "s, comma-separated." : ".");
            }
            else {
                choicesError = "No choice script is defined — type the value.";
            }
        }

        return new Param(name, paramType, choices, defaultValue, description, multiSelect, referenced, rules,
                source, choicesError);
    }
}
