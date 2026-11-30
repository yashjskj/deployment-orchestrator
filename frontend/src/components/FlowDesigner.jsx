import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { api } from "../api.js";
import { Banner, Btn, Card, Field, Input, Mono, Pill, SectionTitle, Select, Spinner } from "./Shared.jsx";
import NodeEditor from "./NodeEditor.jsx";
import {
  STAGES,
  blankGroup,
  blankNode,
  countNodes,
  emptyDefinition,
  formatTime,
  isPlaceholderGroupName,
  pruneDefinition,
  pruneNode,
} from "../model.js";
import { useAutoName } from "../autoName.js";

const PROD_ENVIRONMENTS = ["SGPROD", "EUPROD", "USPROD"];
const OPTIONAL_ENVIRONMENTS = ["QA", "QA-BETA", "USDR"];
const ENVIRONMENT_PARAMETER = /^env(?:ironment)?$/i;
const USPROD_EXCLUDED_JOBS = new Set([
  "msgai-chat-widget-deploy-pipeline-kubernetes",
  "zendesk-social-deploy-pipeline",
  "workflow-builder-deploy-pipeline",
]);
function deploymentPhase(jobName) {
  const job = (jobName || "").split("/").at(-1).toLowerCase();
  const phases = [
    ["ds-gateway-", "ds-model-training-llm-", "ds-model-serving-llm-"],
    ["msgai-ds-sense-", "msgai-ds-core-"],
    ["netomi-ds-datamanager-", "netomi-ds-knowledge-", "netomi-ds-optimize-", "ds-crawler-", "ds-gpu-inference-"],
    ["dm-mcp-", "agent-tools-", "test-suite-", "observation-tools-", "ais-settings-", "bot-operation-service-", "voice-channel-", "integration-builder-", "deep-agent-"],
    ["netomi-async-"],
    ["msgai-data-manager-"],
    ["passport-service-", "analytics-ui-"],
    ["msgai-aistudio-"],
    ["heimdall-frontend-"],
    ["heimdall-worker-", "heimdall-worker-staging-", "heimdall-master-"],
  ];
  const phase = phases.findIndex((prefixes) => prefixes.some((prefix) => job.startsWith(prefix)));
  if (phase >= 0) return phase + 1;
  if (job.includes("analytics")) return 12;
  return 11;
}

function phaseGroupName(cmr, phase) {
  return `${cmr} Jenkins builds — Phase ${phase}${phase === 11 ? " — Other" : ""}`;
}

function isCmrBuildGroup(name) {
  return /^CMR-\d+ Jenkins builds(?: — Phase \d+(?: — Other)?| — Other)?$/i.test(name || "");
}

function environmentAliases(environment) {
  const key = environment?.toUpperCase();
  const region = { SGPROD: "sg", EUPROD: "eu", USPROD: "us" }[key];
  const extra = {
    QA: ["qa"],
    "QA-BETA": ["qa-beta", "qbeta", "beta-qa"],
    USDR: ["usdr", "prod-usdr", "us-dr", "prod-us-dr"],
  }[key] || [];
  return new Set([environment, region, region && `prod-${region}`, region && `${region}-prod`, ...extra]
    .filter(Boolean).map((value) => value.toLowerCase().replace(/[^a-z0-9]/g, "")));
}

function isUsprodExcludedJob(jobName) {
  const leaf = (jobName || "").split("/").at(-1).toLowerCase();
  return USPROD_EXCLUDED_JOBS.has(leaf);
}

function applyPipelineDefaults(parameters, definitions, jobName) {
  const next = { ...(parameters || {}) };
  if (/datamanager|data-manager/i.test(jobName || "")) {
    const branchNames = new Set([
      ...(definitions || []).filter((parameter) => /branch/i.test(parameter.name || "")).map((parameter) => parameter.name),
      ...Object.keys(next).filter((name) => /branch/i.test(name)),
    ]);
    // Some Jenkins versions do not expose this job's Branch input in parameter metadata. Preserve
    // the CMR's requested default anyway; if absent at Jenkins it remains visible as an orphan.
    if (!branchNames.size) branchNames.add("Branch");
    branchNames.forEach((name) => { next[name] = "master"; });
  }
  return next;
}

function valueForJenkinsEnvironment(parameter, environment) {
  if (!environment) return null;
  const choices = parameter?.choices || [];
  if (!choices.length) {
    return {
      SGPROD: "prod-sg",
      EUPROD: "prod-eu",
      USPROD: "prod-us",
      QA: "qa",
      "QA-BETA": "qa-beta",
      USDR: "prod-usdr",
    }[environment.toUpperCase()] || environment;
  }
  const aliases = environmentAliases(environment);
  return choices.find((choice) => aliases.has(String(choice).toLowerCase().replace(/[^a-z0-9]/g, ""))) || null;
}

function applyEnvironmentToParameters(original, definitions, environment) {
  const parameters = { ...(original || {}) };
  const definitionsByName = new Map((definitions || []).map((parameter) => [parameter.name.toLowerCase(), parameter]));
  const names = new Set([
    ...(definitions || []).filter((parameter) => ENVIRONMENT_PARAMETER.test(parameter.name || "")).map((parameter) => parameter.name),
    ...Object.keys(parameters).filter((name) => ENVIRONMENT_PARAMETER.test(name)),
  ]);
  for (const name of names) {
    const value = valueForJenkinsEnvironment(definitionsByName.get(name.toLowerCase()), environment);
    if (value !== null) parameters[name] = value;
  }
  return parameters;
}

/**
 * The flow designer: three stages, each an ordered list of groups, each group a set of nodes that
 * run either in parallel or one after another.
 *
 * Groups are the whole parallel/sequential model, and it is deliberately this rather than a
 * free-form DAG: an ordered list of batches covers what releases actually need ("these three
 * services together, then the smoke test"), is unambiguous to execute, and is legible at a glance
 * — none of which is true of an arbitrary graph with hand-drawn edges.
 */
export default function FlowDesigner({ flowId, user, onNavigate }) {
  const canEdit = user.role === "SRE" || user.role === "RELEASE_MANAGER";

  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  const [flow, setFlow] = useState(null);
  const [definition, setDefinition] = useState(emptyDefinition());

  const [jenkinsJobs, setJenkinsJobs] = useState([]);
  const [jobParams, setJobParams] = useState({});
  const [dbEngines, setDbEngines] = useState(null);
  const [versions, setVersions] = useState([]);
  const [showVersions, setShowVersions] = useState(false);
  const [cmrNumber, setCmrNumber] = useState("");
  const [loadingCmr, setLoadingCmr] = useState(false);
  const [applyingEnvironment, setApplyingEnvironment] = useState(false);
  const usprodExcludedCmrNodes = useRef(new Map());

  const isNew = flowId == null;

  useEffect(() => {
    let cancelled = false;
    setLoading(true);

    // Jenkins can be unreachable from the local Docker network. Keep its job-list request in the
    // background so a Jenkins timeout never blocks the designer itself from opening.
    api.jenkinsJobs({ quiet: true })
      .then((jobs) => !cancelled && setJenkinsJobs(jobs || []))
      .catch(() => {});

    const loads = [api.dbEngines().catch(() => null)];
    if (!isNew) loads.push(api.flow(flowId));

    Promise.all(loads)
      .then(([engines, loadedFlow]) => {
        if (cancelled) return;
        setDbEngines(engines);
        if (loadedFlow) {
          setFlow(loadedFlow);
          setDefinition(normalize(loadedFlow.definition));
        } else {
          setFlow({ name: "", description: "", environment: "", status: "DRAFT", version: 0 });
          setDefinition(emptyDefinition());
        }
      })
      .catch((e) => !cancelled && setError(e.message))
      .finally(() => !cancelled && setLoading(false));

    return () => {
      cancelled = true;
    };
  }, [flowId, isNew]);

  /** Fetched once per job and cached: the editor asks on every render of a Jenkins node. */
  const loadJobParams = useCallback(
    (jobName) => {
      if (!jobName) return;
      setJobParams((current) => {
        if (jobName in current) return current;
        api
          .jobParameters(jobName)
          .then((params) => setJobParams((next) => ({ ...next, [jobName]: params || [] })))
          .catch(() => setJobParams((next) => ({ ...next, [jobName]: [] })));
        // undefined marks "in flight" so the editor can say so, and stops a second request.
        return { ...current, [jobName]: undefined };
      });
    },
    [],
  );

  const refreshJobs = async () => {
    try {
      setJenkinsJobs(await api.refreshJenkinsJobs());
      setJobParams({});
      setNotice("Job list refreshed from Jenkins");
    } catch (e) {
      setError(e.message);
    }
  };

  const changeEnvironment = async (environment) => {
    setFlow((current) => ({ ...current, environment }));
    if (!environment) return;

    setApplyingEnvironment(true);
    try {
      const nodes = definition.stages.flatMap((stage) =>
        (stage.groups || []).flatMap((group) => group.nodes || []),
      );
      const allNodes = [];
      const collect = (node) => {
        if (!node) return;
        allNodes.push(node);
        collect(node.rollback);
      };
      nodes.forEach(collect);
      const jobs = [...new Set(allNodes.filter((node) => node.type === "JENKINS_JOB")
        .map((node) => node.jenkins?.jobName).filter(Boolean))];
      const definitions = {};
      await Promise.all(jobs.map(async (job) => {
        try {
          definitions[job] = await api.jobParameters(job);
        } catch {
          definitions[job] = jobParams[job] || [];
        }
      }));
      setJobParams((current) => ({ ...current, ...definitions }));

      let updated = 0;
      const updateNode = (node) => {
        let next = node;
        if (node.type === "JENKINS_JOB" && node.jenkins?.jobName) {
          const environmentParameters = applyEnvironmentToParameters(
            node.jenkins.parameters,
            definitions[node.jenkins.jobName] || [],
            environment,
          );
          const parameters = applyPipelineDefaults(environmentParameters, definitions[node.jenkins.jobName] || [], node.jenkins.jobName);
          if (JSON.stringify(parameters) !== JSON.stringify(node.jenkins.parameters || {})) {
            updated += 1;
            next = { ...node, jenkins: { ...node.jenkins, parameters } };
          }
        }
        if (next.rollback) next = { ...next, rollback: updateNode(next.rollback) };
        return next;
      };
      let updatedStages = definition.stages.map((stage) => ({
          ...stage,
          groups: (stage.groups || []).map((group) => ({
            ...group,
            nodes: (group.nodes || []).map(updateNode),
          })),
        }));
      if (environment.toUpperCase() === "USPROD") {
        updatedStages = updatedStages.map((stage) => stage.stage !== "DEPLOYMENT" ? stage : {
          ...stage,
          groups: (stage.groups || []).flatMap((group) => {
            if (!isCmrBuildGroup(group.name || "")) return [group];
            const excluded = (group.nodes || []).filter((node) => isUsprodExcludedJob(node.jenkins?.jobName));
            if (excluded.length) {
              const cached = usprodExcludedCmrNodes.current.get(group.id) || { group, nodes: [] };
              const cachedIds = new Set(cached.nodes.map((node) => node.id));
              cached.nodes.push(...excluded.filter((node) => !cachedIds.has(node.id)));
              usprodExcludedCmrNodes.current.set(group.id, cached);
            }
            const nodes = (group.nodes || []).filter((node) => !isUsprodExcludedJob(node.jenkins?.jobName));
            return nodes.length ? [{ ...group, nodes }] : [];
          }),
        });
      } else if (usprodExcludedCmrNodes.current.size) {
        const cachedGroups = [...usprodExcludedCmrNodes.current.values()];
        updatedStages = updatedStages.map((stage) => {
          if (stage.stage !== "DEPLOYMENT") return stage;
          const groups = [...(stage.groups || [])];
          for (const cached of cachedGroups) {
            const index = groups.findIndex((group) => group.id === cached.group.id);
            if (index >= 0) {
              const present = new Set((groups[index].nodes || []).map((node) => node.id));
              groups[index] = { ...groups[index], nodes: [...(groups[index].nodes || []), ...cached.nodes.filter((node) => !present.has(node.id))] };
            } else {
              groups.push({ ...cached.group, nodes: cached.nodes });
            }
          }
          return { ...stage, groups };
        });
        usprodExcludedCmrNodes.current.clear();
      }
      setDefinition((current) => ({ ...current, stages: updatedStages }));
      setNotice(`${environment} selected for the flow and applied to ${updated} Jenkins job(s). Save changes to keep it.`);
    } finally {
      setApplyingEnvironment(false);
    }
  };

  const loadCmrBuilds = async () => {
    setError("");
    setNotice("");
    setLoadingCmr(true);
    try {
      const builds = await api.cmrBuilds(cmrNumber.trim());
      const normalizeJob = (name) => (name || "").replace(/^\/+|\/+$/g, "").toLowerCase();
      const normalizedCmr = /^CMR-/i.test(cmrNumber.trim())
        ? cmrNumber.trim().toUpperCase()
        : `CMR-${cmrNumber.trim()}`;
      const allBuilds = [...new Map(builds.map((build) => [normalizeJob(build.jobName), build])).values()];
      const excludedBuilds = flow.environment?.toUpperCase() === "USPROD"
        ? allBuilds.filter((build) => isUsprodExcludedJob(build.jobName))
        : [];
      const uniqueBuilds = allBuilds.filter((build) => !excludedBuilds.includes(build));
      const nodes = definition.stages.flatMap((stage) =>
        (stage.groups || []).flatMap((group) => group.nodes || []),
      );
      const allNodes = [];
      const collect = (node) => {
        if (!node) return;
        allNodes.push(node);
        collect(node.rollback);
      };
      nodes.forEach(collect);
      const uniqueJobs = [...new Set(allNodes.filter((node) => node.type === "JENKINS_JOB")
        .map((node) => node.jenkins?.jobName).filter(Boolean)
        .concat(uniqueBuilds.map((build) => build.jobName)))];
      const fetchedParams = {};
      await Promise.all(uniqueJobs.map(async (job) => {
        try {
          // Refresh instead of trusting a cached empty list from before the Jenkins token was added.
          fetchedParams[job] = await api.jobParameters(job);
          setJobParams((current) => ({ ...current, [job]: fetchedParams[job] || [] }));
        } catch {
          fetchedParams[job] = [];
        }
      }));

      const byName = new Map(uniqueBuilds.map((build) => [normalizeJob(build.jobName), build]));
      const byLeaf = new Map();
      for (const build of uniqueBuilds) {
        const leaf = normalizeJob(build.jobName.split("/").at(-1));
        byLeaf.set(leaf, [...(byLeaf.get(leaf) || []), build]);
      }
      const findBuild = (jobName) => {
        const key = normalizeJob(jobName);
        return byName.get(key) || (byLeaf.get(key)?.length === 1 ? byLeaf.get(key)[0] : null);
      };
      const parametersForBuild = (jobName, originalParameters, build) => {
        const parameters = { ...(originalParameters || {}) };
        const definitions = fetchedParams[jobName] || [];
        const buildDefinitions = definitions.filter((parameter) =>
          /build.{0,12}(number|num|no)|(?:number|num|no).{0,12}build|^build$/i.test(parameter.name || "")
            || /build.?number|specific build/i.test(parameter.description || ""),
        );
        const buildParamNames = new Set([
          ...buildDefinitions.map((parameter) => parameter.name),
          ...Object.keys(parameters).filter((name) => /build.{0,12}(number|num|no)|(?:number|num|no).{0,12}build|^build$/i.test(name)),
        ]);
        const preferredBuildNames = buildDefinitions
          .filter((parameter) => /specific/i.test(`${parameter.name} ${parameter.description}`))
          .map((parameter) => parameter.name);
        const buildParamName = preferredBuildNames.length === 1
          ? preferredBuildNames[0]
          : buildParamNames.size === 1 ? [...buildParamNames][0] : "BUILD_NUMBER";
        const cmrParams = definitions.filter((parameter) => /^cmr(?:[_ -]?number)?$/i.test(parameter.name || ""));
        // Jenkins jobs use different names for this input; fresh parameter metadata tells us the
        // exact declared name (for example, specific_build_number).
        parameters[buildParamName] = String(build.buildNumber);
        cmrParams.forEach((parameter) => { parameters[parameter.name] = normalizedCmr; });
        const environmentParameters = applyEnvironmentToParameters(parameters, definitions, flow.environment);
        return {
          parameters: applyPipelineDefaults(environmentParameters, definitions, jobName),
          identifiedBuildParameter: preferredBuildNames.length === 1 || buildParamNames.size === 1,
        };
      };
      let updated = 0;
      let missing = 0;
      let added = 0;
      const updateNode = (node) => {
        let next = node;
        if (node.type === "JENKINS_JOB" && node.jenkins?.jobName) {
          const build = findBuild(node.jenkins.jobName);
          if (build) {
            const result = parametersForBuild(node.jenkins.jobName, node.jenkins.parameters, build);
            if (result.identifiedBuildParameter) updated += 1;
            else missing += 1;
            next = { ...node, jenkins: { ...node.jenkins, parameters: result.parameters } };
          }
        }
        if (next.rollback) next = { ...next, rollback: updateNode(next.rollback) };
        return next;
      };

      let updatedStages = definition.stages.map((stage) => ({
          ...stage,
          groups: (stage.groups || []).map((group) => ({
            ...group,
            nodes: (group.nodes || []).map(updateNode),
          })),
        }));
      // CMR build batches belong to Deployment. Move batches created by earlier versions so
      // repeated CMR loads do not leave old copies in Pre-deployment.
      const preDeployment = updatedStages.find((stage) => stage.stage === "PRE_DEPLOYMENT");
      const deployment = updatedStages.find((stage) => stage.stage === "DEPLOYMENT");
      if (preDeployment && deployment) {
        const oldCmrGroups = preDeployment.groups.filter((group) => isCmrBuildGroup(group.name || ""));
        if (oldCmrGroups.length) {
          preDeployment.groups = preDeployment.groups.filter((group) => !oldCmrGroups.includes(group));
          for (const group of oldCmrGroups) {
            const existing = deployment.groups.find((candidate) => candidate.name === group.name);
            if (existing) {
              const ids = new Set(existing.nodes.map((node) => node.id));
              existing.nodes = [...existing.nodes, ...group.nodes.filter((node) => !ids.has(node.id))];
            } else {
              deployment.groups = [...deployment.groups, group];
            }
          }
        }
      }
      if (flow.environment?.toUpperCase() === "USPROD" && deployment) {
        deployment.groups = deployment.groups.flatMap((group) => {
          if (!isCmrBuildGroup(group.name || "")) return [group];
          const excluded = (group.nodes || []).filter((node) => isUsprodExcludedJob(node.jenkins?.jobName));
          if (excluded.length) {
            const cached = usprodExcludedCmrNodes.current.get(group.id) || { group, nodes: [] };
            const cachedIds = new Set(cached.nodes.map((node) => node.id));
            cached.nodes.push(...excluded.filter((node) => !cachedIds.has(node.id)));
            usprodExcludedCmrNodes.current.set(group.id, cached);
          }
          const nodes = (group.nodes || []).filter((node) => !isUsprodExcludedJob(node.jenkins?.jobName));
          return nodes.length ? [{ ...group, nodes }] : [];
        });
      }
      const existingJobNames = new Set(allNodes.filter((node) => node.type === "JENKINS_JOB")
        .map((node) => normalizeJob(node.jenkins?.jobName)).filter(Boolean));
      const newBuilds = uniqueBuilds.filter((build) => {
        const exact = normalizeJob(build.jobName);
        const leaf = normalizeJob(build.jobName.split("/").at(-1));
        return !existingJobNames.has(exact) && !(byLeaf.get(leaf)?.length === 1 && existingJobNames.has(leaf));
      });
      if (newBuilds.length) {
        const generatedNodes = newBuilds.map((build) => {
          const node = blankNode("JENKINS_JOB");
          node.name = build.serviceName ? `${build.serviceName} — ${build.jobName}` : build.jobName;
          const result = parametersForBuild(build.jobName, {}, build);
          if (result.identifiedBuildParameter) updated += 1;
          else missing += 1;
          node.jenkins = { ...node.jenkins, jobName: build.jobName, parameters: result.parameters };
          added += 1;
          return node;
        });
        const deploymentStage = updatedStages.find((stage) => stage.stage === "DEPLOYMENT");
        if (deploymentStage) {
          let group = deploymentStage.groups.find((candidate) => candidate.name === `${normalizedCmr} Jenkins builds`);
          if (!group) {
            group = { ...blankGroup(deploymentStage.groups.length), name: `${normalizedCmr} Jenkins builds` };
            deploymentStage.groups = [...deploymentStage.groups, group];
          }
          group.nodes = [...(group.nodes || []), ...generatedNodes];
        }
      }
      const deploymentStage = updatedStages.find((stage) => stage.stage === "DEPLOYMENT");
      if (deploymentStage) {
        const cmrBatchName = `${normalizedCmr} Jenkins builds`;
        let cmrBatch = deploymentStage.groups.find((group) => group.name === cmrBatchName);
        const hasExistingCmrJobs = updatedStages.some((stage) => (stage.groups || []).some((group) =>
          (group.nodes || []).some((node) => node.type === "JENKINS_JOB" && findBuild(node.jenkins?.jobName)),
        ));
        if (!cmrBatch && hasExistingCmrJobs) {
          cmrBatch = { ...blankGroup(deploymentStage.groups.length), name: cmrBatchName };
          deploymentStage.groups.push(cmrBatch);
        }
        if (cmrBatch) {
          const batchIds = new Set((cmrBatch.nodes || []).map((node) => node.id));
          for (const stage of updatedStages) {
            for (const group of stage.groups || []) {
              if (group === cmrBatch) continue;
              const moved = [];
              group.nodes = (group.nodes || []).filter((node) => {
                if (node.type !== "JENKINS_JOB" || !findBuild(node.jenkins?.jobName)) return true;
                if (!batchIds.has(node.id)) {
                  moved.push(node);
                  batchIds.add(node.id);
                }
                return false;
              });
              cmrBatch.nodes.push(...moved);
            }
          }
        }
        const cmrGroups = deploymentStage.groups.filter((group) => isCmrBuildGroup(group.name));
        const nodesByCmrPhase = new Map();
        for (const group of cmrGroups) {
          const cmr = group.name.match(/^(CMR-\d+)/i)?.[1]?.toUpperCase();
          if (!cmr) continue;
          for (const node of group.nodes || []) {
            const phase = deploymentPhase(node.jenkins?.jobName);
            const key = `${cmr}:${phase}`;
            const nodes = nodesByCmrPhase.get(key) || { cmr, phase, nodes: [], ids: new Set() };
            if (!nodes.ids.has(node.id)) {
              nodes.nodes.push(node);
              nodes.ids.add(node.id);
            }
            nodesByCmrPhase.set(key, nodes);
          }
        }
        const nonCmrGroups = deploymentStage.groups.filter((group) => !isCmrBuildGroup(group.name));
        const orderedPhaseGroups = [];
        for (const { cmr, phase, nodes } of [...nodesByCmrPhase.values()].sort((a, b) =>
          a.cmr.localeCompare(b.cmr, undefined, { numeric: true }) || a.phase - b.phase,
        )) {
          if (!nodes.length) continue;
          orderedPhaseGroups.push({
            ...blankGroup(deploymentStage.groups.length),
            name: phaseGroupName(cmr, phase),
            mode: "PARALLEL",
            nodes,
          });
        }
        deploymentStage.groups = [...orderedPhaseGroups, ...nonCmrGroups];
      }
      setDefinition((current) => ({ ...current, stages: updatedStages }));
      setNotice(`Jira returned ${uniqueBuilds.length} Jenkins job/build row(s); updated ${updated} build number(s) and added ${added} missing job(s) to Deployment.${excludedBuilds.length ? ` Skipped ${excludedBuilds.length} USPROD-excluded pipeline(s).` : ""}${missing ? ` ${missing} job(s) need a quick check: Jenkins did not identify one build-number parameter, so BUILD_NUMBER was used.` : ""} Save changes to keep these values in the flow.`);
    } catch (e) {
      setError(e.message);
    } finally {
      setLoadingCmr(false);
    }
  };

  const nodeCount = useMemo(() => countNodes(definition), [definition]);
  const availableEnvironmentOptions = [
    ...PROD_ENVIRONMENTS,
    ...OPTIONAL_ENVIRONMENTS.filter((environment) =>
      Object.values(jobParams).some((definitions) => Array.isArray(definitions)
        && definitions.some((parameter) => ENVIRONMENT_PARAMETER.test(parameter.name || "")
          && (parameter.choices || []).some((choice) => environmentAliases(environment)
            .has(String(choice).toLowerCase().replace(/[^a-z0-9]/g, ""))))))
  ];
  const currentEnvironmentMatchesOption = availableEnvironmentOptions.some((environment) =>
    environmentAliases(environment).has(String(flow?.environment || "").toLowerCase().replace(/[^a-z0-9]/g, "")),
  );

  // What the AI sees of the flow around a node or group, so its names fit the flow: the flow-wide
  // environment it can leave out, run placeholders that hint at service names, and the names
  // already there whose style and abbreviations it should match.
  const namingContext = useMemo(() => {
    const groups = definition.stages.flatMap((stage) => stage.groups || []);
    return {
      flowName: flow?.name || "",
      environment: flow?.environment || "",
      metadataKeys: Object.keys(definition.metadata || {}),
      nodeNames: groups.flatMap((group) => (group.nodes || []).map((node) => node.name?.trim()).filter(Boolean)),
      groupNames: groups.map((group) => group.name?.trim()).filter((name) => !isPlaceholderGroupName(name)),
    };
  }, [definition, flow?.name, flow?.environment]);

  const updateStage = (stageId, updater) =>
    setDefinition((current) => ({
      ...current,
      stages: current.stages.map((stage) => (stage.stage === stageId ? updater(stage) : stage)),
    }));

  // AI names land a second or two after they were asked for, so they are merged into the current
  // state by id rather than through what any render saw — and only if the name is still one the AI
  // may replace, in case somebody typed one in the meantime. Node names must be unique across the
  // whole flow (the backend refuses duplicates), so a clash gets a numeric suffix.
  const autoNameNode = (nodeId, name) =>
    setDefinition((current) => {
      const taken = new Set();
      for (const stage of current.stages)
        for (const group of stage.groups || [])
          for (const node of group.nodes || []) if (node.id !== nodeId && node.name) taken.add(node.name.trim().toLowerCase());
      let unique = name;
      for (let n = 2; taken.has(unique.toLowerCase()); n += 1) unique = `${name} ${n}`;

      return {
        ...current,
        stages: current.stages.map((stage) => ({
          ...stage,
          groups: (stage.groups || []).map((group) => ({
            ...group,
            nodes: (group.nodes || []).map((node) =>
              node.id === nodeId && (node.autoNamed || !node.name?.trim())
                ? { ...node, name: unique, autoNamed: true }
                : node,
            ),
          })),
        })),
      };
    });

  const save = async () => {
    setError("");
    setNotice("");
    if (!flow.name?.trim()) {
      setError("Give the flow a name before saving.");
      return;
    }
    setSaving(true);
    try {
      const payload = {
        name: flow.name.trim(),
        description: flow.description,
        environment: flow.environment,
        status: flow.status,
        definition: pruneDefinition(definition),
      };
      const saved = isNew ? await api.createFlow(payload) : await api.updateFlow(flowId, payload);
      setFlow(saved);
      setDefinition(normalize(saved.definition));
      setNotice(`Saved as version ${saved.version}`);
      if (isNew) onNavigate({ view: "designer", flowId: saved.id });
    } catch (e) {
      setError(e.message);
    } finally {
      setSaving(false);
    }
  };

  const openVersions = async () => {
    setShowVersions(!showVersions);
    if (!showVersions && !isNew) {
      try {
        setVersions(await api.flowVersions(flowId));
      } catch (e) {
        setError(e.message);
      }
    }
  };

  const restore = async (version) => {
    if (!window.confirm(`Restore version ${version} as a new version of this flow?`)) return;
    try {
      const restored = await api.restoreFlowVersion(flowId, version);
      setFlow(restored);
      setDefinition(normalize(restored.definition));
      setNotice(`Version ${version} restored as version ${restored.version}`);
      setShowVersions(false);
    } catch (e) {
      setError(e.message);
    }
  };

  if (loading) {
    return (
      <div style={{ display: "flex", gap: 10, alignItems: "center", color: "var(--text-muted)", fontSize: 13 }}>
        <Spinner /> Loading designer…
      </div>
    );
  }

  return (
    <>
      <datalist id="jenkins-job-list">
        {jenkinsJobs.map((job) => (
          <option key={job.name} value={job.name} />
        ))}
      </datalist>

      <SectionTitle
        title={isNew ? "New release flow" : flow.name || "Release flow"}
        desc={
          isNew
            ? "Add nodes to the three stages. Groups run in order; nodes inside a group run in parallel or one after another."
            : `Version ${flow.version} · ${nodeCount} node${nodeCount === 1 ? "" : "s"} · last saved ${formatTime(
                flow.updatedAt,
              )}${flow.updatedBy ? ` by ${flow.updatedBy}` : ""}`
        }
        right={
          <div style={{ display: "flex", gap: 8 }}>
            <Btn kind="ghost" onClick={() => onNavigate({ view: "flows" })}>
              ← Flows
            </Btn>
            <Btn onClick={refreshJobs} disabled={!canEdit}>
              Refresh jobs
            </Btn>
            {!isNew && <Btn onClick={openVersions}>History</Btn>}
            <Btn kind="primary" onClick={save} disabled={!canEdit || saving}>
              {saving ? "Saving…" : isNew ? "Create flow" : "Save changes"}
            </Btn>
          </div>
        }
      />

      {!canEdit && (
        <div style={{ marginBottom: 16 }}>
          <Banner kind="info">
            You have read-only access. Editing a release flow requires the SRE or release manager role.
          </Banner>
        </div>
      )}
      {error && (
        <div style={{ marginBottom: 16 }}>
          <Banner kind="error" onDismiss={() => setError("")}>
            {error}
          </Banner>
        </div>
      )}
      {notice && (
        <div style={{ marginBottom: 16 }}>
          <Banner kind="success" onDismiss={() => setNotice("")}>
            {notice}
          </Banner>
        </div>
      )}

      {showVersions && (
        <Card style={{ marginBottom: 18 }}>
          <div style={{ fontSize: 13, fontWeight: 600, marginBottom: 12 }}>Definition history</div>
          {versions.length === 0 ? (
            <div style={{ fontSize: 12, color: "var(--text-faint)" }}>
              No earlier versions yet — history starts at the first edit after creation.
            </div>
          ) : (
            <div style={{ display: "grid", gap: 8 }}>
              {versions.map((version) => (
                <div
                  key={version.id}
                  style={{
                    display: "flex",
                    alignItems: "center",
                    gap: 12,
                    padding: "8px 10px",
                    border: "1px solid var(--rail)",
                    borderRadius: 6,
                    fontSize: 12,
                  }}
                >
                  <Pill color="var(--accent)">v{version.version}</Pill>
                  <span style={{ color: "var(--text-muted)" }}>
                    {countNodes(version.definition)} nodes · {formatTime(version.createdAt)}
                    {version.createdBy ? ` · ${version.createdBy}` : ""}
                  </span>
                  <div style={{ flex: 1 }} />
                  <Btn small onClick={() => restore(version.version)} disabled={!canEdit}>
                    Restore
                  </Btn>
                </div>
              ))}
            </div>
          )}
        </Card>
      )}

      <Card style={{ marginBottom: 20 }}>
        <div style={{ display: "grid", gridTemplateColumns: "2fr 1fr 1fr", gap: 14 }}>
          <Field label="Flow name">
            <Input
              value={flow.name}
              disabled={!canEdit}
              onChange={(value) => setFlow({ ...flow, name: value })}
              placeholder="Platform weekly release"
            />
          </Field>
          <Field label="Environment for all Jenkins jobs" hint="Production options are always available. QA, QA-BETA and USDR appear when a Jenkins job exposes them; each label maps to that job’s accepted choice.">
            <Select
              value={flow.environment}
              disabled={!canEdit || applyingEnvironment || loadingCmr}
              onChange={changeEnvironment}
              placeholder="Select environment"
              options={[
                ...availableEnvironmentOptions.map((environment) => ({ value: environment, label: environment })),
                ...(flow.environment && !currentEnvironmentMatchesOption
                  ? [{ value: flow.environment, label: flow.environment }]
                  : []),
              ]}
            />
          </Field>
          <Field label="Status" hint="Only ACTIVE flows can be triggered.">
            <Select
              value={flow.status}
              disabled={!canEdit}
              onChange={(value) => setFlow({ ...flow, status: value })}
              options={["DRAFT", "ACTIVE", "ARCHIVED"]}
            />
          </Field>
        </div>
        <div style={{ marginTop: 14 }}>
          <Field label="Description">
            <Input
              value={flow.description}
              disabled={!canEdit}
              onChange={(value) => setFlow({ ...flow, description: value })}
              placeholder="What this release does and who owns it"
            />
          </Field>
        </div>
        <div style={{ marginTop: 14 }}>
          <MetadataEditor
            metadata={definition.metadata || {}}
            readOnly={!canEdit}
            onChange={(metadata) => setDefinition({ ...definition, metadata })}
          />
        </div>
      </Card>

      <Card style={{ marginBottom: 20 }}>
        <div style={{ display: "grid", gridTemplateColumns: "minmax(180px, 1fr) auto", gap: 12, alignItems: "end" }}>
          <Field label="Jira CMR" hint="Loads build numbers from the CMR Deployment Steps and applies them to matching Jenkins nodes in this flow.">
            <Input value={cmrNumber} onChange={setCmrNumber} placeholder="CMR-1130" disabled={!canEdit || loadingCmr || applyingEnvironment} />
          </Field>
          <Btn kind="primary" onClick={loadCmrBuilds} disabled={!canEdit || loadingCmr || applyingEnvironment || !cmrNumber.trim()}>
            {loadingCmr ? "Loading CMR…" : "Load Jenkins builds"}
          </Btn>
        </div>
      </Card>

      <div style={{ display: "grid", gap: 18 }}>
        {STAGES.map((stageMeta) => {
          const stage = definition.stages.find((candidate) => candidate.stage === stageMeta.id) || {
            stage: stageMeta.id,
            groups: [],
          };
          return (
            <StageSection
              key={stageMeta.id}
              meta={stageMeta}
              stage={stage}
              readOnly={!canEdit}
              jenkinsJobs={jenkinsJobs}
              onLoadJobParams={loadJobParams}
              jobParams={jobParams}
              dbEngines={dbEngines}
              onAutoNameNode={autoNameNode}
              namingContext={namingContext}
              onChange={(updater) => updateStage(stageMeta.id, updater)}
            />
          );
        })}
      </div>
    </>
  );
}

/** Fills in any stage the stored definition omitted, so the editor always shows all three. */
function normalize(definition) {
  const base = definition || emptyDefinition();
  return {
    ...base,
    metadata: base.metadata || {},
    stages: STAGES.map((stageMeta) => {
      const existing = (base.stages || []).find((stage) => stage.stage === stageMeta.id);
      return { stage: stageMeta.id, groups: existing?.groups || [] };
    }),
  };
}

function StageSection({
  meta,
  stage,
  onChange,
  onAutoNameNode,
  namingContext,
  readOnly,
  jenkinsJobs,
  onLoadJobParams,
  jobParams,
  dbEngines,
}) {
  const groups = stage.groups || [];

  const setGroups = (nextGroups) => onChange((current) => ({ ...current, groups: nextGroups }));

  const updateGroup = (index, patch) =>
    setGroups(groups.map((group, i) => (i === index ? { ...group, ...patch } : group)));

  // Same merge-into-current-state rule as autoNameNode in the designer.
  const autoNameGroup = (groupId, name) =>
    onChange((current) => ({
      ...current,
      groups: (current.groups || []).map((group) =>
        group.id === groupId && (group.autoNamed || isPlaceholderGroupName(group.name))
          ? { ...group, name, autoNamed: true }
          : group,
      ),
    }));

  const moveGroup = (index, direction) => {
    const target = index + direction;
    if (target < 0 || target >= groups.length) return;
    const next = [...groups];
    [next[index], next[target]] = [next[target], next[index]];
    setGroups(next);
  };

  const moveNode = (groupIndex, nodeIndex, direction) => {
    const target = nodeIndex + direction;
    const nodes = groups[groupIndex].nodes || [];
    if (target < 0 || target >= nodes.length) return;
    const next = [...nodes];
    [next[nodeIndex], next[target]] = [next[target], next[nodeIndex]];
    updateGroup(groupIndex, { nodes: next });
  };

  const stageNodeCount = groups.reduce((total, group) => total + (group.nodes || []).length, 0);

  return (
    <Card style={{ borderLeft: `3px solid ${meta.color}` }}>
      <div style={{ display: "flex", alignItems: "center", gap: 12, marginBottom: groups.length ? 16 : 0 }}>
        <div style={{ fontFamily: "var(--font-display)", fontSize: 14, fontWeight: 700, color: meta.color }}>
          {meta.label}
        </div>
        <Mono style={{ color: "var(--text-faint)" }}>
          {groups.length} group{groups.length === 1 ? "" : "s"} · {stageNodeCount} node
          {stageNodeCount === 1 ? "" : "s"}
        </Mono>
        <div style={{ flex: 1 }} />
        {!readOnly && (
          <Btn small onClick={() => setGroups([...groups, blankGroup(groups.length)])}>
            + Add group
          </Btn>
        )}
      </div>

      {groups.length === 0 ? (
        <div style={{ fontSize: 12, color: "var(--text-faint)", marginTop: 12 }}>
          Nothing in this stage. {readOnly ? "" : "Add a group to start."}
        </div>
      ) : (
        <div style={{ display: "grid", gap: 14 }}>
          {groups.map((group, groupIndex) => (
            <div
              key={group.id || groupIndex}
              style={{ border: "1px solid var(--rail)", borderRadius: 8, padding: 12, background: "var(--bg)" }}
            >
              <div style={{ display: "flex", alignItems: "center", gap: 10, marginBottom: 12 }}>
                <Mono style={{ color: "var(--text-faint)" }}>{groupIndex + 1}</Mono>
                <GroupNameField
                  group={group}
                  stage={meta.id}
                  namingContext={namingContext}
                  readOnly={readOnly}
                  onChange={(value) => updateGroup(groupIndex, { name: value, autoNamed: false })}
                  onAutoName={(name) => autoNameGroup(group.id, name)}
                />
                <Select
                  value={group.mode}
                  disabled={readOnly}
                  onChange={(value) => updateGroup(groupIndex, { mode: value })}
                  options={[
                    { value: "SEQUENTIAL", label: "One after another" },
                    { value: "PARALLEL", label: "All at once (parallel)" },
                  ]}
                  style={{ maxWidth: 200 }}
                />
                <div style={{ flex: 1 }} />
                {!readOnly && (
                  <>
                    <Btn kind="ghost" small onClick={() => moveGroup(groupIndex, -1)} title="Move group up">
                      ↑
                    </Btn>
                    <Btn kind="ghost" small onClick={() => moveGroup(groupIndex, 1)} title="Move group down">
                      ↓
                    </Btn>
                    <Btn
                      kind="danger"
                      small
                      onClick={() => setGroups(groups.filter((_, i) => i !== groupIndex))}
                      title="Remove group"
                    >
                      Remove
                    </Btn>
                  </>
                )}
              </div>

              <div style={{ display: "grid", gap: 10 }}>
                {(group.nodes || []).map((node, nodeIndex) => (
                  <NodeEditor
                    key={node.id}
                    node={node}
                    readOnly={readOnly}
                    jenkinsJobs={jenkinsJobs}
                    onLoadJobParams={onLoadJobParams}
                    jobParams={jobParams}
                    dbEngines={dbEngines}
                    onAutoName={onAutoNameNode}
                    autoNameContext={{ ...namingContext, stage: meta.id, groupName: group.name }}
                    onChange={(next) =>
                      updateGroup(groupIndex, {
                        nodes: group.nodes.map((candidate, i) => (i === nodeIndex ? next : candidate)),
                      })
                    }
                    onRemove={() =>
                      updateGroup(groupIndex, { nodes: group.nodes.filter((_, i) => i !== nodeIndex) })
                    }
                    onMove={(direction) => moveNode(groupIndex, nodeIndex, direction)}
                  />
                ))}
              </div>

              {!readOnly && (
                <div style={{ marginTop: 10, display: "flex", gap: 8 }}>
                  {["JENKINS_JOB", "DB_QUERY", "CURL", "MANUAL_GATE"].map((type) => (
                    <Btn
                      key={type}
                      small
                      onClick={() => updateGroup(groupIndex, { nodes: [...(group.nodes || []), blankNode(type)] })}
                    >
                      + {type === "JENKINS_JOB" ? "Jenkins" : type === "DB_QUERY" ? "Query" : type === "CURL" ? "cURL" : "Gate"}
                    </Btn>
                  ))}
                </div>
              )}
            </div>
          ))}
        </div>
      )}
    </Card>
  );
}

/**
 * Key/value pairs available to ${placeholders} in build parameters, queries and curl commands, so
 * one flow can serve many releases instead of being edited before each one.
 */
function MetadataEditor({ metadata, onChange, readOnly }) {
  const entries = Object.entries(metadata);

  return (
    <div>
      <div style={{ fontSize: 10, fontWeight: 700, letterSpacing: 1.6, color: "var(--text-muted)", marginBottom: 8 }}>
        PLACEHOLDER DEFAULTS
      </div>
      <div style={{ fontSize: 11.5, color: "var(--text-faint)", marginBottom: 10, lineHeight: 1.6 }}>
        Referenced as <Mono>{"${KEY}"}</Mono> in build parameters, queries and curl commands. A
        release manager can override any of these when triggering a run.
      </div>
      <div style={{ display: "grid", gap: 8 }}>
        {entries.map(([key, value], index) => (
          <div key={index} style={{ display: "flex", gap: 8 }}>
            <Input
              value={key}
              disabled={readOnly}
              mono
              onChange={(nextKey) => {
                const next = {};
                entries.forEach(([existingKey, existingValue], i) => {
                  next[i === index ? nextKey : existingKey] = existingValue;
                });
                onChange(next);
              }}
              style={{ maxWidth: 220 }}
            />
            <Input
              value={value}
              disabled={readOnly}
              mono
              onChange={(nextValue) => onChange({ ...metadata, [key]: nextValue })}
            />
            {!readOnly && (
              <Btn
                kind="danger"
                small
                onClick={() => {
                  const next = { ...metadata };
                  delete next[key];
                  onChange(next);
                }}
              >
                ×
              </Btn>
            )}
          </div>
        ))}
      </div>
      {!readOnly && (
        <div style={{ marginTop: 8 }}>
          <Btn small onClick={() => onChange({ ...metadata, [`KEY_${entries.length + 1}`]: "" })}>
            + Add placeholder
          </Btn>
        </div>
      )}
    </div>
  );
}

/**
 * A group's name, generated by AI from its nodes once they all have names, and regenerated as they
 * change — while it is still the "Step N" placeholder or a name the AI gave it.
 */
function GroupNameField({ group, stage, namingContext, readOnly, onChange, onAutoName }) {
  const nodes = group.nodes || [];
  const ready = nodes.length > 0 && nodes.every((node) => node.name?.trim());
  const signature = ready
    ? JSON.stringify([group.mode, nodes.map((node) => [node.type, node.name.trim()])])
    : null;

  const naming = useAutoName({
    enabled: !readOnly && !!group.id,
    eligible: !!group.autoNamed || isPlaceholderGroupName(group.name),
    // A "Step N" group in a saved flow is left alone until its nodes change.
    blank: false,
    signature,
    fetchName: () =>
      api.suggestGroupName({
        stage,
        parallel: group.mode === "PARALLEL",
        nodes: nodes.map(pruneNode),
        flowName: namingContext?.flowName,
        environment: namingContext?.environment,
        otherNames: (namingContext?.groupNames || []).filter((name) => name !== group.name?.trim()),
      }),
    apply: onAutoName,
  });

  return (
    <div style={{ display: "flex", alignItems: "center", gap: 6, maxWidth: 290, flex: "0 1 290px" }}>
      <Input
        value={group.name}
        disabled={readOnly}
        onChange={onChange}
        placeholder={naming ? "Naming…" : "Group name"}
        style={{ maxWidth: 260 }}
      />
      {(naming || group.autoNamed) && (
        <span
          title={naming ? "Generating a name from this group's nodes…" : "Named by AI from this group's nodes — type to replace it"}
          style={{ fontSize: 13, opacity: naming ? 0.5 : 1 }}
        >
          ✨
        </span>
      )}
    </div>
  );
}
