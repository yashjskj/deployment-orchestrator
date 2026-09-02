import { useEffect, useState } from "react";
import { api } from "../api.js";
import { Banner, Btn, Card, Field, Input, Mono, Pill, SectionTitle, Select, Spinner, Toggle } from "./Shared.jsx";
import { ROLES, formatTime } from "../model.js";

/** Mirrors the backend rule: an exact domain match, not a suffix — "x@notnetomi.com" is not ours. */
function domainAllowed(email, allowedDomains) {
  if (!allowedDomains?.length) return true;
  const parts = email.trim().toLowerCase().split("@");
  if (parts.length !== 2 || !parts[0] || !parts[1]) return false;
  return allowedDomains.some((domain) => domain.trim().toLowerCase() === parts[1]);
}

/**
 * The allow-list. A Google account with no enabled row here cannot sign in at all, which is what
 * makes this the actual access control rather than a convenience list.
 */
export default function UsersAdmin({ user }) {
  const [users, setUsers] = useState(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [draft, setDraft] = useState({ email: "", name: "", role: "READ_ONLY", enabled: true });
  const [busy, setBusy] = useState(false);
  // Server-supplied rather than hardcoded, so qa and prod can differ without a frontend rebuild.
  // The backend enforces the same rule; this only saves a round trip.
  const [allowedDomains, setAllowedDomains] = useState([]);

  const load = () =>
    api
      .users()
      .then(setUsers)
      .catch((e) => setError(e.message));

  useEffect(() => {
    load();
    api
      .authConfig()
      .then((config) => setAllowedDomains(config?.allowedDomains || []))
      .catch(() => setAllowedDomains([]));
  }, []);

  const save = async (payload, successMessage) => {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      await api.saveUser(payload);
      setNotice(successMessage);
      await load();
      return true;
    } catch (e) {
      setError(e.message);
      return false;
    } finally {
      setBusy(false);
    }
  };

  const add = async () => {
    if (!draft.email.trim()) {
      setError("Enter the Google account's email address.");
      return;
    }
    if (!domainAllowed(draft.email, allowedDomains)) {
      setError(`Access can only be granted to an address at: ${allowedDomains.join(", ")}`);
      return;
    }
    if (await save(draft, `${draft.email} can now sign in as ${draft.role}`)) {
      setDraft({ email: "", name: "", role: "READ_ONLY", enabled: true });
    }
  };

  const remove = async (row) => {
    if (!window.confirm(`Remove ${row.email}? They will no longer be able to sign in.`)) return;
    setError("");
    try {
      await api.deleteUser(row.id);
      setNotice(`${row.email} removed`);
      load();
    } catch (e) {
      setError(e.message);
    }
  };

  if (!users && !error) {
    return (
      <div style={{ display: "flex", gap: 10, alignItems: "center", color: "var(--text-muted)", fontSize: 12 }}>
        <Spinner /> Loading access list…
      </div>
    );
  }

  return (
    <>
      <SectionTitle
        title="Access"
        desc="Who may sign in with Google, and what they may do. Changes take effect on the person's next request, not when their session expires."
      />

      {error && (
        <div style={{ marginBottom: 16 }}>
          <Banner kind="error" onDismiss={() => setError("")}>
            {error}
          </Banner>
        </div>
      )}
      {notice && (
        <div style={{ marginBottom: 16 }}>
          <Banner kind="success" onDismiss={() => setNotice("")}>
            {notice}
          </Banner>
        </div>
      )}

      <Card style={{ marginBottom: 20 }}>
        <div style={{ fontSize: 12, fontWeight: 600, marginBottom: 14 }}>Grant access</div>
        <div style={{ display: "grid", gridTemplateColumns: "2fr 1.5fr 1.4fr auto", gap: 12, alignItems: "end" }}>
          <Field label="Google email">
            <Input value={draft.email} onChange={(value) => setDraft({ ...draft, email: value })} placeholder="name@netomi.com" />
          </Field>
          <Field label="Display name">
            <Input value={draft.name} onChange={(value) => setDraft({ ...draft, name: value })} placeholder="Optional" />
          </Field>
          <Field label="Role">
            <Select
              value={draft.role}
              onChange={(value) => setDraft({ ...draft, role: value })}
              options={ROLES.map((role) => ({ value: role.id, label: role.label }))}
            />
          </Field>
          <Btn kind="primary" onClick={add} disabled={busy}>
            {busy ? "Saving…" : "Add"}
          </Btn>
        </div>
      </Card>

      <div style={{ display: "grid", gap: 10 }}>
        {(users || []).map((row) => {
          const isSelf = row.email === user.email;
          return (
            <Card key={row.id} style={{ display: "flex", alignItems: "center", gap: 16, padding: 15 }}>
              <div style={{ flex: 1, minWidth: 0 }}>
                <div style={{ display: "flex", alignItems: "center", gap: 8, marginBottom: 4 }}>
                  <span style={{ fontSize: 12.5, fontWeight: 600 }}>{row.name || row.email}</span>
                  {isSelf && <Pill color="var(--accent)">You</Pill>}
                  {!row.enabled && <Pill color="var(--danger)">Disabled</Pill>}
                </div>
                <Mono style={{ color: "var(--text-faint)", fontSize: 10 }}>
                  {row.email} · last signed in {row.lastLoginAt ? formatTime(row.lastLoginAt) : "never"}
                </Mono>
              </div>

              <Select
                value={row.role}
                onChange={(value) =>
                  save({ email: row.email, name: row.name, role: value, enabled: row.enabled }, `${row.email} is now ${value}`)
                }
                options={ROLES.map((role) => ({ value: role.id, label: role.label }))}
                style={{ maxWidth: 180 }}
              />

              <Toggle
                checked={row.enabled}
                onChange={(value) =>
                  save(
                    { email: row.email, name: row.name, role: row.role, enabled: value },
                    `${row.email} ${value ? "enabled" : "disabled"}`,
                  )
                }
                label="Enabled"
              />

              <Btn kind="danger" small onClick={() => remove(row)} disabled={isSelf}>
                Remove
              </Btn>
            </Card>
          );
        })}
      </div>

      <Card style={{ marginTop: 20 }}>
        <div style={{ fontSize: 11, color: "var(--text-muted)", lineHeight: 1.8 }}>
          {ROLES.map((role) => (
            <div key={role.id}>
              <strong style={{ color: "var(--text)" }}>{role.label}</strong> — {role.hint}
            </div>
          ))}
        </div>
      </Card>
    </>
  );
}
