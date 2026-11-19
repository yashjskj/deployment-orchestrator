export default function Logo({ size = 26 }) {
  return (
    <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
      {/* Served from public/, so the same path works under Vite and the built dist/. The mark is
          white on a black square, which reads as a rounded tile against the app background. */}
      <img
        src="/netomi-logo.jpeg"
        alt=""
        aria-hidden="true"
        width={size}
        height={size}
        style={{
          display: "block",
          borderRadius: size * 0.25,
          border: "1px solid var(--border)",
          flexShrink: 0,
        }}
      />
      <div style={{ lineHeight: 1.1, textAlign: "left" }}>
        <div style={{ fontFamily: "var(--font-display)", fontSize: 13, fontWeight: 700, letterSpacing: 0.2 }}>
          Deployment Orchestrator
        </div>
        <div style={{ fontSize: 10, color: "var(--text-muted)", letterSpacing: 1.2, fontWeight: 600, marginTop: 3 }}>NETOMI DEVOPS</div>
      </div>
    </div>
  );
}
