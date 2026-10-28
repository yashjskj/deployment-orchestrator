import { useState } from "react";
import { api } from "../api.js";
import { Banner, Btn, Field, Input, Modal, Mono } from "./Shared.jsx";
import { formatTime } from "../model.js";

/**
 * The signed-in user's own Jenkins API token.
 *
 * Opened from the header, or by App when a call fails with JENKINS_TOKEN_MISSING / _INVALID — in
 * which case `prompt` carries the server's message, so the user sees why they are being asked.
 * The token is verified against Jenkins before it is stored, and is never sent back to the browser.
 */
export default function JenkinsTokenDialog({ user, status, prompt, onClose, onSaved }) {
  const [token, setToken] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  const username = status?.username || user.email;
  const generateUrl = status?.jenkinsUrl
    ? `${status.jenkinsUrl}/user/${encodeURIComponent(username)}/configure`
    : null;

  const save = async () => {
    setBusy(true);
    setError("");
    try {
      onSaved(await api.saveJenkinsToken(token.trim()));
    } catch (e) {
      setError(e.message);
      setBusy(false);
    }
  };

  const remove = async () => {
    if (!window.confirm("Remove your Jenkins token? Jenkins jobs cannot run as you until you add one again.")) return;
    setBusy(true);
    setError("");
    try {
      onSaved(await api.deleteJenkinsToken());
    } catch (e) {
      setError(e.message);
      setBusy(false);
    }
  };

  return (
    <Modal onClose={onClose}>
      <div style={{ fontFamily: "var(--font-display)", fontSize: 15, fontWeight: 700, marginBottom: 6 }}>
        {status?.configured ? "Update your Jenkins token" : "Add your Jenkins token"}
      </div>
      <div style={{ fontSize: 11, color: "var(--text-muted)", marginBottom: 16, lineHeight: 1.6 }}>
        Jenkins jobs you start — and the job lists you see in the designer — use your own Jenkins API
        token, so builds show up in Jenkins as started by you.
      </div>

      {prompt && (
        <div style={{ marginBottom: 14 }}>
          <Banner kind="warning">{prompt.message}</Banner>
        </div>
      )}
      {!prompt && status?.configured && !status.valid && (
        <div style={{ marginBottom: 14 }}>
          <Banner kind="warning">
            Your saved token no longer works{status.lastError ? ` — ${status.lastError}` : ""}. Paste a new one.
          </Banner>
        </div>
      )}
      {error && (
        <div style={{ marginBottom: 14 }}>
          <Banner kind="error" onDismiss={() => setError("")}>
            {error}
          </Banner>
        </div>
      )}

      <div style={{ display: "grid", gap: 12 }}>
        <Field label="Jenkins username" hint="Always your sign-in email.">
          <Mono style={{ fontSize: 12 }}>{username}</Mono>
        </Field>
        <Field
          label="API token"
          hint={
            <>
              In Jenkins: your name (top right) → Configure → API Token → Add new token.
              {generateUrl && (
                <>
                  {" "}
                  <a href={generateUrl} target="_blank" rel="noreferrer" style={{ color: "var(--accent)" }}>
                    Open it in Jenkins ↗
                  </a>
                </>
              )}
            </>
          }
        >
          <Input
            type="password"
            mono
            value={token}
            onChange={setToken}
            placeholder={status?.configured ? "Paste a new token to replace the saved one" : "Paste your token"}
          />
        </Field>
        {status?.configured && (
          <div style={{ fontSize: 10.5, color: "var(--text-faint)" }}>
            Saved token: {status.valid ? "working" : "rejected by Jenkins"}
            {status.verifiedAt ? ` · last verified ${formatTime(status.verifiedAt)}` : ""}
          </div>
        )}
      </div>

      <div style={{ display: "flex", alignItems: "center", gap: 8, marginTop: 22 }}>
        {status?.configured && (
          <Btn kind="danger" small onClick={remove} disabled={busy}>
            Remove
          </Btn>
        )}
        <div style={{ flex: 1 }} />
        <Btn kind="ghost" onClick={onClose}>
          Cancel
        </Btn>
        <Btn kind="primary" onClick={save} disabled={busy || !token.trim()}>
          {busy ? "Checking with Jenkins…" : "Save & verify"}
        </Btn>
      </div>
    </Modal>
  );
}
