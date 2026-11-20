import { Btn, Pill } from "./Shared.jsx";
import Logo from "./Logo.jsx";
import { ROLES } from "../model.js";

/** App shell: brand, primary navigation, who is signed in, and the state of their Jenkins token. */
export default function Layout({ user, view, onNavigate, onSignOut, theme, onToggleTheme, jenkinsStatus, onOpenJenkinsToken, children }) {
  const tabs = [
    { id: "flows", label: "Release flows" },
    { id: "executions", label: "Releases" },
    // Access management is release-manager only, so the tab is not shown to anyone else — a tab
    // that always 403s is worse than no tab.
    ...(user.role === "RELEASE_MANAGER" ? [{ id: "users", label: "Access" }] : []),
  ];

  const roleLabel = ROLES.find((role) => role.id === user.role)?.label || user.role;
  const roleColor =
    user.role === "RELEASE_MANAGER" ? "var(--purple)" : user.role === "SRE" ? "var(--accent)" : "var(--text-muted)";

  return (
    <div style={{ minHeight: "100%", display: "flex", flexDirection: "column" }}>
      <header
        className="glass"
        style={{
          position: "sticky",
          top: 0,
          zIndex: 20,
          display: "flex",
          alignItems: "center",
          gap: "clamp(12px, 2vw, 28px)",
          padding: "12px clamp(12px, 1.7vw, 24px)",
          borderBottom: "1px solid var(--border)",
        }}
      >
        <button
          onClick={() => onNavigate({ view: "flows" })}
          style={{ background: "none", border: "none", cursor: "pointer", padding: 0, color: "var(--text)", flexShrink: 0, whiteSpace: "nowrap" }}
        >
          <Logo />
        </button>

        <nav style={{ display: "flex", gap: 4, flex: "1 0 auto" }}>
          {tabs.map((tab) => {
            const active = view === tab.id;
            return (
              <button
                key={tab.id}
                onClick={() => onNavigate({ view: tab.id })}
                style={{
                  background: active ? "color-mix(in srgb, var(--accent) 14%, transparent)" : "transparent",
                  border: `1px solid ${active ? "color-mix(in srgb, var(--accent) 45%, transparent)" : "transparent"}`,
                  color: active ? "var(--accent)" : "var(--text-muted)",
                  borderRadius: 6,
                  padding: "7px 14px",
                  fontSize: 13,
                  fontWeight: 600,
                  cursor: "pointer",
                  whiteSpace: "nowrap",
                }}
              >
                {tab.label}
              </button>
            );
          })}
        </nav>

        {/* Only the name/email block may shrink — it truncates with an ellipsis on a narrow window
            rather than letting the tabs and the buttons collide. */}
        <div style={{ display: "flex", alignItems: "center", gap: "clamp(8px, 1.1vw, 14px)", minWidth: 0 }}>
          <div style={{ textAlign: "right", lineHeight: 1.3, minWidth: 0 }}>
            <div style={{ fontSize: 12.5, fontWeight: 600, ...ellipsis }}>{user.name || user.email}</div>
            <div style={{ fontSize: 10.5, color: "var(--text-faint)", ...ellipsis }}>{user.email}</div>
          </div>
          <Pill color={roleColor} style={{ flexShrink: 0 }}>
            {roleLabel}
          </Pill>
          <Btn kind="ghost" small onClick={onToggleTheme} style={{ flexShrink: 0 }} title={`Switch to ${theme === "dark" ? "light" : "dark"} mode`}>
            {theme === "dark" ? "☀ Light" : "☾ Dark"}
          </Btn>
          {jenkinsStatus && <JenkinsTokenButton status={jenkinsStatus} onClick={onOpenJenkinsToken} />}
          <Btn kind="ghost" small onClick={onSignOut} style={{ color: "var(--text-muted)", flexShrink: 0 }}>
            Sign out
          </Btn>
        </div>
      </header>

      <main style={{ flex: 1, padding: "26px 40px 60px", maxWidth: 1480, width: "100%", margin: "0 auto" }}>
        {children}
      </main>
    </div>
  );
}

const ellipsis = { whiteSpace: "nowrap", overflow: "hidden", textOverflow: "ellipsis" };

/** Always visible, so a missing or rejected token is noticed before a release needs it. */
function JenkinsTokenButton({ status, onClick }) {
  const ok = status.configured && status.valid;
  const label = !status.configured ? "Add Jenkins token" : status.valid ? "Jenkins token" : "Update Jenkins token";
  return (
    <Btn
      kind={ok ? "ghost" : "warning"}
      small
      onClick={onClick}
      style={{ flexShrink: 0 }}
      title={
        ok
          ? `Jenkins calls run as ${status.username}`
          : !status.configured
            ? "Jenkins jobs cannot run as you until you add your API token"
            : "Jenkins rejected your saved token — paste a new one"
      }
    >
      <span style={{ display: "inline-flex", alignItems: "center", gap: 4 }}>
        <StatusIcon ok={ok} />
        {label}
      </span>
    </Btn>
  );
}

/**
 * Drawn rather than typed: the ⚠ / ✓ glyphs sit on the font's baseline and come from whatever
 * fallback font has them, so they never line up with the label. An SVG centres on it exactly.
 */
function StatusIcon({ ok }) {
  return (
    <svg
      width="12"
      height="12"
      viewBox="0 0 16 16"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.4"
      strokeLinecap="round"
      strokeLinejoin="round"
      aria-hidden="true"
      style={{ display: "block", flexShrink: 0 }}
    >
      {ok ? (
        <path d="M3 8.5l3.2 3L13 4.5" />
      ) : (
        <>
          <path d="M8 1.8L15 14H1z" />
          <path d="M8 6.2v3.6" />
          <circle cx="8" cy="11.9" r="0.4" fill="currentColor" />
        </>
      )}
    </svg>
  );
}
