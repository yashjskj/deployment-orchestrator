import { useEffect, useRef, useState } from "react";
import { api } from "../api.js";
import { Banner, Card, Spinner } from "./Shared.jsx";
import Logo from "./Logo.jsx";

/**
 * Google sign-in.
 *
 * The client id comes from the backend (GET /api/auth/config) rather than a build-time env var, so
 * one frontend image works in every environment. The Google button is rendered by Google's own
 * script — that is what makes it a real Google sign-in rather than a look-alike — and the resulting
 * id_token is exchanged with the backend for a session token.
 */
export default function Login({ onSignedIn }) {
  const [config, setConfig] = useState(null);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const buttonRef = useRef(null);

  useEffect(() => {
    api
      .authConfig()
      .then(setConfig)
      .catch((e) => setError(e.message));
  }, []);

  useEffect(() => {
    if (!config?.googleClientId || !buttonRef.current) return;

    let cancelled = false;
    // The GSI script is loaded async in index.html, so it may not be there yet on first paint.
    const waitForGoogle = setInterval(() => {
      if (cancelled || !window.google?.accounts?.id) return;
      clearInterval(waitForGoogle);

      window.google.accounts.id.initialize({
        client_id: config.googleClientId,
        callback: async (response) => {
          setBusy(true);
          setError("");
          try {
            const session = await api.loginWithGoogle(response.credential);
            onSignedIn(session);
          } catch (e) {
            setError(e.message);
          } finally {
            setBusy(false);
          }
        },
      });
      window.google.accounts.id.renderButton(buttonRef.current, {
        theme: "filled_black",
        size: "large",
        shape: "pill",
        text: "signin_with",
        width: 260,
      });
    }, 120);

    return () => {
      cancelled = true;
      clearInterval(waitForGoogle);
    };
  }, [config, onSignedIn]);

  return (
    <div style={{ minHeight: "100%", display: "grid", placeItems: "center", padding: 24 }}>
      <Card style={{ width: 400, padding: 32 }}>
        <div style={{ display: "flex", justifyContent: "center", marginBottom: 26 }}>
          <Logo size={30} />
        </div>

        <div style={{ fontSize: 12, color: "var(--text-muted)", lineHeight: 1.7, marginBottom: 24 }}>
          Sign in with your Netomi Google account. Access is granted per account by a release
          manager, so a valid Google login on its own is not enough.
        </div>

        {error && (
          <div style={{ marginBottom: 18 }}>
            <Banner kind="error" onDismiss={() => setError("")}>
              {error}
            </Banner>
          </div>
        )}

        {!config && !error && (
          <div style={{ display: "flex", alignItems: "center", gap: 10, color: "var(--text-muted)", fontSize: 12 }}>
            <Spinner /> Loading sign-in…
          </div>
        )}

        {config && !config.googleClientId && (
          <Banner kind="warning">
            Google sign-in is not configured on this server. Set{" "}
            <code>orchestrator.auth.google.client-id</code> in central config.
          </Banner>
        )}

        <div style={{ display: "flex", justifyContent: "center", minHeight: 44 }}>
          {busy ? (
            <div style={{ display: "flex", alignItems: "center", gap: 10, color: "var(--text-muted)", fontSize: 12 }}>
              <Spinner /> Signing in…
            </div>
          ) : (
            <div ref={buttonRef} />
          )}
        </div>

        {config?.allowedDomains?.length > 0 && (
          <div style={{ marginTop: 22, fontSize: 10, color: "var(--text-faint)", textAlign: "center" }}>
            Restricted to {config.allowedDomains.join(", ")}
          </div>
        )}
      </Card>
    </div>
  );
}
