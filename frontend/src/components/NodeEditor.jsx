import { useEffect, useState } from "react";
import { api } from "../api.js";
import { Btn, Field, Input, Mono, Pill, Select, Textarea, Toggle } from "./Shared.jsx";
import { NODE_TYPES, blankNode, nodeTypeIcon } from "../model.js";

/**
 * Editor for one node.
 *
 * Two things here are worth calling out.
 *
 * Jenkins build parameters are fetched from the live job (`onLoadJobParams`) and rendered per
 * their declared kind — a choice parameter becomes a select, a boolean a checkbox — so the form
 * always matches the job as it is right now, not as it was when the flow was written. Values the
 * flow already carries for parameters the job no longer declares are still shown, under a warning,
 * rather than silently dropped: those are usually a renamed parameter somebody needs to notice.
 *
 * Active Choices parameters (`dynamic`) cascade: their choices depend on other parameters'
 * values, so they are re-fetched whenever a referenced value changes (CLOUD → REGION → ENV).
 *
 * Query hosts are constrained to what the backend advertises per engine. A free-text host would be
 * rejected at save time anyway, so offering one would only invite the mistake.
 */
export default function NodeEditor({
  node,
  onChange,
  onRemove,
  onMove,
  readOnly,
  jenkinsJobs,
  onLoadJobParams,
  jobParams,
  dbEngines,
  depth = 0,
}) {
  const [open, setOpen] = useState(!node.name);
  const isRollback = depth > 0;

  const set = (patch) => onChange({ ...node, ...patch });
  const setJenkins = (patch) => set({ jenkins: { ...(node.jenkins || {}), ...patch } });
  const setCurl = (patch) => set({ curl: { ...(node.curl || {}), ...patch } });
  const setDb = (patch) => set({ dbQuery: { ...(node.dbQuery || {}), ...patch } });

  const jobName = node.jenkins?.jobName || "";

  useEffect(() => {
    if (node.type === "JENKINS_JOB" && jobName) onLoadJobParams(jobName);
  }, [node.type, jobName, onLoadJobParams]);

  const explicitValues = node.jenkins?.parameters || {};
  const loadedParams = jobParams[jobName];
  const hasDynamic = !!loadedParams?.some((parameter) => parameter.dynamic);
  // Only values some reactive parameter reads should trigger a re-fetch, not every keystroke.
  const referenced = [...new Set((loadedParams || []).flatMap((parameter) => parameter.referencedParameters || []))];
  const dependencyKey = JSON.stringify(referenced.sort().map((name) => [name, explicitValues[name] ?? null]));
  const [liveChoices, setLiveChoices] = useState(null);

  useEffect(() => {
    if (!hasDynamic) return undefined;
    let cancelled = false;
    const timer = setTimeout(() => {
      api
        .jobChoices(jobName, explicitValues)
        .then((choices) => !cancelled && setLiveChoices({ jobName, choices: choices || {} }))
        .catch(() => {});
    }, 250);
    return () => {
      cancelled = true;
      clearTimeout(timer);
    };
    // explicitValues is deliberately read, not tracked: dependencyKey covers the values that matter.
  }, [jobName, hasDynamic, dependencyKey]);

  const params = loadedParams?.map((parameter) => {
    const live = liveChoices?.jobName === jobName ? liveChoices.choices[parameter.name] : null;
    return parameter.dynamic && live ? { ...parameter, choices: live.choices || [] } : parameter;
  });
  const declaredNames = new Set((params || []).map((parameter) => parameter.name));
  const orphanValues = Object.keys(node.jenkins?.parameters || {}).filter((name) => !declaredNames.has(name));

  const borderColor = node.enabled === false ? "var(--rail)" : isRollback ? "rgba(245,166,35,0.35)" : "var(--border)";

  return (
    <div
      style={{
        border: `1px solid ${borderColor}`,
        borderRadius: 8,
        background: isRollback ? "rgba(245,166,35,0.04)" : "var(--panel-raised)",
        opacity: node.enabled === false ? 0.55 : 1,
      }}
    >
      <div style={{ display: "flex", alignItems: "center", gap: 10, padding: "10px 12px" }}>
        <button
          onClick={() => setOpen(!open)}
          style={{ background: "none", border: "none", color: "var(--text-muted)", cursor: "pointer", fontSize: 11 }}
        >
          {open ? "▾" : "▸"}
        </button>
        <span style={{ fontSize: 13 }}>{nodeTypeIcon(node.type)}</span>
        <div style={{ flex: 1, minWidth: 0 }}>
          <div style={{ fontSize: 12, fontWeight: 600, overflow: "hidden", textOverflow: "ellipsis" }}>
            {node.name || <span style={{ color: "var(--text-faint)" }}>Unnamed node</span>}
          </div>
          <Mono style={{ color: "var(--text-faint)", fontSize: 10 }}>
            {node.type === "JENKINS_JOB" && (jobName || "no job selected")}
            {node.type === "DB_QUERY" && `${node.dbQuery?.engine || "?"} · ${node.dbQuery?.host || "no host"}`}
            {node.type === "CURL" && (node.curl?.command?.slice(0, 60) || "no command")}
            {node.type === "MANUAL_GATE" && "waits for a release manager"}
          </Mono>
        </div>

        {node.enabled === false && <Pill color="var(--text-faint)">Disabled</Pill>}
        {node.continueOnFailure && <Pill color="var(--warning)">Continue on failure</Pill>}
        {node.rollback && !isRollback && <Pill color="var(--warning)">Has rollback</Pill>}

        {!readOnly && !isRollback && (
          <>
            <Btn kind="ghost" small onClick={() => onMove(-1)} title="Move up">
              ↑
            </Btn>
            <Btn kind="ghost" small onClick={() => onMove(1)} title="Move down">
              ↓
            </Btn>
          </>
        )}
        {!readOnly && (
          <Btn kind="danger" small onClick={onRemove} title="Remove node">
            ×
          </Btn>
        )}
      </div>

      {open && (
        <div style={{ borderTop: "1px solid var(--border)", padding: 14, display: "grid", gap: 14 }}>
          <div style={{ display: "grid", gridTemplateColumns: "1fr 200px", gap: 12 }}>
            <Field label="Name">
              <Input
                value={node.name}
                disabled={readOnly}
                onChange={(value) => set({ name: value })}
                placeholder="What this step does"
              />
            </Field>
            <Field label="Type">
              <Select
                value={node.type}
                disabled={readOnly}
                onChange={(value) => {
                  // Keep the other blocks so switching type and back does not lose input.
                  const fresh = blankNode(value);
                  set({
                    type: value,
                    jenkins: node.jenkins || fresh.jenkins,
                    curl: node.curl || fresh.curl,
                    dbQuery: node.dbQuery || fresh.dbQuery,
                  });
                }}
                options={NODE_TYPES.map((type) => ({ value: type.id, label: type.label }))}
              />
            </Field>
          </div>

          {node.type === "JENKINS_JOB" && (
            <>
              <Field
                label="Jenkins job"
                hint={
                  jenkinsJobs.length === 0
                    ? "No jobs loaded — Jenkins may be unreachable. Use Refresh jobs on the flow header."
                    : "Type to search. Build parameters load from Jenkins as soon as a job is chosen."
                }
              >
                <input
                  list="jenkins-job-list"
                  value={jobName}
                  disabled={readOnly}
                  placeholder="service-deploy-pipeline-kubernetes"
                  onChange={(event) => setJenkins({ jobName: event.target.value })}
                  style={{
                    width: "100%",
                    background: "var(--panel)",
                    border: "1px solid var(--rail)",
                    borderRadius: 6,
                    color: "var(--text)",
                    fontFamily: "var(--font-data)",
                    fontSize: 12,
                    padding: "8px 10px",
                    outline: "none",
                  }}
                />
              </Field>

              {jobName && params === undefined && (
                <div style={{ fontSize: 11, color: "var(--text-muted)" }}>Loading build parameters…</div>
              )}
              {jobName && params?.length === 0 && (
                <div style={{ fontSize: 11, color: "var(--text-faint)" }}>
                  This job declares no build parameters — it will be triggered as a plain build.
                </div>
              )}

              {params?.length > 0 && (
                <div style={{ display: "grid", gap: 10 }}>
                  <div style={{ fontSize: 9, fontWeight: 700, letterSpacing: 1.6, color: "var(--text-muted)" }}>
                    BUILD PARAMETERS
                  </div>
                  {params.map((parameter) => (
                    <JenkinsParamInput
                      key={parameter.name}
                      parameter={parameter}
                      value={
                        explicitValues[parameter.name] ?? (parameter.dynamic ? "" : parameter.default ?? "")
                      }
                      readOnly={readOnly}
                      onChange={(value) =>
                        setJenkins({
                          parameters: { ...(node.jenkins?.parameters || {}), [parameter.name]: value },
                        })
                      }
                    />
                  ))}
                </div>
              )}

              {orphanValues.length > 0 && (
                <div style={{ fontSize: 10.5, color: "var(--warning)", lineHeight: 1.6 }}>
                  This flow sets {orphanValues.join(", ")}, which the job no longer declares. Usually
                  a renamed parameter — the values are still sent, so remove them if they are stale.
                </div>
              )}

              <Toggle
                checked={node.jenkins?.waitForCompletion !== false}
                disabled={readOnly}
                onChange={(value) => setJenkins({ waitForCompletion: value })}
                label="Wait for the build to finish (off = fire and forget)"
              />
            </>
          )}

          {node.type === "DB_QUERY" && (
            <DbQueryFields node={node} setDb={setDb} readOnly={readOnly} dbEngines={dbEngines} />
          )}

          {node.type === "CURL" && (
            <>
              <Field
                label="Command"
                hint="Runs the curl binary directly, not a shell — so ; && $() and backticks are literal argument text, never commands."
              >
                <Textarea
                  rows={4}
                  value={node.curl?.command}
                  disabled={readOnly}
                  onChange={(value) => setCurl({ command: value })}
                  placeholder={"curl -X POST https://service.internal/api/reload \\\n  -H 'Authorization: Bearer ${API_TOKEN}'"}
                />
              </Field>
              <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: 12, alignItems: "end" }}>
                <Field label="Response must contain" hint="Optional. Leave blank to accept any body.">
                  <Input
                    value={node.curl?.expectedResponseContains}
                    disabled={readOnly}
                    onChange={(value) => setCurl({ expectedResponseContains: value })}
                    placeholder='"status":"ok"'
                    mono
                  />
                </Field>
                <Toggle
                  checked={node.curl?.failOnHttpError !== false}
                  disabled={readOnly}
                  onChange={(value) => setCurl({ failOnHttpError: value })}
                  label="Treat HTTP 4xx/5xx as a failure"
                />
              </div>
            </>
          )}

          {node.type === "MANUAL_GATE" && (
            <div style={{ fontSize: 11, color: "var(--text-muted)", lineHeight: 1.7 }}>
              The release stops here and waits. A release manager resumes it from the run view — use
              this for a smoke test or a business sign-off in the middle of a stage.
            </div>
          )}

          <div style={{ display: "grid", gridTemplateColumns: "repeat(2, 1fr)", gap: 12 }}>
            <Field label="Auto-retries" hint="Re-attempts before the node is called failed.">
              <Input
                type="number"
                value={node.maxRetries}
                disabled={readOnly}
                onChange={(value) => set({ maxRetries: Number(value) || 0 })}
              />
            </Field>
            <Field label="Timeout (seconds)" hint="0 uses the server default for this node type.">
              <Input
                type="number"
                value={node.timeoutSeconds}
                disabled={readOnly}
                onChange={(value) => set({ timeoutSeconds: Number(value) || 0 })}
              />
            </Field>
          </div>

          <div style={{ display: "flex", gap: 20, flexWrap: "wrap" }}>
            <Toggle
              checked={node.enabled !== false}
              disabled={readOnly}
              onChange={(value) => set({ enabled: value })}
              label="Enabled"
            />
            <Toggle
              checked={!!node.continueOnFailure}
              disabled={readOnly}
              onChange={(value) => set({ continueOnFailure: value })}
              label="Continue the release even if this fails"
            />
          </div>

          {!isRollback && (
            <div style={{ borderTop: "1px dashed var(--rail)", paddingTop: 14 }}>
              {node.rollback ? (
                <div style={{ display: "grid", gap: 10 }}>
                  <div style={{ display: "flex", alignItems: "center", justifyContent: "space-between" }}>
                    <div style={{ fontSize: 9, fontWeight: 700, letterSpacing: 1.6, color: "var(--warning)" }}>
                      ROLLBACK ACTION
                    </div>
                    {!readOnly && (
                      <Btn kind="ghost" small onClick={() => set({ rollback: null })}>
                        Remove rollback
                      </Btn>
                    )}
                  </div>
                  <div style={{ fontSize: 10.5, color: "var(--text-faint)", lineHeight: 1.6 }}>
                    Runs only if this node succeeded and the release is rolled back. Rollbacks execute
                    in reverse order of the original run.
                  </div>
                  <NodeEditor
                    node={node.rollback}
                    onChange={(value) => set({ rollback: value })}
                    onRemove={() => set({ rollback: null })}
                    onMove={() => {}}
                    readOnly={readOnly}
                    jenkinsJobs={jenkinsJobs}
                    onLoadJobParams={onLoadJobParams}
                    jobParams={jobParams}
                    dbEngines={dbEngines}
                    depth={depth + 1}
                  />
                </div>
              ) : (
                !readOnly && (
                  <Btn
                    kind="warning"
                    small
                    onClick={() => set({ rollback: { ...blankNode(node.type), name: `Undo ${node.name || "step"}` } })}
                  >
                    + Add rollback action
                  </Btn>
                )
              )}
            </div>
          )}
        </div>
      )}
    </div>
  );
}

/** Renders the input a Jenkins parameter definition actually calls for. */
function JenkinsParamInput({ parameter, value, onChange, readOnly }) {
  const type = parameter.type || "";
  const isBoolean = type.includes("Boolean");
  const choices = Array.isArray(parameter.choices) ? parameter.choices : [];
  const hasChoices = choices.length > 0;
  // An Active Choices parameter the orchestrator has no definition for: Jenkins' REST api gives
  // no choices for these, so the best available is a text box that says so.
  const isUnresolvedActiveChoice = !parameter.dynamic && /^(Cascade)?ChoiceParameter$/.test(type);
  const dependsOn = (parameter.referencedParameters || []).join(", ");

  const hint =
    [
      parameter.description,
      parameter.choicesError,
      isUnresolvedActiveChoice && !parameter.choicesError
        ? "Active Choices parameter with no bundled definition — type the value."
        : null,
    ]
      .filter(Boolean)
      .join(" · ") || undefined;

  if (parameter.dynamic && parameter.multiSelect) {
    return (
      <MultiSelectInput
        parameter={parameter}
        choices={choices}
        value={value}
        onChange={onChange}
        readOnly={readOnly}
        hint={hint}
      />
    );
  }

  if (parameter.dynamic) {
    // A stored value the current upstream picks no longer offer is kept and flagged, never
    // silently swapped — it may be a ${placeholder}, or the upstream change may be the mistake.
    const options =
      value && !choices.includes(value)
        ? [...choices, { value, label: `${value} (not offered for the current selection)` }]
        : choices;
    return (
      <Field label={parameter.name} hint={hint}>
        <Select
          value={value}
          disabled={readOnly || options.length === 0}
          onChange={onChange}
          options={options}
          placeholder={hasChoices ? "Select…" : `No choices yet — pick ${dependsOn || "the parameters above"} first`}
        />
      </Field>
    );
  }

  return (
    <Field label={parameter.name} hint={hint}>
      {isBoolean ? (
        <Toggle
          checked={value === true || value === "true"}
          disabled={readOnly}
          onChange={(checked) => onChange(String(checked))}
          label={value === "true" ? "true" : "false"}
        />
      ) : hasChoices ? (
        <Select value={value} disabled={readOnly} onChange={onChange} options={choices} />
      ) : type.includes("Text") ? (
        <Textarea value={value} disabled={readOnly} onChange={onChange} rows={3} placeholder={parameter.default || ""} />
      ) : (
        <Input value={value} disabled={readOnly} onChange={onChange} mono placeholder={parameter.default || ""} />
      )}
    </Field>
  );
}

/**
 * Checkbox list for a CHECKBOX / MULTI_SELECT Active Choices parameter. The value is the picked
 * choices comma-separated, which is how Active Choices itself submits them to the build.
 */
function MultiSelectInput({ parameter, choices, value, onChange, readOnly, hint }) {
  const picked = String(value || "")
    .split(",")
    .map((item) => item.trim())
    .filter(Boolean);
  const offPicklist = picked.filter((item) => !choices.includes(item));
  const toggle = (choice, checked) => {
    const next = checked ? [...picked, choice] : picked.filter((item) => item !== choice);
    onChange(next.join(","));
  };

  // Not a <Field>: that is a <label>, and a label wrapping several checkboxes misroutes clicks.
  return (
    <div>
      <div style={{ fontSize: 9, fontWeight: 700, letterSpacing: 1.6, color: "var(--text-muted)", marginBottom: 6 }}>
        {parameter.name.toUpperCase()}
      </div>
      {choices.length === 0 && offPicklist.length === 0 ? (
        <div style={{ fontSize: 11, color: "var(--text-faint)" }}>
          No choices yet — pick {(parameter.referencedParameters || []).join(", ") || "the parameters above"} first.
        </div>
      ) : (
        <div style={{ display: "flex", flexWrap: "wrap", gap: "6px 16px" }}>
          {[...choices, ...offPicklist].map((choice) => (
            <label
              key={choice}
              style={{ display: "flex", alignItems: "center", gap: 6, fontSize: 11, fontFamily: "var(--font-data)" }}
            >
              <input
                type="checkbox"
                checked={picked.includes(choice)}
                disabled={readOnly}
                onChange={(event) => toggle(choice, event.target.checked)}
              />
              <span style={{ color: choices.includes(choice) ? "var(--text)" : "var(--warning)" }}>
                {choice}
                {!choices.includes(choice) && " (not offered for the current selection)"}
              </span>
            </label>
          ))}
        </div>
      )}
      {hint && <div style={{ fontSize: 10, color: "var(--text-faint)", marginTop: 5, lineHeight: 1.5 }}>{hint}</div>}
    </div>
  );
}

function DbQueryFields({ node, setDb, readOnly, dbEngines }) {
  const engines = dbEngines?.engines || [];
  const selected = engines.find((engine) => engine.engine === node.dbQuery?.engine);
  const hosts = selected?.hosts || [];
  const engine = node.dbQuery?.engine;
  const host = node.dbQuery?.host;

  return (
    <>
      <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr 1fr", gap: 12 }}>
        <Field label="Engine">
          <Select
            value={node.dbQuery?.engine}
            disabled={readOnly}
            onChange={(value) => setDb({ engine: value, host: "" })}
            options={engines.map((engine) => ({ value: engine.engine, label: engine.label }))}
          />
        </Field>
        <Field
          label="Host"
          hint={hosts.length === 0 ? "No hosts configured for this engine yet." : `${hosts.length} configured`}
        >
          <Select
            value={node.dbQuery?.host}
            disabled={readOnly || hosts.length === 0}
            onChange={(value) => setDb({ host: value })}
            options={hosts}
            placeholder="Select a host"
          />
        </Field>
        <DatabaseField
          engine={engine}
          host={host}
          value={node.dbQuery?.database}
          readOnly={readOnly}
          onChange={(value) => setDb({ database: value })}
        />
      </div>

      <Field label="Query" hint="One statement. ${placeholders} resolve from the run's metadata.">
        <Textarea
          rows={4}
          value={node.dbQuery?.query}
          disabled={readOnly}
          onChange={(value) => setDb({ query: value })}
          placeholder="UPDATE feature_flag SET enabled = 1 WHERE name = 'new_checkout';"
        />
      </Field>

      <Toggle
        checked={!!node.dbQuery?.readOnly}
        disabled={readOnly}
        onChange={(value) => setDb({ readOnly: value })}
        label="Read-only connection (the server rejects writes — use for verification queries)"
      />

      {dbEngines && dbEngines.credentialsConfigured === false && (
        <div style={{ fontSize: 10.5, color: "var(--warning)", lineHeight: 1.6 }}>
          No shared database credential is configured on the server
          (<code>orchestrator.db.username</code>), so query nodes will fail at run time.
        </div>
      )}
    </>
  );
}

// One lookup per engine+host for the page's lifetime: every query node on the same host would
// otherwise open its own connection just to fill a dropdown. Failures are not cached, so
// "Retry" (or picking the host again) actually retries.
const databaseLookups = new Map();

function lookupDatabases(engine, host, refresh) {
  const key = `${engine}|${host}`;
  if (refresh) databaseLookups.delete(key);
  if (!databaseLookups.has(key)) {
    databaseLookups.set(
      key,
      api.dbDatabases(engine, host).catch((error) => {
        databaseLookups.delete(key);
        throw error;
      }),
    );
  }
  return databaseLookups.get(key);
}

/**
 * Database select, filled from the chosen host. A value the host does not list (a database
 * dropped since, or a ${placeholder}) is kept and flagged rather than cleared, and when the host
 * cannot be listed the field falls back to free text so a flow can still be edited. Read-only
 * views just show the value — no connection is opened to render it.
 */
function DatabaseField({ engine, host, value, readOnly, onChange }) {
  const [databases, setDatabases] = useState(null);
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    setDatabases(null);
    setError("");
    if (readOnly || !engine || !host) return undefined;
    let cancelled = false;
    setLoading(true);
    lookupDatabases(engine, host, attempt > 0)
      .then((names) => !cancelled && setDatabases(names || []))
      .catch((e) => !cancelled && setError(e.message))
      .finally(() => !cancelled && setLoading(false));
    return () => {
      cancelled = true;
    };
  }, [engine, host, attempt, readOnly]);

  const defaultHint = "Optional for MySQL/Aurora; PostgreSQL defaults to postgres.";
  const retry = (
    <span
      onClick={(event) => {
        event.preventDefault();
        setAttempt((n) => n + 1);
      }}
      style={{ color: "var(--accent)", cursor: "pointer", marginLeft: 6 }}
    >
      {error ? "Retry" : "Refresh"}
    </span>
  );

  if (readOnly) {
    return (
      <Field label="Database">
        <Input value={value} disabled mono />
      </Field>
    );
  }

  if (error || !host) {
    return (
      <Field
        label="Database"
        hint={
          error ? (
            <span style={{ color: "var(--warning)" }}>
              Could not list databases — type one instead. {error}
              {retry}
            </span>
          ) : (
            "Pick a host to list its databases."
          )
        }
      >
        <Input value={value} disabled={!host} onChange={onChange} mono />
      </Field>
    );
  }

  const options = databases || [];
  const unlisted = value && databases && !options.includes(value);

  return (
    <Field
      label="Database"
      hint={
        loading ? (
          "Loading databases…"
        ) : unlisted ? (
          <span style={{ color: "var(--warning)" }}>
            "{value}" is not on this host{value.includes("${") ? " (a placeholder — resolved at run time)" : ""}.
            {retry}
          </span>
        ) : (
          <span>
            {defaultHint}
            {retry}
          </span>
        )
      }
    >
      <Select
        value={value}
        disabled={loading}
        onChange={onChange}
        options={unlisted ? [value, ...options] : options}
        placeholder={loading ? "Loading…" : "(none)"}
      />
    </Field>
  );
}
