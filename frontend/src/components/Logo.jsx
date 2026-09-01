export default function Logo({ size = 26 }) {
  return (
    <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
      <svg width={size} height={size} viewBox="0 0 32 32" fill="none" aria-hidden="true">
        <rect x="1" y="1" width="30" height="30" rx="8" stroke="var(--accent)" strokeWidth="1.5" opacity="0.55" />
        <circle cx="10" cy="10" r="3" fill="var(--success)" />
        <circle cx="22" cy="10" r="3" fill="var(--purple)" />
        <circle cx="16" cy="22" r="3" fill="var(--warning)" />
        <path d="M10 13v3.5a2 2 0 002 2h1.5M22 13v3.5a2 2 0 01-2 2h-1.5" stroke="var(--rail)" strokeWidth="1.5" />
      </svg>
      <div style={{ lineHeight: 1.1 }}>
        <div style={{ fontFamily: "var(--font-display)", fontSize: 14, fontWeight: 700, letterSpacing: 0.3 }}>
          Deployment Orchestrator
        </div>
        <div style={{ fontSize: 9, color: "var(--text-faint)", letterSpacing: 1.4, fontWeight: 600 }}>NETOMI DEVOPS</div>
      </div>
    </div>
  );
}
