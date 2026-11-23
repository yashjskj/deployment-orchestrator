import { useEffect, useState } from "react";
import { api } from "../api.js";
import { Banner, Btn, Card, Empty, Field, Input, Modal, Mono, Pill, SectionTitle, Spinner, Textarea } from "./Shared.jsx";
import { formatTime } from "../model.js";

/** All designed flows, with the actions each role is allowed to take on them. */
export default function FlowList({ user, onNavigate }) {
  const canEdit = user.role === "SRE" || user.role === "RELEASE_MANAGER";
  const canRelease = user.role === "RELEASE_MANAGER";

  const [flows, setFlows] = useState(null);
  const [error, setError] = useState("");
  const [triggering, setTriggering] = useState(null);
  const [cloning, setCloning] = useState(null);

  const load = () =>
    api
      .flows()
      .then(setFlows)
      .catch((e) => setError(e.message));

  useEffect(() => {
    load();
  }, []);

  const remove = async (flow) => {
    if (!window.confirm(`Delete "${flow.name}"? Past runs of it are kept.`)) return;
    try {
      await api.deleteFlow(flow.id);
      load();
    } catch (e) {
      setError(e.message);
    }
  };

  if (!flows && !error) {
    return (
      <div style={{ display: "flex", gap: 10, alignItems: "center", color: "var(--text-muted)", fontSize: 13 }}>
        <Spinner /> Loading release flows…
      </div>
    );
  }

  return (
    <>
      <SectionTitle
        title="Release flows"
        desc="Each flow is a pre-deployment, deployment and post-deployment sequence of Jenkins jobs, queries and HTTP calls."
        right={
          canEdit && (
            <Btn kind="primary" onClick={() => onNavigate({ view: "designer", flowId: null })}>
              + New flow
            </Btn>
          )
        }
      />

      {error && (
        <div style={{ marginBottom: 16 }}>
          <Banner kind="error" onDismiss={() => setError("")}>
            {error}
          </Banner>
        </div>
      )}

      {flows?.length === 0 ? (
        <Empty>
          No release flows yet.
          {canEdit ? " Create one to get started." : " An SRE or release manager can create the first one."}
        </Empty>
      ) : (
        <div style={{ display: "grid", gap: 12 }}>
          {(flows || []).map((flow) => (
            <Card key={flow.id} hover style={{ display: "flex", alignItems: "center", gap: 18 }}>
              <div style={{ flex: 1, minWidth: 0 }}>
                <div style={{ display: "flex", alignItems: "center", gap: 10, marginBottom: 6 }}>
                  <span style={{ fontSize: 13.5, fontWeight: 600 }}>{flow.name}</span>
                  <Pill
                    color={
                      flow.status === "ACTIVE"
                        ? "var(--success)"
                        : flow.status === "DRAFT"
                          ? "var(--warning)"
                          : "var(--text-faint)"
                    }
                  >
                    {flow.status}
                  </Pill>
                  {flow.environment && <Pill color="var(--accent)">{flow.environment}</Pill>}
                </div>
                {flow.description && (
                  <div style={{ fontSize: 12.5, color: "var(--text-muted)", marginBottom: 6 }}>{flow.description}</div>
                )}
                <Mono style={{ color: "var(--text-faint)", fontSize: 11 }}>
                  v{flow.version} · {flow.nodeCount} node{flow.nodeCount === 1 ? "" : "s"} · updated{" "}
                  {formatTime(flow.updatedAt)}
                  {flow.updatedBy ? ` by ${flow.updatedBy}` : ""}
                </Mono>
              </div>

              <div style={{ display: "flex", gap: 8, flexWrap: "wrap", justifyContent: "flex-end" }}>
                <Btn
                  small
                  onClick={() => onNavigate({ view: "diagram", flowId: flow.id })}
                  disabled={flow.nodeCount === 0}
                  title={
                    flow.nodeCount === 0
                      ? "Nothing in this flow to draw yet"
                      : "See the stages, steps and nodes as a diagram"
                  }
                >
                  Diagram
                </Btn>
                <Btn small onClick={() => onNavigate({ view: "executions", flowId: flow.id })}>
                  Runs
                </Btn>
                <Btn small onClick={() => onNavigate({ view: "designer", flowId: flow.id })}>
                  {canEdit ? "Edit" : "View"}
                </Btn>
                {canRelease && (
                  <Btn
                    kind="primary"
                    small
                    onClick={() => setTriggering(flow)}
                    disabled={flow.status !== "ACTIVE"}
                    title={flow.status === "ACTIVE" ? "Start a release" : "Mark the flow ACTIVE to trigger it"}
                  >
                    Trigger
                  </Btn>
                )}
                {canEdit && (
                  <Btn small onClick={() => setCloning(flow)} title="Copy this flow under a new name">
                    Clone
                  </Btn>
                )}
                {canEdit && (
                  <Btn kind="danger" small onClick={() => remove(flow)}>
                    Delete
                  </Btn>
                )}
              </div>
            </Card>
          ))}
        </div>
      )}

      {triggering && (
        <TriggerDialog
          flow={triggering}
          onClose={() => setTriggering(null)}
          onTriggered={(execution) => {
            setTriggering(null);
            onNavigate({ view: "execution", executionId: execution.id });
          }}
        />
      )}

      {cloning && (
        <CloneDialog
          flow={cloning}
          existingNames={(flows || []).map((flow) => flow.name.toLowerCase())}
          onClose={() => setCloning(null)}
          onCloned={(created) => {
            setCloning(null);
            onNavigate({ view: "designer", flowId: created.id });
          }}
        />
      )}
    </>
  );
}

/**
 * Clone dialog.
 *
 * Only the identity is asked for here — name, description, environment. The definition is copied
 * as-is by the server and the clone opens in the designer as a DRAFT, which is where node-level
 * renaming (hosts, jobs, metadata) belongs.
 */
function CloneDialog({ flow, existingNames, onClose, onCloned }) {
  const [name, setName] = useState(`${flow.name} (copy)`);
  const [description, setDescription] = useState(flow.description || "");
  const [environment, setEnvironment] = useState(flow.environment || "");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const trimmed = name.trim();
  const taken = existingNames.includes(trimmed.toLowerCase());

  const submit = async () => {
    setBusy(true);
    setError("");
    try {
      onCloned(await api.cloneFlow(flow.id, { name: trimmed, description, environment }));
    } catch (e) {
      setError(e.message);
      setBusy(false);
    }
  };

  return (
    <Modal onClose={onClose}>
      <div style={{ fontFamily: "var(--font-display)", fontSize: 15, fontWeight: 700, marginBottom: 6 }}>
        Clone {flow.name}
      </div>
      <div style={{ fontSize: 12, color: "var(--text-muted)", marginBottom: 18, lineHeight: 1.6 }}>
        Copies version {flow.version} ({flow.nodeCount} node{flow.nodeCount === 1 ? "" : "s"}) into a new DRAFT
        flow and opens it in the designer.
      </div>

      {error && (
        <div style={{ marginBottom: 14 }}>
          <Banner kind="error" onDismiss={() => setError("")}>
            {error}
          </Banner>
        </div>
      )}

      <div style={{ display: "grid", gap: 12 }}>
        <Field label="Name" hint={taken ? "A release flow with this name already exists." : undefined}>
          <Input value={name} onChange={setName} />
        </Field>
        <Field label="Environment">
          <Input value={environment} onChange={setEnvironment} placeholder="e.g. prod" />
        </Field>
        <Field label="Description">
          <Textarea rows={2} value={description} onChange={setDescription} />
        </Field>
      </div>

      <div style={{ display: "flex", justifyContent: "flex-end", gap: 8, marginTop: 22 }}>
        <Btn kind="ghost" onClick={onClose}>
          Cancel
        </Btn>
        <Btn kind="primary" onClick={submit} disabled={busy || !trimmed || taken}>
          {busy ? "Cloning…" : "Clone & edit"}
        </Btn>
      </div>
    </Modal>
  );
}

/**
 * Trigger dialog.
 *
 * Placeholder values are collected here rather than baked into the flow, which is what lets one
 * flow serve every release. Self-approval is offered because a release manager is the approver
 * anyway — making them approve their own trigger in a second click would be theatre — but it is
 * off by default and recorded as a self-approval either way.
 */
function TriggerDialog({ flow, onClose, onTriggered }) {
  const [metadata, setMetadata] = useState({});
  const [comment, setComment] = useState("");
  const [autoApprove, setAutoApprove] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [defaults, setDefaults] = useState(null);

  useEffect(() => {
    api
      .flow(flow.id)
      .then((loaded) => {
        const seeds = loaded.definition?.metadata || {};
        setDefaults(seeds);
        setMetadata({ ...seeds });
      })
      .catch((e) => setError(e.message));
  }, [flow.id]);

  const submit = async () => {
    setBusy(true);
    setError("");
    try {
      onTriggered(await api.trigger(flow.id, { comment, metadata, autoApprove }));
    } catch (e) {
      setError(e.message);
      setBusy(false);
    }
  };

  return (
    <Modal onClose={onClose}>
      <div style={{ fontFamily: "var(--font-display)", fontSize: 15, fontWeight: 700, marginBottom: 6 }}>
        Trigger {flow.name}
      </div>
      <div style={{ fontSize: 12, color: "var(--text-muted)", marginBottom: 18, lineHeight: 1.6 }}>
        Version {flow.version} will be snapshotted onto this run, so later edits to the flow cannot
        change what it does.
      </div>

      {error && (
        <div style={{ marginBottom: 14 }}>
          <Banner kind="error" onDismiss={() => setError("")}>
            {error}
          </Banner>
        </div>
      )}

      {defaults && Object.keys(defaults).length > 0 && (
        <div style={{ display: "grid", gap: 10, marginBottom: 16 }}>
          <div style={{ fontSize: 10, fontWeight: 700, letterSpacing: 1.6, color: "var(--text-muted)" }}>
            PLACEHOLDER VALUES FOR THIS RUN
          </div>
          {Object.keys(defaults).map((key) => (
            <Field key={key} label={key}>
              <Input
                mono
                value={metadata[key] ?? ""}
                onChange={(value) => setMetadata({ ...metadata, [key]: value })}
              />
            </Field>
          ))}
        </div>
      )}

      <Field label="Comment" style={{ marginBottom: 16 }}>
        <Textarea rows={2} value={comment} onChange={setComment} placeholder="Ticket, reason, anything worth recording" />
      </Field>

      <label style={{ display: "flex", alignItems: "center", gap: 8, fontSize: 12, color: "var(--text-muted)" }}>
        <input
          type="checkbox"
          checked={autoApprove}
          onChange={(event) => setAutoApprove(event.target.checked)}
          style={{ accentColor: "var(--accent)" }}
        />
        Approve immediately and start (recorded as a self-approval)
      </label>

      <div style={{ display: "flex", justifyContent: "flex-end", gap: 8, marginTop: 22 }}>
        <Btn kind="ghost" onClick={onClose}>
          Cancel
        </Btn>
        <Btn kind="primary" onClick={submit} disabled={busy}>
          {busy ? "Creating…" : autoApprove ? "Approve & start" : "Create run"}
        </Btn>
      </div>
    </Modal>
  );
}
