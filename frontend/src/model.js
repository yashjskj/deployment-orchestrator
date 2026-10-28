// Shapes and vocabulary shared with the backend enums, plus the helpers that turn them into
// colours and labels. Kept in one file so a new node type or status is a single edit.

export const STAGES = [
  { id: "PRE_DEPLOYMENT", label: "Pre-deployment", color: "var(--success)" },
  { id: "DEPLOYMENT", label: "Deployment", color: "var(--purple)" },
  { id: "POST_DEPLOYMENT", label: "Post-deployment", color: "var(--warning)" },
];

export const NODE_TYPES = [
  { id: "JENKINS_JOB", label: "Jenkins job", icon: "⚙", hint: "Trigger a build and wait for it" },
  { id: "DB_QUERY", label: "DB query", icon: "▤", hint: "Run SQL on a configured host" },
  { id: "CURL", label: "cURL", icon: "↗", hint: "Make an HTTP call" },
  { id: "MANUAL_GATE", label: "Manual gate", icon: "⏸", hint: "Hold until a release manager resumes" },
];

export const ROLES = [
  { id: "READ_ONLY", label: "Read only", hint: "View flows, runs, logs and responses" },
  { id: "SRE", label: "SRE", hint: "Everything above, plus create and edit release flows" },
  {
    id: "RELEASE_MANAGER",
    label: "Release manager",
    hint: "Everything above, plus approve, trigger, retry, roll back and manage access",
  },
];

const STATUS_COLORS = {
  PENDING: "var(--text-muted)",
  PENDING_APPROVAL: "var(--warning)",
  APPROVED: "var(--accent)",
  RUNNING: "var(--accent)",
  PAUSED: "var(--warning)",
  WAITING_APPROVAL: "var(--warning)",
  SUCCESS: "var(--success)",
  FAILED: "var(--danger)",
  FAILED_IGNORED: "var(--warning)",
  SKIPPED: "var(--text-faint)",
  REJECTED: "var(--danger)",
  CANCELLED: "var(--text-muted)",
};

export function statusColor(status) {
  return STATUS_COLORS[status] || "var(--text-muted)";
}

const STATUS_LABELS = {
  PENDING_APPROVAL: "Awaiting approval",
  WAITING_APPROVAL: "At gate",
  FAILED_IGNORED: "Failed (ignored)",
};

export function statusLabel(status) {
  if (!status) return "—";
  return STATUS_LABELS[status] || status.charAt(0) + status.slice(1).toLowerCase().replace(/_/g, " ");
}

export const LOG_COLORS = {
  INFO: "var(--text-muted)",
  RUNNING: "var(--accent)",
  SUCCESS: "var(--success)",
  WARN: "var(--warning)",
  ERROR: "var(--danger)",
};

export function nodeTypeLabel(type) {
  return NODE_TYPES.find((candidate) => candidate.id === type)?.label || type;
}

export function nodeTypeIcon(type) {
  return NODE_TYPES.find((candidate) => candidate.id === type)?.icon || "•";
}

/** Stable-enough ids for nodes and groups created in the browser; the backend accepts them as-is. */
export function newId(prefix) {
  return `${prefix}-${Math.random().toString(36).slice(2, 10)}`;
}

export function blankNode(type = "JENKINS_JOB") {
  return {
    id: newId("node"),
    name: "",
    type,
    enabled: true,
    continueOnFailure: false,
    maxRetries: 0,
    timeoutSeconds: 0,
    jenkins: { jobName: "", parameters: {}, waitForCompletion: true },
    curl: { command: "", failOnHttpError: true, expectedResponseContains: "" },
    dbQuery: { engine: "AURORA_MYSQL", host: "", database: "", query: "", readOnly: false },
    rollback: null,
  };
}

export function blankGroup(index) {
  return { id: newId("grp"), name: `Step ${index + 1}`, mode: "SEQUENTIAL", nodes: [] };
}

export function emptyDefinition() {
  return {
    stages: STAGES.map((stage) => ({ stage: stage.id, groups: [] })),
    metadata: {},
    slackWebhookUrl: "",
  };
}

/**
 * Strips the type-specific blocks a node does not use before saving.
 *
 * The editor keeps all three (so switching type back does not lose what you typed), but sending
 * them all would store a curl command on a Jenkins node — and the backend's validator, quite
 * reasonably, does not look at blocks the type does not claim.
 */
export function pruneNode(node) {
  const pruned = {
    id: node.id,
    name: node.name,
    autoNamed: !!node.autoNamed,
    type: node.type,
    enabled: node.enabled !== false,
    continueOnFailure: !!node.continueOnFailure,
    maxRetries: Number(node.maxRetries) || 0,
    timeoutSeconds: Number(node.timeoutSeconds) || 0,
    jenkins: null,
    curl: null,
    dbQuery: null,
    rollback: node.rollback ? pruneNode(node.rollback) : null,
  };
  if (node.type === "JENKINS_JOB") pruned.jenkins = node.jenkins;
  if (node.type === "CURL") pruned.curl = node.curl;
  if (node.type === "DB_QUERY") pruned.dbQuery = node.dbQuery;
  return pruned;
}

/**
 * Whether a node's details are filled in enough to describe it — the point at which the designer
 * asks the AI for a name. Mirrors what the backend validator requires per type.
 */
export function isNodeComplete(node) {
  switch (node?.type) {
    case "JENKINS_JOB":
      return !!node.jenkins?.jobName?.trim();
    case "CURL":
      return !!node.curl?.command?.trim();
    case "DB_QUERY":
      return !!(node.dbQuery?.engine && node.dbQuery?.host && node.dbQuery?.query?.trim());
    case "MANUAL_GATE":
      return true;
    default:
      return false;
  }
}

/** "Step 3" is what a new group is called before anyone names it. */
export function isPlaceholderGroupName(name) {
  return !name?.trim() || /^step \d+$/i.test(name.trim());
}

export function pruneDefinition(definition) {
  return {
    ...definition,
    stages: (definition.stages || []).map((stage) => ({
      stage: stage.stage,
      groups: (stage.groups || []).map((group) => ({
        ...group,
        nodes: (group.nodes || []).map(pruneNode),
      })),
    })),
  };
}

export function countNodes(definition) {
  return (definition?.stages || []).reduce(
    (total, stage) =>
      total + (stage.groups || []).reduce((groupTotal, group) => groupTotal + (group.nodes || []).length, 0),
    0,
  );
}

export function formatDuration(ms) {
  if (ms == null) return "—";
  if (ms < 1000) return `${ms}ms`;
  const seconds = Math.floor(ms / 1000);
  if (seconds < 60) return `${seconds}s`;
  const minutes = Math.floor(seconds / 60);
  return `${minutes}m ${seconds % 60}s`;
}

export function formatTime(iso) {
  if (!iso) return "—";
  return new Date(iso).toLocaleString();
}

export function formatClock(iso) {
  if (!iso) return "";
  return new Date(iso).toLocaleTimeString();
}
