import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { api } from "../api.js";
import { Banner, Btn, Empty, Mono, Pill, Spinner, Toggle } from "./Shared.jsx";
import { STAGES, nodeTypeIcon, nodeTypeLabel } from "../model.js";

// Geometry. Boxes are a fixed width so every band lines up on one centre axis, and the flow reads
// as a single column of steps rather than a ragged one.
const NODE_W = 280;
const GAP_X = 26;
const GAP_Y = 54;
const GAP_STAGE = 92;
const LEFT_GUTTER = 178;
const PAD_TOP = 30;
const PAD_BOTTOM = 34;
const PAD_RIGHT = 26;
// How far above its first band a stage divider sits. The edge into that band crosses the divider,
// which is the point: the release flows across the stage boundary.
const DIVIDER_OFFSET = 26;
// Badge rows have to be counted before anything is rendered, because a box's height is what the
// layout positions the edges against. Pill text is 9px uppercase with letter-spacing, so it is
// estimated per character with the padding added and a little slack — an over-estimate costs a few
// pixels of empty box, an under-estimate would clip a badge.
const BADGE_ROW_H = 24;
const BADGE_GAP = 5;
const BADGE_CHAR_W = 6.8;
const BADGE_PADDING = 24;
// Parameter rows. Four is enough to recognise a job's wiring at a glance; beyond that the box
// stops being a diagram box, so the rest are counted rather than listed.
const PARAM_LINE_H = 15;
const MAX_PARAM_LINES = 4;

const MIN_ZOOM = 0.4;
const MAX_ZOOM = 1.6;

const TYPE_COLORS = {
  JENKINS_JOB: "var(--accent)",
  DB_QUERY: "var(--purple)",
  CURL: "var(--success)",
  MANUAL_GATE: "var(--warning)",
};

/**
 * A flow drawn as a flowchart: one box per node, top to bottom, with the edges actually drawn.
 *
 * The layout is computed rather than hand-authored because the shape comes from the definition —
 * a sequential group is a chain of single-node bands, a parallel group is one band of N boxes, and
 * every junction between two bands is routed the same way: stubs down from each box above, one
 * horizontal bus, stubs down into each box below. That single rule draws a straight line for 1→1,
 * a fan-out for 1→N, a fan-in for N→1 and a merge-then-split for N→M, so there is no per-case
 * edge drawing to get wrong.
 *
 * Boxes are HTML positioned over an SVG that holds only the lines: text in SVG would mean
 * foreignObject or hand-measured glyphs, and the pills and truncation come free in HTML.
 */
export default function FlowDiagram({ flowId, onNavigate }) {
  const [flow, setFlow] = useState(null);
  const [error, setError] = useState("");
  const [zoom, setZoom] = useState(1);
  const [showParams, setShowParams] = useState(true);
  const [fitted, setFitted] = useState(false);
  const scrollRef = useRef(null);

  useEffect(() => {
    let cancelled = false;
    api
      .flow(flowId)
      .then((loaded) => !cancelled && setFlow(loaded))
      .catch((e) => !cancelled && setError(e.message));
    return () => {
      cancelled = true;
    };
  }, [flowId]);

  const layout = useMemo(() => buildLayout(flow?.definition, showParams), [flow, showParams]);

  const fit = useCallback(() => {
    const pane = scrollRef.current;
    if (!pane || !layout) return;
    // Width only. Fitting the height too would shrink a twenty-step release to something nobody
    // can read, and vertical scrolling is what a page is for.
    setZoom(clampZoom(Math.min(1, (pane.clientWidth - 32) / layout.width)));
  }, [layout]);

  useEffect(() => {
    if (!layout || fitted) return;
    fit();
    setFitted(true);
  }, [layout, fitted, fit]);

  const placeholders = Object.keys(flow?.definition?.metadata || {});

  return (
    <>
      <div style={{ display: "flex", alignItems: "flex-start", gap: 16, marginBottom: 18 }}>
        <div style={{ flex: 1, minWidth: 0 }}>
          <div style={{ display: "flex", alignItems: "center", gap: 10, marginBottom: 6 }}>
            <div style={{ fontFamily: "var(--font-display)", fontSize: 18, fontWeight: 700 }}>
              {flow?.name || "Release flow"}
            </div>
            {flow?.environment && <Pill color="var(--accent)">{flow.environment}</Pill>}
            {flow?.status && <Pill>{flow.status}</Pill>}
          </div>
          <div style={{ fontSize: 11.5, color: "var(--text-muted)", lineHeight: 1.6 }}>
            {flow
              ? `Version ${flow.version} · ${flow.nodeCount} node${flow.nodeCount === 1 ? "" : "s"} · steps run top to bottom, and boxes side by side run at the same time.`
              : "Loading…"}
          </div>
        </div>

        <div style={{ display: "flex", alignItems: "center", gap: 8 }}>
          <Toggle checked={showParams} onChange={setShowParams} label="Parameters" />
          <Btn small onClick={() => setZoom((current) => clampZoom(current - 0.1))} title="Zoom out">
            −
          </Btn>
          <Mono style={{ width: 40, textAlign: "center", color: "var(--text-muted)", fontSize: 10.5 }}>
            {Math.round(zoom * 100)}%
          </Mono>
          <Btn small onClick={() => setZoom((current) => clampZoom(current + 0.1))} title="Zoom in">
            +
          </Btn>
          <Btn small onClick={fit} title="Fit the diagram to the window">
            Fit
          </Btn>
          <Btn kind="ghost" onClick={() => onNavigate({ view: "flows" })}>
            ← Flows
          </Btn>
        </div>
      </div>

      {error && (
        <div style={{ marginBottom: 16 }}>
          <Banner kind="error">{error}</Banner>
        </div>
      )}

      {!flow && !error && (
        <div style={{ display: "flex", gap: 10, alignItems: "center", color: "var(--text-muted)", fontSize: 12 }}>
          <Spinner /> Loading the flow…
        </div>
      )}

      {flow && !layout && <Empty>This flow has no nodes yet, so there is nothing to draw.</Empty>}

      {layout && (
        <div
          ref={scrollRef}
          style={{
            background: "var(--bg)",
            border: "1px solid var(--border)",
            borderRadius: 10,
            padding: 16,
            overflow: "auto",
          }}
        >
          <div
            style={{
              width: layout.width * zoom,
              height: layout.height * zoom,
              position: "relative",
              margin: "0 auto",
            }}
          >
            <div
              style={{
                position: "absolute",
                top: 0,
                left: 0,
                width: layout.width,
                height: layout.height,
                transform: `scale(${zoom})`,
                transformOrigin: "top left",
              }}
            >
              <Edges layout={layout} />

              {layout.dividers.map((divider) => (
                <StageDivider key={divider.stage.id} divider={divider} width={layout.width} />
              ))}

              {layout.bands.map((band, bandIndex) => (
                <Band key={bandIndex} band={band} showParams={showParams} />
              ))}
            </div>
          </div>
        </div>
      )}

      {placeholders.length > 0 && (
        <div style={{ marginTop: 16, display: "flex", alignItems: "baseline", gap: 10, flexWrap: "wrap" }}>
          <span style={{ fontSize: 9, fontWeight: 700, letterSpacing: 1.6, color: "var(--text-muted)" }}>
            PLACEHOLDERS THIS FLOW READS
          </span>
          {placeholders.map((key) => (
            <Mono key={key} style={{ color: "var(--text-faint)", fontSize: 10 }}>{`\${${key}}`}</Mono>
          ))}
        </div>
      )}
    </>
  );
}

/** Every edge in the diagram, as one SVG under the boxes. */
function Edges({ layout }) {
  return (
    <svg
      width={layout.width}
      height={layout.height}
      style={{ position: "absolute", top: 0, left: 0, pointerEvents: "none" }}
    >
      <defs>
        <marker id="flow-arrow" viewBox="0 0 8 8" refX="7" refY="4" markerWidth="6" markerHeight="6" orient="auto">
          <path d="M0,0 L8,4 L0,8 z" fill="var(--text-faint)" />
        </marker>
      </defs>

      <g stroke="var(--text-faint)" strokeWidth="1.5" fill="none">
        {layout.junctions.map((junction, index) => {
          const xs = [...junction.from, ...junction.to];
          const left = Math.min(...xs);
          const right = Math.max(...xs);
          return (
            <g key={index}>
              {junction.from.map((x, i) => (
                <path key={`from-${i}`} d={`M ${x} ${junction.fromY} V ${junction.busY}`} />
              ))}
              {left !== right && <path d={`M ${left} ${junction.busY} H ${right}`} />}
              {junction.to.map((x, i) => (
                <path
                  key={`to-${i}`}
                  d={`M ${x} ${junction.busY} V ${junction.toY}`}
                  markerEnd="url(#flow-arrow)"
                />
              ))}
            </g>
          );
        })}
      </g>
    </svg>
  );
}

function StageDivider({ divider, width }) {
  return (
    <div
      style={{
        position: "absolute",
        top: divider.y,
        left: 0,
        width,
        display: "flex",
        alignItems: "center",
        gap: 12,
        transform: "translateY(-50%)",
      }}
    >
      <div
        style={{
          fontFamily: "var(--font-display)",
          fontSize: 11,
          fontWeight: 700,
          letterSpacing: 0.8,
          textTransform: "uppercase",
          color: divider.stage.color,
          whiteSpace: "nowrap",
        }}
      >
        {divider.stage.label}
      </div>
      <div style={{ flex: 1, borderTop: `1px dashed ${divider.stage.color}`, opacity: 0.35 }} />
    </div>
  );
}

/** One row of the chart: a single node, or the boxes of a parallel group side by side. */
function Band({ band, showParams }) {
  return (
    <>
      {band.heading && (
        <div
          style={{
            position: "absolute",
            top: band.top,
            left: 0,
            width: LEFT_GUTTER - 28,
            textAlign: "right",
            lineHeight: 1.5,
          }}
        >
          <div style={{ fontSize: 11, fontWeight: 600, color: "var(--text-muted)" }}>
            {band.heading.index}. {band.heading.name}
          </div>
          {band.note && <Mono style={{ color: "var(--text-faint)", fontSize: 9.5 }}>{band.note}</Mono>}
        </div>
      )}

      {band.boxes.map((box) => (
        <NodeBox
          key={box.node.id || box.left}
          node={box.node}
          left={box.left}
          top={band.top}
          height={band.height}
          showParams={showParams}
        />
      ))}
    </>
  );
}

function NodeBox({ node, left, top, height, showParams }) {
  const disabled = node.enabled === false;
  const detail = nodeDetail(node, showParams);
  const badges = badgeList(node);
  const params = showParams ? paramLines(node) : [];
  const color = TYPE_COLORS[node.type] || "var(--text-muted)";

  return (
    <div
      style={{
        position: "absolute",
        left,
        top,
        width: NODE_W,
        height,
        boxSizing: "border-box",
        border: `1px solid color-mix(in srgb, ${color} 45%, var(--rail))`,
        borderLeft: `3px solid ${color}`,
        borderRadius: 8,
        background: "var(--panel-raised)",
        padding: "9px 11px",
        overflow: "hidden",
        // A disabled node stays in the chart but dimmed: knowing a step exists and is switched off
        // is not the same as not seeing it.
        opacity: disabled ? 0.5 : 1,
      }}
    >
      <div style={{ display: "flex", alignItems: "center", gap: 7 }}>
        <span style={{ fontSize: 11.5 }}>{nodeTypeIcon(node.type)}</span>
        <span
          title={node.name || ""}
          style={{
            fontSize: 11.5,
            fontWeight: 600,
            flex: 1,
            minWidth: 0,
            overflow: "hidden",
            textOverflow: "ellipsis",
            whiteSpace: "nowrap",
          }}
        >
          {node.name?.trim() || "Untitled node"}
        </span>
        <Pill color={color}>{nodeTypeLabel(node.type)}</Pill>
      </div>

      {detail && (
        <Mono
          title={detail}
          style={{
            display: "block",
            color: "var(--text-faint)",
            fontSize: 9.5,
            marginTop: 4,
            overflow: "hidden",
            textOverflow: "ellipsis",
            whiteSpace: "nowrap",
          }}
        >
          {detail}
        </Mono>
      )}

      {params.length > 0 && (
        <div
          style={{
            marginTop: 6,
            paddingTop: 5,
            borderTop: "1px dashed var(--rail)",
            overflow: "hidden",
          }}
        >
          {params.slice(0, MAX_PARAM_LINES).map((line, index) => (
            <Mono
              key={index}
              title={line}
              style={{
                display: "block",
                fontSize: 9.5,
                lineHeight: `${PARAM_LINE_H}px`,
                color: "var(--text-muted)",
                overflow: "hidden",
                textOverflow: "ellipsis",
                whiteSpace: "nowrap",
              }}
            >
              {line}
            </Mono>
          ))}
          {params.length > MAX_PARAM_LINES && (
            <Mono
              style={{
                display: "block",
                fontSize: 9.5,
                lineHeight: `${PARAM_LINE_H}px`,
                color: "var(--text-faint)",
              }}
            >
              +{params.length - MAX_PARAM_LINES} more
            </Mono>
          )}
        </div>
      )}

      {badges.length > 0 && (
        <div style={{ display: "flex", flexWrap: "wrap", gap: BADGE_GAP, marginTop: 6, overflow: "hidden" }}>
          {badges.map(([label, badgeColor]) => (
            <Pill key={label} color={badgeColor}>
              {label}
            </Pill>
          ))}
        </div>
      )}
    </div>
  );
}

function clampZoom(zoom) {
  return Math.min(MAX_ZOOM, Math.max(MIN_ZOOM, Math.round(zoom * 100) / 100));
}

function nodeHeight(node, showParams) {
  const params = showParams ? paramLines(node) : [];
  const paramRows = Math.min(params.length, MAX_PARAM_LINES) + (params.length > MAX_PARAM_LINES ? 1 : 0);
  return (
    46 +
    (nodeDetail(node, showParams) ? 18 : 0) +
    (paramRows > 0 ? paramRows * PARAM_LINE_H + 11 : 0) +
    badgeRows(badgeList(node)) * BADGE_ROW_H
  );
}

/**
 * What the node will actually be handed: a Jenkins job's build parameters, the SQL a query node
 * runs, the command a curl node runs. Placeholders are left as written (`${RELEASE_TAG}`) because
 * seeing which value is wired to which parameter is the reason to look.
 */
function paramLines(node) {
  if (node.type === "JENKINS_JOB") {
    return Object.entries(node.jenkins?.parameters || {}).map(
      ([key, value]) => `${key} = ${value === "" || value == null ? "(empty)" : value}`,
    );
  }
  if (node.type === "DB_QUERY") return splitLines(node.dbQuery?.query);
  if (node.type === "CURL") return splitLines(node.curl?.command);
  return [];
}

function splitLines(text) {
  return (text || "")
    .split("\n")
    .map((line) => line.trim())
    .filter(Boolean);
}

/** How many lines the badges wrap onto inside a box. */
function badgeRows(badges) {
  if (badges.length === 0) return 0;
  const available = NODE_W - 22;
  let rows = 1;
  let used = 0;
  badges.forEach(([label]) => {
    const width = label.length * BADGE_CHAR_W + BADGE_PADDING;
    if (used === 0) used = width;
    else if (used + BADGE_GAP + width <= available) used += BADGE_GAP + width;
    else {
      rows += 1;
      used = width;
    }
  });
  return rows;
}

/**
 * Turns the definition into bands, then into coordinates.
 *
 * Empty stages and empty groups are dropped rather than drawn: the shape of the release is the
 * whole point of the picture, and boxes saying "nothing here" bury it.
 */
function buildLayout(definition, showParams) {
  const bands = [];

  STAGES.forEach((meta) => {
    const groups = ((definition?.stages || []).find((stage) => stage.stage === meta.id)?.groups || []).filter(
      (group) => (group.nodes || []).length > 0,
    );
    if (groups.length === 0) return;

    let stageOpened = false;
    groups.forEach((group, groupIndex) => {
      const heading = { index: groupIndex + 1, name: group.name?.trim() || `Step ${groupIndex + 1}` };
      const push = (nodes, withHeading, note) => {
        bands.push({ nodes, heading: withHeading ? heading : null, note, stage: stageOpened ? null : meta });
        stageOpened = true;
      };

      if (group.mode === "PARALLEL") {
        push(group.nodes, true, `${group.nodes.length} at the same time`);
      } else {
        group.nodes.forEach((node, nodeIndex) =>
          push([node], nodeIndex === 0, nodeIndex === 0 && group.nodes.length > 1 ? "one after another" : null),
        );
      }
    });
  });

  if (bands.length === 0) return null;

  const contentWidth = Math.max(
    340,
    ...bands.map((band) => band.nodes.length * NODE_W + (band.nodes.length - 1) * GAP_X),
  );
  const centerX = LEFT_GUTTER + contentWidth / 2;

  let y = PAD_TOP;
  bands.forEach((band, index) => {
    if (index > 0) y += band.stage ? GAP_STAGE : GAP_Y;
    else if (band.stage) y += DIVIDER_OFFSET;

    // Every box in a band is stretched to the tallest one, so the edges leaving a parallel group
    // all start on the same line instead of stepping.
    band.height = Math.max(...band.nodes.map((node) => nodeHeight(node, showParams)));
    band.top = y;
    band.bottom = y + band.height;

    const span = band.nodes.length * NODE_W + (band.nodes.length - 1) * GAP_X;
    band.boxes = band.nodes.map((node, i) => {
      const left = centerX - span / 2 + i * (NODE_W + GAP_X);
      return { node, left, center: left + NODE_W / 2 };
    });

    y = band.bottom;
  });

  const dividers = bands
    .filter((band) => band.stage)
    .map((band) => ({ stage: band.stage, y: band.top - DIVIDER_OFFSET }));

  const junctions = bands.slice(1).map((band, index) => {
    const previous = bands[index];
    return {
      from: previous.boxes.map((box) => box.center),
      to: band.boxes.map((box) => box.center),
      fromY: previous.bottom,
      toY: band.top,
      // At a stage boundary the bus is kept above the divider, so the lines cross the divider as
      // single verticals rather than running along it.
      busY: previous.bottom + (band.stage ? 32 : GAP_Y / 2),
    };
  });

  return {
    bands,
    dividers,
    junctions,
    width: LEFT_GUTTER + contentWidth + PAD_RIGHT,
    height: y + PAD_BOTTOM,
  };
}

/** One line saying what a node actually touches, read straight off the type-specific block. */
function nodeDetail(node, showParams) {
  if (node.type === "JENKINS_JOB") {
    const jenkins = node.jenkins || {};
    if (!jenkins.jobName) return "no job selected";
    const paramCount = Object.keys(jenkins.parameters || {}).length;
    return [
      jenkins.jobName,
      paramCount && !showParams ? `${paramCount} param${paramCount === 1 ? "" : "s"}` : null,
      jenkins.waitForCompletion === false ? "does not wait" : null,
    ]
      .filter(Boolean)
      .join(" · ");
  }

  if (node.type === "DB_QUERY") {
    const query = node.dbQuery || {};
    const target = [query.host, query.database].filter(Boolean).join("/");
    return [query.engine, target || "no host", query.readOnly ? "read only" : "writes"].filter(Boolean).join(" · ");
  }

  if (node.type === "CURL") {
    const command = (node.curl?.command || "").trim();
    if (!command) return "no command";
    // The command itself is about to be printed below, so summarising it here would say the same
    // thing twice in a box that has no room to spare.
    if (showParams) return "";
    const url = command.match(/https?:\/\/[^\s"']+/)?.[0];
    if (url) return `${command.match(/-X\s+([A-Za-z]+)/)?.[1]?.toUpperCase() || "GET"} ${url}`;
    return command.split("\n")[0];
  }

  if (node.type === "MANUAL_GATE") return "holds until a release manager resumes";

  return "";
}

/** Only the settings that change what the release does when a node misbehaves. */
function badgeList(node) {
  const badges = [];
  if (node.enabled === false) badges.push(["disabled", "var(--text-faint)"]);
  if (node.continueOnFailure) badges.push(["continues on failure", "var(--warning)"]);
  if (Number(node.maxRetries) > 0) badges.push([`retries ×${node.maxRetries}`, "var(--text-muted)"]);
  if (Number(node.timeoutSeconds) > 0) badges.push([`timeout ${node.timeoutSeconds}s`, "var(--text-muted)"]);
  if (node.rollback) badges.push(["has rollback", "var(--danger)"]);
  return badges;
}
