import { useCallback, useEffect, useState } from "react";
import { api, setJenkinsTokenHandler, setUnauthorizedHandler, storeToken, storedToken } from "./api.js";
import { Banner } from "./components/Shared.jsx";
import Login from "./components/Login.jsx";
import Layout from "./components/Layout.jsx";
import FlowList from "./components/FlowList.jsx";
import FlowDesigner from "./components/FlowDesigner.jsx";
import FlowDiagram from "./components/FlowDiagram.jsx";
import ExecutionList from "./components/ExecutionList.jsx";
import ExecutionDetail from "./components/ExecutionDetail.jsx";
import UsersAdmin from "./components/UsersAdmin.jsx";
import JenkinsTokenDialog from "./components/JenkinsTokenDialog.jsx";

/**
 * Session and routing.
 *
 * Routing is a small piece of state rather than a router library: there are six views and the
 * deepest link is "a release", which the URL hash carries fine. Adding react-router for that would
 * be more moving parts than the thing it routes.
 *
 * On load, a stored token is verified against /api/auth/me before anything renders as signed in —
 * a token can have been revoked since it was issued, and finding that out through a wall of failed
 * requests is a bad first impression.
 *
 * Jenkins runs as each user with their own API token. Its status is loaded once signed in and shown
 * in the header; any call the server refuses for want of a usable token opens the token dialog with
 * the server's reason, so the user can fix it and press the same button again.
 */
export default function App() {
  const [theme, setTheme] = useState(() => {
    try {
      return window.localStorage.getItem("deployment-orchestrator-theme") === "dark" ? "dark" : "light";
    } catch {
      return "light";
    }
  });
  const [user, setUser] = useState(null);
  const [checking, setChecking] = useState(true);
  const [route, setRoute] = useState(readHash);
  const [signedOutNotice, setSignedOutNotice] = useState("");
  const [jenkinsStatus, setJenkinsStatus] = useState(null);
  // null = closed; { prompt } = open, with the failure that opened it (or null from the header).
  const [jenkinsDialog, setJenkinsDialog] = useState(null);
  const [jenkinsNotice, setJenkinsNotice] = useState("");

  const signOut = useCallback((notice) => {
    storeToken(null);
    setUser(null);
    setSignedOutNotice(notice || "");
    window.location.hash = "";
  }, []);

  useEffect(() => {
    setUnauthorizedHandler(() => signOut("Your session expired. Sign in again."));
  }, [signOut]);

  const loadJenkinsStatus = useCallback(
    () =>
      api
        .jenkinsToken()
        .then(setJenkinsStatus)
        .catch(() => setJenkinsStatus(null)),
    [],
  );

  useEffect(() => {
    setJenkinsTokenHandler((prompt) => {
      setJenkinsDialog({ prompt });
      // The server may just have marked the saved token invalid; reflect that in the header.
      loadJenkinsStatus();
    });
  }, [loadJenkinsStatus]);

  useEffect(() => {
    if (user) loadJenkinsStatus();
    else setJenkinsStatus(null);
  }, [user, loadJenkinsStatus]);

  useEffect(() => {
    if (!storedToken()) {
      setChecking(false);
      return;
    }
    api
      .me()
      .then(setUser)
      .catch(() => storeToken(null))
      .finally(() => setChecking(false));
  }, []);

  useEffect(() => {
    const onHashChange = () => setRoute(readHash());
    window.addEventListener("hashchange", onHashChange);
    return () => window.removeEventListener("hashchange", onHashChange);
  }, []);

  const navigate = useCallback((next) => {
    window.location.hash = writeHash(next);
    setRoute(next);
  }, []);

  useEffect(() => {
    document.documentElement.dataset.theme = theme;
    try {
      window.localStorage.setItem("deployment-orchestrator-theme", theme);
    } catch {
      // Theme still works for this session when browser storage is unavailable.
    }
  }, [theme]);

  if (checking) return null;

  if (!user) {
    return (
      <>
        {signedOutNotice && (
          <div style={{ padding: 20, maxWidth: 460, margin: "0 auto" }}>
            <Banner kind="warning" onDismiss={() => setSignedOutNotice("")}>
              {signedOutNotice}
            </Banner>
          </div>
        )}
        <Login
          onSignedIn={(session) => {
            storeToken(session.token);
            setUser(session.user);
            setSignedOutNotice("");
            navigate({ view: "flows" });
          }}
        />
      </>
    );
  }

  const view = route.view || "flows";

  return (
    <Layout
      user={user}
      view={view}
      onNavigate={navigate}
      onSignOut={() => signOut()}
      theme={theme}
      onToggleTheme={() => setTheme((current) => (current === "dark" ? "light" : "dark"))}
      jenkinsStatus={jenkinsStatus}
      onOpenJenkinsToken={() => setJenkinsDialog({ prompt: null })}
    >
      {jenkinsNotice && (
        <div style={{ marginBottom: 16 }}>
          <Banner kind="success" onDismiss={() => setJenkinsNotice("")}>
            {jenkinsNotice}
          </Banner>
        </div>
      )}
      {jenkinsDialog && (
        <JenkinsTokenDialog
          user={user}
          status={jenkinsStatus}
          prompt={jenkinsDialog.prompt}
          onClose={() => setJenkinsDialog(null)}
          onSaved={(status) => {
            const openedByFailure = !!jenkinsDialog.prompt;
            setJenkinsStatus(status);
            setJenkinsDialog(null);
            setJenkinsNotice(
              !status.configured
                ? "Jenkins token removed."
                : openedByFailure
                  ? "Jenkins token saved and verified — try that again."
                  : "Jenkins token saved and verified.",
            );
          }}
        />
      )}
      {view === "flows" && <FlowList user={user} onNavigate={navigate} />}
      {view === "designer" && (
        <FlowDesigner key={route.flowId ?? "new"} flowId={route.flowId} user={user} onNavigate={navigate} />
      )}
      {view === "diagram" && <FlowDiagram key={route.flowId} flowId={route.flowId} onNavigate={navigate} />}
      {view === "executions" && <ExecutionList flowId={route.flowId} onNavigate={navigate} />}
      {view === "execution" && (
        <ExecutionDetail key={route.executionId} executionId={route.executionId} user={user} onNavigate={navigate} />
      )}
      {view === "users" &&
        (user.role === "RELEASE_MANAGER" ? (
          <UsersAdmin user={user} />
        ) : (
          <Banner kind="error">Managing access requires the release manager role.</Banner>
        ))}
    </Layout>
  );
}

/** #/flows · #/designer/12 · #/designer/new · #/diagram/12 · #/executions/12 · #/execution/exec-abc · #/users */
function readHash() {
  const raw = window.location.hash.replace(/^#\/?/, "");
  const [view, param] = raw.split("/");
  if (!view) return { view: "flows" };
  if (view === "designer") return { view, flowId: param && param !== "new" ? Number(param) : null };
  if (view === "diagram") return { view, flowId: param ? Number(param) : null };
  if (view === "executions") return { view, flowId: param ? Number(param) : undefined };
  if (view === "execution") return { view, executionId: param };
  return { view };
}

function writeHash(route) {
  if (route.view === "designer") return `/designer/${route.flowId ?? "new"}`;
  if (route.view === "diagram") return `/diagram/${route.flowId}`;
  if (route.view === "executions") return route.flowId ? `/executions/${route.flowId}` : "/executions";
  if (route.view === "execution") return `/execution/${route.executionId}`;
  return `/${route.view}`;
}
