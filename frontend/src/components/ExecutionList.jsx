import { useEffect, useState } from "react";
import { api } from "../api.js";
import { Banner, Card, Empty, Mono, Pill, SectionTitle, Spinner } from "./Shared.jsx";
import { formatTime, statusColor, statusLabel } from "../model.js";

/** Release history, newest first. Polls while anything is still in flight. */
export default function ExecutionList({ flowId, onNavigate }) {
  const [executions, setExecutions] = useState(null);
  const [error, setError] = useState("");

  useEffect(() => {
    let cancelled = false;
    let timer = null;

    const load = async () => {
      try {
        const rows = await api.executions(flowId, 100);
        if (cancelled) return;
        setExecutions(rows);
        // Only keep polling while something can still change; a settled history is static.
        const live = rows.some((row) => !["SUCCESS", "FAILED", "REJECTED", "CANCELLED"].includes(row.status));
        timer = setTimeout(load, live ? 4000 : 20000);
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
  }, [flowId]);

  if (!executions && !error) {
    return (
      <div style={{ display: "flex", gap: 10, alignItems: "center", color: "var(--text-muted)", fontSize: 13 }}>
        <Spinner /> Loading releases…
      </div>
    );
  }

  return (
    <>
      <SectionTitle
        title={flowId ? "Releases for this flow" : "Releases"}
        desc="Every run, with what it is waiting on. Open one for its nodes, responses and log."
      />

      {error && (
        <div style={{ marginBottom: 16 }}>
          <Banner kind="error" onDismiss={() => setError("")}>
            {error}
          </Banner>
        </div>
      )}

      {executions?.length === 0 ? (
        <Empty>No releases yet. Trigger a flow from the Release flows tab.</Empty>
      ) : (
        <div style={{ display: "grid", gap: 10 }}>
          {(executions || []).map((execution) => {
            const progress =
              execution.nodeTotal > 0 ? Math.round((execution.nodeCompleted / execution.nodeTotal) * 100) : 0;
            return (
              <Card
                key={execution.id}
                hover
                onClick={() => onNavigate({ view: "execution", executionId: execution.id })}
                style={{ display: "flex", alignItems: "center", gap: 16, padding: 15 }}
              >
                <div
                  className={execution.status === "RUNNING" ? "running" : undefined}
                  style={{
                    width: 8,
                    height: 8,
                    borderRadius: "50%",
                    background: statusColor(execution.status),
                    flexShrink: 0,
                  }}
                />

                <div style={{ flex: 1, minWidth: 0 }}>
                  <div style={{ display: "flex", alignItems: "center", gap: 10, marginBottom: 5 }}>
                    <span style={{ fontSize: 13.5, fontWeight: 600 }}>{execution.flowName}</span>
                    {execution.executionType === "ROLLBACK" && <Pill color="var(--warning)">Rollback</Pill>}
                    {execution.environment && <Pill color="var(--accent)">{execution.environment}</Pill>}
                    {execution.attempt > 1 && <Pill color="var(--text-muted)">Attempt {execution.attempt}</Pill>}
                  </div>
                  <Mono style={{ color: "var(--text-faint)", fontSize: 11 }}>
                    {execution.id} · triggered by {execution.triggeredBy} · {formatTime(execution.createdAt)}
                  </Mono>
                </div>

                <div style={{ width: 160 }}>
                  <div style={{ height: 4, background: "var(--rail)", borderRadius: 2, overflow: "hidden" }}>
                    <div
                      style={{
                        width: `${progress}%`,
                        height: "100%",
                        background: statusColor(execution.status),
                        transition: "width .4s ease",
                      }}
                    />
                  </div>
                  <Mono style={{ color: "var(--text-faint)", fontSize: 10.5 }}>
                    {execution.nodeCompleted}/{execution.nodeTotal} nodes
                    {execution.nodeFailed > 0 ? ` · ${execution.nodeFailed} failed` : ""}
                  </Mono>
                </div>

                <Pill color={statusColor(execution.status)} style={{ minWidth: 120, textAlign: "center" }}>
                  {statusLabel(execution.status)}
                </Pill>
              </Card>
            );
          })}
        </div>
      )}
    </>
  );
}
