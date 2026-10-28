// Every backend call goes through here, so the bearer token, the error shape and the 401
// behaviour are decided in one place instead of at ~30 fetch sites.

const TOKEN_KEY = "deploymentOrchestrator.token";

export function storedToken() {
  return localStorage.getItem(TOKEN_KEY) || "";
}

export function storeToken(token) {
  if (token) localStorage.setItem(TOKEN_KEY, token);
  else localStorage.removeItem(TOKEN_KEY);
}

// Set by App so an expired or revoked token drops straight back to the login screen rather than
// leaving the UI showing stale data behind a wall of failed requests.
let onUnauthorized = () => {};
export function setUnauthorizedHandler(handler) {
  onUnauthorized = handler || (() => {});
}

// Set by App so any call that fails for want of a usable Jenkins token opens the token dialog,
// wherever in the UI it was made. `quiet` requests (background reference-data loads) skip it, so
// merely viewing a page never pops a dialog.
let onJenkinsToken = () => {};
export function setJenkinsTokenHandler(handler) {
  onJenkinsToken = handler || (() => {});
}

export class ApiError extends Error {
  constructor(status, message, code) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

async function request(method, path, body, { quiet = false } = {}) {
  const headers = {};
  const token = storedToken();
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body !== undefined) headers["Content-Type"] = "application/json";

  let response;
  try {
    response = await fetch(path, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch (networkError) {
    throw new ApiError(0, `Cannot reach the orchestrator API (${networkError.message})`);
  }

  if (response.status === 401) {
    onUnauthorized();
    throw new ApiError(401, "Your session expired — sign in again");
  }

  const text = await response.text();
  let payload = null;
  if (text) {
    try {
      payload = JSON.parse(text);
    } catch {
      payload = { message: text };
    }
  }

  if (!response.ok) {
    // The backend writes operator-readable messages (GlobalExceptionHandler), so show them
    // verbatim rather than inventing a generic one.
    const message = payload?.message || `${response.status} ${response.statusText}`;
    // JENKINS_TOKEN_MISSING / JENKINS_TOKEN_INVALID arrive as 403, never 401, so they do not sign
    // the user out above — they ask for a token instead.
    if (payload?.code?.startsWith("JENKINS_TOKEN") && !quiet) onJenkinsToken({ code: payload.code, message });
    throw new ApiError(response.status, message, payload?.code);
  }
  return payload;
}

export const api = {
  authConfig: () => request("GET", "/api/auth/config"),
  loginWithGoogle: (idToken) => request("POST", "/api/auth/google", { idToken }),
  me: () => request("GET", "/api/auth/me"),

  flows: () => request("GET", "/api/flows"),
  flow: (id) => request("GET", `/api/flows/${id}`),
  createFlow: (payload) => request("POST", "/api/flows", payload),
  updateFlow: (id, payload) => request("PUT", `/api/flows/${id}`, payload),
  deleteFlow: (id) => request("DELETE", `/api/flows/${id}`),
  cloneFlow: (id, payload) => request("POST", `/api/flows/${id}/clone`, payload),
  flowVersions: (id) => request("GET", `/api/flows/${id}/versions`),
  restoreFlowVersion: (id, version) => request("POST", `/api/flows/${id}/versions/${version}/restore`),

  executions: (flowId, limit = 50) =>
    request("GET", `/api/executions?limit=${limit}${flowId ? `&flowId=${flowId}` : ""}`),
  execution: (id) => request("GET", `/api/executions/${id}`),
  trigger: (flowId, payload) => request("POST", `/api/executions/trigger/${flowId}`, payload),
  decide: (id, action, payload) => request("POST", `/api/executions/${id}/${action}`, payload || {}),
  editNode: (id, nodeId, payload) =>
    request("PUT", `/api/executions/${id}/nodes/${encodeURIComponent(nodeId)}`, payload),
  nodeAction: (id, nodeId, action, payload) =>
    request("POST", `/api/executions/${id}/nodes/${encodeURIComponent(nodeId)}/${action}`, payload || {}),

  jenkinsJobs: ({ quiet } = {}) => request("GET", "/api/jenkins/jobs", undefined, { quiet }),
  refreshJenkinsJobs: () => request("POST", "/api/jenkins/jobs/refresh"),
  jobParameters: (job) => request("GET", `/api/jenkins/job-parameters?job=${encodeURIComponent(job)}`),
  jobChoices: (job, values) => request("POST", "/api/jenkins/job-parameters/choices", { job, values }),
  jenkinsToken: () => request("GET", "/api/jenkins/token"),
  saveJenkinsToken: (token) => request("PUT", "/api/jenkins/token", { token }),
  deleteJenkinsToken: () => request("DELETE", "/api/jenkins/token"),

  suggestNodeName: (payload) => request("POST", "/api/ai/names/node", payload),
  suggestGroupName: (payload) => request("POST", "/api/ai/names/group", payload),

  dbEngines: () => request("GET", "/api/db/engines"),
  dbDatabases: (engine, host) =>
    request("GET", `/api/db/databases?engine=${encodeURIComponent(engine)}&host=${encodeURIComponent(host)}`),

  users: () => request("GET", "/api/users"),
  saveUser: (payload) => request("POST", "/api/users", payload),
  deleteUser: (id) => request("DELETE", `/api/users/${id}`),
};
