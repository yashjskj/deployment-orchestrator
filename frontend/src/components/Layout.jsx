import { Btn, Pill } from "./Shared.jsx";
import Logo from "./Logo.jsx";
import { ROLES } from "../model.js";

/** App shell: brand, primary navigation, who is signed in, and the state of their Jenkins token. */
export default function Layout({ user, view, onNavigate, onSignOut, jenkinsStatus, onOpenJenkinsToken, children }) {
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
          gap: 28,
          padding: "14px 26px",
          borderBottom: "1px solid var(--border)",
        }}
      >
        <button
          onClick={() => onNavigate({ view: "flows" })}
          style={{ background: "none", border: "none", cursor: "pointer", padding: 0 }}
        >
          <Logo />
        </button>

        <nav style={{ display: "flex", gap: 4, flex: 1 }}>
          {tabs.map((tab) => {
            const active = view === tab.id;
            return (
              <button
                key={tab.id}
                onClick={() => onNavigate({ view: tab.id })}
                style={{
                  background: active ? "rgba(79,140,255,0.12)" : "transparent",
                  border: `1px solid ${active ? "rgba(79,140,255,0.4)" : "transparent"}`,
                  color: active ? "var(--accent)" : "var(--text-muted)",
                  borderRadius: 6,
                  padding: "7px 14px",
                  fontSize: 12,
                  fontWeight: 600,
                  cursor: "pointer",
                }}
              >
                {tab.label}
              </button>
            );
          })}
        </nav>

        <div style={{ display: "flex", alignItems: "center", gap: 14 }}>
          <div style={{ textAlign: "right", lineHeight: 1.3 }}>
            <div style={{ fontSize: 11.5, fontWeight: 600 }}>{user.name || user.email}</div>
            <div style={{ fontSize: 9.5, color: "var(--text-faint)" }}>{user.email}</div>
          </div>
          <Pill color={roleColor}>{roleLabel}</Pill>
          {jenkinsStatus && <JenkinsTokenButton status={jenkinsStatus} onClick={onOpenJenkinsToken} />}
          <Btn kind="ghost" small onClick={onSignOut}>
            Sign out
          </Btn>
        </div>
      </header>

      <main style={{ flex: 1, padding: "26px 26px 60px", maxWidth: 1400, width: "100%", margin: "0 auto" }}>
        {children}
      </main>
    </div>
  );
}

/** Always visible, so a missing or rejected token is noticed before a release needs it. */
function JenkinsTokenButton({ status, onClick }) {
  const ok = status.configured && status.valid;
  const label = !status.configured ? "Add Jenkins token" : status.valid ? "Jenkins token" : "Update Jenkins token";
  return (
    <Btn
      kind={ok ? "ghost" : "warning"}
      small
      onClick={onClick}
      title={
        ok
          ? `Jenkins calls run as ${status.username}`
          : !status.configured
            ? "Jenkins jobs cannot run as you until you add your API token"
            : "Jenkins rejected your saved token — paste a new one"
      }
    >
      {ok ? "✓ " : "⚠ "}
      {label}
    </Btn>
  );
}
