import { useCallback, useEffect, useRef, useState } from "react";
import { api } from "../api.js";
import { Banner, Btn, Card, Mono, Pill, Spinner, Textarea } from "./Shared.jsx";
import NodeEditor from "./NodeEditor.jsx";
import {
  LOG_COLORS,
  STAGES,
  formatClock,
  formatDuration,
  formatTime,
  nodeTypeIcon,
  statusColor,
  statusLabel,
} from "../model.js";

const LIVE_STATUSES = ["PENDING_APPROVAL", "APPROVED", "RUNNING", "PAUSED"];

/**
 * One release: its nodes grouped by stage, each node's request and captured response, the log, and
 * the actions available to a release manager.
 *
 * Polling is adaptive — every 2s while the run can still change, every 30s once it has settled —
 * because the interesting case is watching a live deployment and the common case is reading a
 * finished one.
 */
export default function ExecutionDetail({ executionId, user, onNavigate }) {
  const canRelease = user.role === "RELEASE_MANAGER";

  const [execution, setExecution] = useState(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState("");
  const [comment, setComment] = useState("");
  const [expanded, setExpanded] = useState({});
  // Node repair: which node is open in the editor, and its working copy.
  const [editingNodeId, setEditingNodeId] = useState(null);
  const [draftNode, setDraftNode] = useState(null);
  // The designer's reference data is only needed once somebody actually repairs a node, so it is
  // fetched on demand rather than on every view of a finished release.
  const [refData, setRefData] = useState(null);
  const [jobParams, setJobParams] = useState({});
  const logRef = useRef(null);
  const pinnedToBottom = useRef(true);
  // Read by the poll loop, which must not re-subscribe every time the editor opens.
  const editingNodeIdRef = useRef(null);
  editingNodeIdRef.current = editingNodeId;

  useEffect(() => {
    let cancelled = false;
    let timer = null;

    const load = async () => {
      try {
        // Polling would replace `execution` underneath an open editor and throw away whatever the
        // operator has typed, so hold off while one is open. A stopped release is not changing
        // anyway, which is the only state a node can be edited in.
        if (editingNodeIdRef.current) {
          timer = setTimeout(load, 2000);
          return;
        }
        const detail = await api.execution(executionId);
        if (cancelled) return;
        setExecution(detail);
        timer = setTimeout(load, LIVE_STATUSES.includes(detail.status) ? 2000 : 30000);
      } catch (e) {
        if (!cancelled) {
          setError(e.message);
          timer = setTimeout(load, 15000);
        }
      }
    };
    load();

    return () => {
      cancelled = true;
      if (timer) clearTimeout(timer);
    };
  }, [executionId]);

  // Follow the log as it grows, but stop following the moment the reader scrolls up — yanking
  // somebody back to the bottom while they are reading an error is maddening.
  useEffect(() => {
    const pane = logRef.current;
    if (pane && pinnedToBottom.current) pane.scrollTop = pane.scrollHeight;
  }, [execution?.logs?.length]);

  const loadRefData = useCallback(() => {
    if (refData) return;
    Promise.all([api.jenkinsJobs({ quiet: true }).catch(() => []), api.dbEngines().catch(() => null)]).then(
      ([jenkinsJobs, dbEngines]) => setRefData({ jenkinsJobs: jenkinsJobs || [], dbEngines }),
    );
  }, [refData]);

  const loadJobParams = useCallback((jobName) => {
    if (!jobName) return;
    setJobParams((current) => {
      if (jobName in current) return current;
      api
        .jobParameters(jobName)
        .then((params) => setJobParams((next) => ({ ...next, [jobName]: params || [] })))
        .catch(() => setJobParams((next) => ({ ...next, [jobName]: [] })));
      return { ...current, [jobName]: undefined };
    });
  }, []);

  /** The node's spec as this run will execute it — from the run's snapshot, not the flow. */
  const specFor = (nodeId) => {
    for (const stage of execution?.definition?.stages || []) {
      for (const group of stage.groups || []) {
        for (const node of group.nodes || []) {
          if (node.id === nodeId) return node;
        }
      }
    }
    return null;
  };

  const openEditor = (nodeId) => {
    loadRefData();
    const spec = specFor(nodeId);
    if (!spec) {
      setError("This node is not in the run's definition snapshot, so it cannot be edited.");
      return;
    }
    // Deep copy so cancelling leaves the displayed run untouched.
    setDraftNode(JSON.parse(JSON.stringify(spec)));
    setEditingNodeId(nodeId);
    setExpanded((current) => ({ ...current, [nodeId]: true }));
  };

  const closeEditor = () => {
    setEditingNodeId(null);
    setDraftNode(null);
  };

  const saveNode = async (retryNow) => {
    setBusy(retryNow ? "save-retry" : "save");
    setError("");
    try {
      setExecution(await api.editNode(executionId, editingNodeId, { node: draftNode, comment, retryNow }));
      setComment("");
      closeEditor();
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy("");
    }
  };

  const nodeAction = async (nodeId, action, confirmText) => {
    if (confirmText && !window.confirm(confirmText)) return;
    setBusy(`${action}:${nodeId}`);
    setError("");
    try {
      setExecution(await api.nodeAction(executionId, nodeId, action, { comment }));
      setComment("");
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy("");
    }
  };

  const act = async (action, confirmText) => {
    if (confirmText && !window.confirm(confirmText)) return;
    setBusy(action);
    setError("");
    try {
      const updated = await api.decide(executionId, action, { comment });
      setComment("");
      // A rollback creates a *new* run; follow it rather than showing the parent again.
      if (action === "rollback" && updated.id !== executionId) {
        onNavigate({ view: "execution", executionId: updated.id });
        return;
      }
      setExecution(updated);
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy("");
    }
  };

  if (!execution) {
    return error ? (
      <Banner kind="error">{error}</Banner>
    ) : (
      <div style={{ display: "flex", gap: 10, alignItems: "center", color: "var(--text-muted)", fontSize: 13 }}>
        <Spinner /> Loading release…
      </div>
    );
  }

  // A node can only be repaired while the release is stopped — the backend enforces this too.
  const canRepair =
    canRelease && !["RUNNING", "SUCCESS"].includes(execution.status);

  const nodesByStage = STAGES.map((stage) => ({
    ...stage,
    nodes: (execution.nodes || []).filter((node) => node.stage === stage.id),
  })).filter((stage) => stage.nodes.length > 0);

  return (
    <>
      <div style={{ display: "flex", alignItems: "flex-start", gap: 16, marginBottom: 20 }}>
        <div style={{ flex: 1 }}>
          <div style={{ display: "flex", alignItems: "center", gap: 10, marginBottom: 8 }}>
            <div style={{ fontFamily: "var(--font-display)", fontSize: 19, fontWeight: 700 }}>
              {execution.flowName}
            </div>
            <Pill color={statusColor(execution.status)}>{statusLabel(execution.status)}</Pill>
            {execution.executionType === "ROLLBACK" && <Pill color="var(--warning)">Rollback</Pill>}
            {execution.environment && <Pill color="var(--accent)">{execution.environment}</Pill>}
          </div>
          <Mono style={{ color: "var(--text-faint)", fontSize: 11.5 }}>
            {execution.id} · flow v{execution.flowVersion} · attempt {execution.attempt} · triggered by{" "}
            {execution.triggeredBy}
            {execution.approvedBy ? ` · approved by ${execution.approvedBy}` : ""}
          </Mono>
          {execution.parentExecutionId && (
            <div style={{ fontSize: 11.5, marginTop: 6 }}>
              Undoing{" "}
              <a
                href="#"
                onClick={(event) => {
                  event.preventDefault();
                  onNavigate({ view: "execution", executionId: execution.parentExecutionId });
                }}
              >
                {execution.parentExecutionId}
              </a>
            </div>
          )}
        </div>
        <Btn kind="ghost" onClick={() => onNavigate({ view: "executions" })}>
          ← Releases
        </Btn>
      </div>

      {error && (
        <div style={{ marginBottom: 16 }}>
          <Banner kind="error" onDismiss={() => setError("")}>
            {error}
          </Banner>
        </div>
      )}

      {execution.status === "PENDING_APPROVAL" && (
        <div style={{ marginBottom: 16 }}>
          <Banner kind="warning">
            {canRelease
              ? "This release is waiting for your approval. Nothing has run yet."
              : "This release is waiting for a release manager to approve it. Nothing has run yet."}
          </Banner>
        </div>
      )}
      {execution.status === "PAUSED" && (
        <div style={{ marginBottom: 16 }}>
          <Banner kind="warning">
            Held at a manual gate. {canRelease ? "Resume when you are ready to continue." : "A release manager must resume it."}
          </Banner>
        </div>
      )}
      {execution.status === "FAILED" && (
        <div style={{ marginBottom: 16 }}>
          <Banner kind="error">
            A node failed and the release stopped. Retrying re-runs only the failed nodes — anything
            that already succeeded is left alone.
          </Banner>
        </div>
      )}

      {canRelease && !["SUCCESS", "REJECTED", "CANCELLED"].includes(execution.status) && (
        <Card style={{ marginBottom: 20 }}>
          <div style={{ display: "flex", gap: 10, alignItems: "flex-end", flexWrap: "wrap" }}>
            <div style={{ flex: 1, minWidth: 240 }}>
              <div
                style={{ fontSize: 10, fontWeight: 700, letterSpacing: 1.6, color: "var(--text-muted)", marginBottom: 6 }}
              >
                COMMENT (RECORDED WITH THE DECISION)
              </div>
              <Textarea rows={2} value={comment} onChange={setComment} placeholder="Optional" />
            </div>
            <div style={{ display: "flex", gap: 8, flexWrap: "wrap" }}>
              {execution.status === "PENDING_APPROVAL" && (
                <>
                  <Btn kind="success" onClick={() => act("approve")} disabled={!!busy}>
                    {busy === "approve" ? "Approving…" : "Approve & start"}
                  </Btn>
                  <Btn kind="danger" onClick={() => act("reject")} disabled={!!busy}>
                    Reject
                  </Btn>
                </>
              )}
              {execution.status === "PAUSED" && (
                <Btn kind="success" onClick={() => act("resume")} disabled={!!busy}>
                  {busy === "resume" ? "Resuming…" : "Resume"}
                </Btn>
              )}
              {execution.status === "FAILED" && (
                <Btn kind="primary" onClick={() => act("retry")} disabled={!!busy}>
                  {busy === "retry" ? "Retrying…" : "Retry failed nodes"}
                </Btn>
              )}
              {["APPROVED", "RUNNING", "PAUSED", "PENDING_APPROVAL"].includes(execution.status) && (
                <Btn
                  kind="warning"
                  onClick={() => act("cancel", "Cancel this release? A node already in flight will still finish.")}
                  disabled={!!busy}
                >
                  Cancel
                </Btn>
              )}
              {execution.rollbackAvailable && ["FAILED", "SUCCESS"].includes(execution.status) && (
                <Btn
                  kind="danger"
                  onClick={() =>
                    act("rollback", "Prepare a rollback of this release? It will need approval before it runs.")
                  }
                  disabled={!!busy}
                >
                  {busy === "rollback" ? "Preparing…" : "Roll back"}
                </Btn>
              )}
            </div>
          </div>
        </Card>
      )}

      {execution.metadata && Object.keys(execution.metadata).length > 0 && (
        <Card style={{ marginBottom: 18 }}>
          <div style={{ fontSize: 10, fontWeight: 700, letterSpacing: 1.6, color: "var(--text-muted)", marginBottom: 10 }}>
            RUN VALUES
          </div>
          <div style={{ display: "flex", gap: 20, flexWrap: "wrap" }}>
            {Object.entries(execution.metadata).map(([key, value]) => (
              <div key={key}>
                <Mono style={{ color: "var(--text-faint)", fontSize: 10.5 }}>{key}</Mono>
                <div style={{ fontFamily: "var(--font-data)", fontSize: 12.5 }}>{value || "—"}</div>
              </div>
            ))}
          </div>
        </Card>
      )}

      <div style={{ display: "grid", gridTemplateColumns: "minmax(0, 1.35fr) minmax(0, 1fr)", gap: 18 }}>
        <div style={{ display: "grid", gap: 14, alignContent: "start" }}>
          {nodesByStage.map((stage) => (
            <Card key={stage.id} style={{ borderLeft: `3px solid ${stage.color}` }}>
              <div style={{ display: "flex", alignItems: "center", gap: 10, marginBottom: 14 }}>
                <div style={{ fontFamily: "var(--font-display)", fontSize: 13, fontWeight: 700, color: stage.color }}>
                  {stage.label}
                </div>
                {execution.currentStage === stage.id && !execution.status.match(/SUCCESS|FAILED|REJECTED|CANCELLED/) && (
                  <Pill color="var(--accent)">Current</Pill>
                )}
              </div>

              <div style={{ display: "grid", gap: 8 }}>
                {stage.nodes.map((node) => (
                  <NodeRow
                    key={node.id ?? node.nodeId}
                    node={node}
                    expanded={!!expanded[node.nodeId]}
                    onToggle={() => setExpanded({ ...expanded, [node.nodeId]: !expanded[node.nodeId] })}
                    canRepair={canRepair}
                    busy={busy}
                    editing={editingNodeId === node.nodeId}
                    draftNode={editingNodeId === node.nodeId ? draftNode : null}
                    onDraftChange={setDraftNode}
                    onEdit={() => openEditor(node.nodeId)}
                    onCancelEdit={closeEditor}
                    onSave={saveNode}
                    onSkip={() =>
                      nodeAction(node.nodeId, "skip",
                        `Skip "${node.nodeName}"? The release will continue past it without running it.`)
                    }
                    onReset={() => nodeAction(node.nodeId, "reset")}
                    refData={refData}
                    jobParams={jobParams}
                    onLoadJobParams={loadJobParams}
                  />
                ))}
              </div>
            </Card>
          ))}
        </div>

        <Card style={{ padding: 0, overflow: "hidden", alignSelf: "start", position: "sticky", top: 90 }}>
          <div
            style={{
              padding: "12px 16px",
              borderBottom: "1px solid var(--border)",
              display: "flex",
              alignItems: "center",
              gap: 10,
            }}
          >
            <div style={{ fontSize: 12, fontWeight: 700, letterSpacing: 1.4, color: "var(--text-muted)" }}>
              EXECUTION LOG
            </div>
            {execution.status === "RUNNING" && <Spinner />}
            <div style={{ flex: 1 }} />
            <Mono style={{ color: "var(--text-faint)", fontSize: 10.5 }}>{execution.logs?.length || 0} lines</Mono>
          </div>

          <div
            ref={logRef}
            onScroll={(event) => {
              const pane = event.currentTarget;
              pinnedToBottom.current = pane.scrollHeight - pane.scrollTop - pane.clientHeight < 40;
            }}
            style={{ maxHeight: "62vh", overflow: "auto", padding: "12px 16px", background: "var(--bg)" }}
          >
            {(execution.logs || []).length === 0 ? (
              <div style={{ fontSize: 12, color: "var(--text-faint)" }}>Nothing logged yet.</div>
            ) : (
              (execution.logs || []).map((line) => (
                <div
                  key={line.id}
                  style={{
                    display: "flex",
                    gap: 10,
                    fontFamily: "var(--font-data)",
                    fontSize: 11.5,
                    lineHeight: 1.75,
                    color: LOG_COLORS[line.level] || "var(--text-muted)",
                  }}
                >
                  <span style={{ color: "var(--text-faint)", flexShrink: 0 }}>{formatClock(line.createdAt)}</span>
                  <span style={{ whiteSpace: "pre-wrap", wordBreak: "break-word" }}>{line.message}</span>
                </div>
              ))
            )}
          </div>

          {execution.approvals?.length > 0 && (
            <div style={{ borderTop: "1px solid var(--border)", padding: "12px 16px" }}>
              <div
                style={{ fontSize: 10, fontWeight: 700, letterSpacing: 1.6, color: "var(--text-muted)", marginBottom: 10 }}
              >
                DECISION TRAIL
              </div>
              <div style={{ display: "grid", gap: 7 }}>
                {execution.approvals.map((approval) => (
                  <div key={approval.id} style={{ fontSize: 11.5, color: "var(--text-muted)", lineHeight: 1.6 }}>
                    <Pill color="var(--text-muted)" style={{ marginRight: 8 }}>
                      {approval.action}
                    </Pill>
                    {approval.actorEmail} · {formatTime(approval.createdAt)}
                    {approval.comment && (
                      <div style={{ color: "var(--text-faint)", paddingLeft: 4 }}>“{approval.comment}”</div>
                    )}
                  </div>
                ))}
              </div>
            </div>
          )}
        </Card>
      </div>
    </>
  );
}

/**
 * One node's row, expanding to show exactly what was sent and what came back — and, for a node that
 * failed, to repair or skip it without discarding the stages that already succeeded.
 */
function NodeRow({
  node,
  expanded,
  onToggle,
  canRepair,
  busy,
  editing,
  draftNode,
  onDraftChange,
  onEdit,
  onCancelEdit,
  onSave,
  onSkip,
  onReset,
  refData,
  jobParams,
  onLoadJobParams,
}) {
  const color = statusColor(node.status);
  // A succeeded node is deliberately not repairable: changing it would misrepresent what this
  // release actually did to production.
  const repairable = canRepair && ["FAILED", "PENDING", "FAILED_IGNORED"].includes(node.status);
  const resettable = canRepair && ["SKIPPED", "FAILED", "FAILED_IGNORED"].includes(node.status);

  return (
    <div
      style={{
        border: `1px solid ${editing ? "var(--accent)" : "var(--border)"}`,
        borderRadius: 8,
        background: "var(--panel-raised)",
      }}
    >
      <div
        onClick={onToggle}
        style={{ display: "flex", alignItems: "center", gap: 10, padding: "10px 12px", cursor: "pointer" }}
      >
        <span style={{ color: "var(--text-muted)", fontSize: 11 }}>{expanded ? "▾" : "▸"}</span>
        <div
          className={node.status === "RUNNING" ? "running" : undefined}
          style={{ width: 7, height: 7, borderRadius: "50%", background: color, flexShrink: 0 }}
        />
        <span style={{ fontSize: 13 }}>{nodeTypeIcon(node.nodeType)}</span>
        <div style={{ flex: 1, minWidth: 0 }}>
          <div style={{ fontSize: 13, fontWeight: 600, overflow: "hidden", textOverflow: "ellipsis" }}>
            {node.nodeName || node.nodeId}
          </div>
          <Mono style={{ color: "var(--text-faint)", fontSize: 10.5 }}>
            {node.groupName} · {node.nodeType}
            {node.attempt > 1 ? ` · attempt ${node.attempt}` : ""}
          </Mono>
        </div>
        {node.durationMs != null && (
          <Mono style={{ color: "var(--text-faint)", fontSize: 11 }}>{formatDuration(node.durationMs)}</Mono>
        )}

        {!editing && repairable && (
          <div onClick={(event) => event.stopPropagation()} style={{ display: "flex", gap: 6 }}>
            <Btn small onClick={onEdit} title="Fix this node and run it again">
              Edit
            </Btn>
            <Btn
              kind="warning"
              small
              onClick={onSkip}
              disabled={busy?.startsWith("skip:")}
              title="Continue the release without running this node"
            >
              Skip
            </Btn>
          </div>
        )}
        {!editing && !repairable && resettable && (
          <div onClick={(event) => event.stopPropagation()}>
            <Btn small onClick={onReset} title="Queue this node again">
              Un-skip
            </Btn>
          </div>
        )}
        <Pill color={color}>{statusLabel(node.status)}</Pill>
      </div>

      {editing && (
        <div style={{ borderTop: "1px solid var(--accent)", padding: 12, display: "grid", gap: 12 }}>
          <Banner kind="info">
            Editing this node changes it for <strong>this release only</strong>. The flow itself is
            untouched, so fix it there too if the next release needs the same change. The edit is
            recorded in the log and the audit trail.
          </Banner>

          {draftNode && refData ? (
            <NodeEditor
              node={draftNode}
              onChange={onDraftChange}
              onRemove={onCancelEdit}
              onMove={() => {}}
              readOnly={false}
              jenkinsJobs={refData.jenkinsJobs}
              onLoadJobParams={onLoadJobParams}
              jobParams={jobParams}
              dbEngines={refData.dbEngines}
            />
          ) : (
            <div style={{ display: "flex", gap: 10, alignItems: "center", color: "var(--text-muted)", fontSize: 13 }}>
              <Spinner /> Loading job and host lists…
            </div>
          )}

          <div style={{ display: "flex", gap: 8, justifyContent: "flex-end" }}>
            <Btn kind="ghost" onClick={onCancelEdit}>
              Cancel
            </Btn>
            <Btn onClick={() => onSave(false)} disabled={!draftNode || !!busy}>
              {busy === "save" ? "Saving…" : "Save only"}
            </Btn>
            <Btn kind="primary" onClick={() => onSave(true)} disabled={!draftNode || !!busy}>
              {busy === "save-retry" ? "Saving…" : "Save & retry release"}
            </Btn>
          </div>
        </div>
      )}

      {expanded && (
        <div style={{ borderTop: "1px solid var(--border)", padding: 12, display: "grid", gap: 12 }}>
          {node.errorMessage && (
            <Banner kind="error">{node.errorMessage}</Banner>
          )}

          {node.externalRef && (
            <div style={{ fontSize: 11.5 }}>
              <span style={{ color: "var(--text-faint)" }}>Target: </span>
              {node.externalRef.startsWith("http") ? (
                <a href={node.externalRef} target="_blank" rel="noreferrer">
                  {node.externalRef}
                </a>
              ) : (
                <Mono>{node.externalRef}</Mono>
              )}
            </div>
          )}

          {node.request && <Block label="Request" content={node.request} />}
          {node.response && <Block label="Response" content={node.response} />}

          {!node.request && !node.response && !node.errorMessage && (
            <div style={{ fontSize: 12, color: "var(--text-faint)" }}>
              {node.status === "PENDING" ? "Not run yet." : "Nothing captured for this node."}
            </div>
          )}

          <Mono style={{ color: "var(--text-faint)", fontSize: 10.5 }}>
            {node.startedAt ? `started ${formatTime(node.startedAt)}` : ""}
            {node.finishedAt ? ` · finished ${formatTime(node.finishedAt)}` : ""}
          </Mono>
        </div>
      )}
    </div>
  );
}

function Block({ label, content }) {
  return (
    <div>
      <div style={{ fontSize: 10, fontWeight: 700, letterSpacing: 1.6, color: "var(--text-muted)", marginBottom: 6 }}>
        {label.toUpperCase()}
      </div>
      <pre
        style={{
          margin: 0,
          background: "var(--bg)",
          border: "1px solid var(--rail)",
          borderRadius: 6,
          padding: 12,
          fontSize: 11.5,
          lineHeight: 1.65,
          color: "var(--text)",
          maxHeight: 320,
          overflow: "auto",
        }}
      >
        {content}
      </pre>
    </div>
  );
}
