# Deployment Orchestrator

Design release flows, execute them against Jenkins / databases / HTTP endpoints, and keep the full
state of every run so a release can be tracked, retried from its failed node, and rolled back.

- **Backend** — one Spring Boot **4.1.0** service (Java 23), multi-module Maven, structured after
  [`npm-service`](https://github.com/msgai/npm-service): central config-service client, `mvnw`,
  `start.sh`, root `Dockerfile`, Jenkinsfiles.
- **frontend/** — React 18 + Vite SPA, styled after `deployment-orchestrator-ref`, talking to the
  backend over `/api/*`.
- **State** — devops **Aurora** (MySQL-compatible), database `deployment_orchestrator`.

The shared database credential, users' Jenkins tokens and the JWT signing key stay server-side.
The frontend never sees any of them — a user's own Jenkins token included, once saved.

---

## 1. What it does

| Requirement | How it works |
|---|---|
| Multiple release flows | Named, versioned flows in `release_flow`; every save snapshots the previous definition to `release_flow_version`, so a bad edit can be restored |
| Pre / deployment / post stages | Every flow has all three, executed in that order |
| Parallel or sequential jobs | A stage is an ordered list of **groups**; groups run one after another, and each group is either `PARALLEL` (all its nodes at once) or `SEQUENTIAL` |
| Jenkins jobs with dynamic build parameters | Parameter *definitions* are fetched live per job (`GET /api/jenkins/job-parameters?job=…`) and rendered per kind — choice → select, boolean → checkbox, text → textarea — so a job gaining a parameter shows up in the designer with no redeploy. Active Choices parameters cascade (CLOUD → REGION → ENV) from bundled definitions — see [Active Choices parameters](#active-choices-parameters) |
| cURL steps | A pasted curl command line, tokenized and run against the `curl` binary — never a shell (see §6) |
| DB queries with engine + host choice | Pick `AURORA_MYSQL` / `MYSQL` / `POSTGRES`, then a host from the list central config advertises for it. One shared username/password reaches every host |
| State in the DB for tracking and rollback | One row per run, one row per node per run, one row per log line, plus the decision trail |
| Retry from the failed node | Failed nodes are reset and re-run; anything already successful is skipped, not re-triggered |
| Edit a failed node and retry | A release manager can correct the failed node's spec on the run itself and re-run it, without discarding the stages that already passed |
| Skip a failed node | Mark it SKIPPED and the release continues past it on the next retry (un-skip undoes it) |
| Rollback | A separate run built from the succeeded nodes' declared rollback actions, in reverse order |
| Visible logs and query / curl responses | Every node stores the resolved request and the captured response — result rows, HTTP status + body, Jenkins result + console tail |
| Google SSO with roles in the DB | Google Identity Services → id_token → verified server-side → checked against `app_user` → session JWT. `READ_ONLY` / `SRE` / `RELEASE_MANAGER` |
| Central config client | `ai.msg.config:msgai-config-client`, same wiring as npm-service |

### Roles

| | Read flows & runs | Edit flows | Approve / trigger / retry / roll back | Manage access |
|---|---|---|---|---|
| `READ_ONLY` | ✓ | | | |
| `SRE` | ✓ | ✓ | | |
| `RELEASE_MANAGER` | ✓ | ✓ | ✓ | ✓ |

Role checks are `@PreAuthorize` on the controller methods, so "only a release manager may approve"
sits next to the approve method rather than in a matcher list somewhere else.

---

## 2. Prerequisites

| | Version | Where it is pinned |
|---|---|---|
| **JDK** | **23+** | `<java.version>` in `pom.xml`; the Docker base is `eclipse-temurin/v23jdk` |
| **Node** | **20–24** (24 recommended) | `engines` in `frontend/package.json`, `frontend/.nvmrc`; the container is `node:24-bookworm-slim` |
| **npm** | **10+** | `engines` in `frontend/package.json` |
| **MySQL / Aurora** | 8.x / MySQL-compatible | compose uses `mysql:8.4` |
| Maven | none needed | use the bundled `./mvnw` (Maven 3.9.5) |
| `curl` | any | runtime dependency of CURL nodes; installed in the backend image |

---

## 3. Project layout

Mirrors npm-service's layout — root aggregator pom plus `*-application` / `*-core` /
`*-repository` / `*-models`, wrapper under `maven/` rather than `.mvn/`.

```
pom.xml                          # root aggregator: spring-boot-starter-parent 4.1.0, java 23
mvnw / mvnw.cmd
maven/wrapper/                   # maven-wrapper.jar + .properties (Maven 3.9.5)
maven/settings/settings.xml      # msgai-artifact-repo credentials (copied from npm-service)
Dockerfile                       # ARG BASE_IMAGE, tini -> start.sh, RDS CA bundle, curl
start.sh                         # java -jar with -Dconfig.host.url / -Denv.* system properties
build-backend-knox.Jenkinsfile   # gov/knox javaBuildJar: java 23 build, image, ECS deploy (us-east-2)
build-fronend-knox.Jenkinsfile   # gov/knox nodeBuild: frontend image, ECS deploy (name matches iac-gov seed.json)
docker-compose.yml               # local MySQL + backend + frontend

orchestrator-models/             # POJOs, enums, config binding — no Spring beyond binding
  config/JenkinsConfig           # @Value bindings for orchestrator.jenkins.*
  config/DbTargetConfig          # orchestrator.db.* — credential + per-engine host lists
  config/ExecutionConfig         # orchestrator.execution.* — pool sizes and timeouts
  config/AuthConfig              # orchestrator.auth.* — Google client id, JWT, allowed domains
  config/GithubConfig            # orchestrator.github.* — read-only token for folder listings
  model/enums/                   # StageType, ExecutionMode, NodeType, DbEngine, statuses, roles
  model/flow/                    # FlowDefinition -> FlowStage -> NodeGroup -> FlowNode (+ specs)
  model/dto/                     # request/response shapes

orchestrator-repository/         # persistence
  mysql/clients/                 # Hikari pool + EMF + tx manager for the state schema
  mysql/entities/…/converters/   # JSON-column AttributeConverters
  mysql/repository/…             # Spring Data repositories
  utils/ObjectMapperConfig       # explicit Jackson 2 mapper for internal serialization
  resources/sql/schema.sql       # DDL, applied out of band

orchestrator-core/               # business logic
  helpers/                       # the controller-facing contracts, as interfaces
    JenkinsHelper                # job catalogue (cached) + live parameter definitions + Active Choices
    DbTargetHelper               # engine/host catalogue and host validation
    FlowHelper                   # flow CRUD + version snapshots
    ExecutionHelper              # trigger / approve / reject / cancel / resume / retry / rollback
    UserHelper                   # the allowed-user list
  helpers/impl/                  # one *HelperImpl per interface (@Component)
  helpers/executor/              # one NodeExecutor per NodeType, plus the registry
  helpers/JenkinsBuildService    # trigger -> queue -> build number -> result, + console tail
  helpers/FlowValidator          # validates and normalises a definition on save
  helpers/ExecutionStore         # every read/write of execution state
  helpers/FlowExecutionEngine    # the runner: stages -> groups -> nodes
  helpers/QueuedExecutionPoller  # safety net for approved runs nobody is driving
  helpers/AuditService           # append-only audit trail
  helpers/JobParamCatalogue      # bundled Active Choices definitions and their evaluated choices
  helpers/GithubContentsClient   # read-only GitHub folder listing (own client, cached 5 min)
  util/                          # CommandLineTokenizer, Placeholders, EmailDomains,
                                 # ReactiveChoiceRules (if/else-if Groovy read as data, never run)
  resources/jenkins/             # job-params.json, script-sources.json
  security/                      # Google id_token verification, JWT issue/parse, login

orchestrator-application/        # bootable module (produces the -exec.jar)
  DeploymentOrchestratorApplication
  config/WebConfig               # CORS + trust-all RestTemplate for the internal Jenkins
  config/SecurityConfig          # stateless bearer-token security
  security/JwtAuthenticationFilter
  controller/                    # one controller per resource + GlobalExceptionHandler
  resources/application.properties, logback/, banner.txt

frontend/
  Dockerfile                     # 2-stage: vite build -> prod-only runtime, tini entrypoint
  server.js                      # serves dist/ + proxies /api to BACKEND_URL (`node server.js`)
  src/api.js                     # one place for the bearer token, error shape and 401 handling
  src/model.js                   # vocabulary shared with the backend enums
  src/App.jsx                    # session + hash routing
  src/components/                # Login, Layout, Logo, FlowList, FlowDesigner, FlowDiagram,
                                 # NodeEditor, ExecutionList, ExecutionDetail, UsersAdmin, Shared
```

### One service, no app types

The API and the execution engine run in the same process. It still scales
horizontally: claiming a run for execution is an atomic conditional `UPDATE`
(`FlowExecutionRepository#claimForExecution`), so however many replicas are running, each release
executes exactly once. The engine also heartbeats the runs it is driving, so a run whose instance
died is noticed within minutes and failed — rather than sitting `RUNNING` forever — and is then
retryable from wherever it stopped.

---

## 4. API

Everything is under `/api`. All of it requires a bearer token except the two sign-in endpoints.

| Method | Path | Role | Purpose |
|---|---|---|---|
| GET | `/api/auth/config` | — | Google client id for the sign-in button |
| POST | `/api/auth/google` | — | Exchange a Google id_token for a session token |
| GET | `/api/auth/me` | any | Confirm the token and return the caller's current role |
| GET | `/api/flows` | any | Flow list |
| GET | `/api/flows/{id}` | any | Flow with its definition |
| POST | `/api/flows` | SRE+ | Create |
| PUT | `/api/flows/{id}` | SRE+ | Update (bumps the version, snapshots the old one) |
| DELETE | `/api/flows/{id}` | SRE+ | Delete (past runs are kept) |
| GET | `/api/flows/{id}/versions` | any | Definition history |
| POST | `/api/flows/{id}/versions/{v}/restore` | SRE+ | Restore an old definition as a new version |
| GET | `/api/executions?flowId=&limit=` | any | Release history |
| GET | `/api/executions/{id}` | any | Full run: nodes, requests, responses, log, decisions |
| GET | `/api/executions/{id}/logs?afterId=` | any | Incremental log tail |
| POST | `/api/executions/trigger/{flowId}` | RM | Create a run |
| POST | `/api/executions/{id}/approve` | RM | Approve and start |
| POST | `/api/executions/{id}/reject` | RM | Reject |
| POST | `/api/executions/{id}/cancel` | RM | Stop |
| POST | `/api/executions/{id}/resume` | RM | Pass a manual gate |
| POST | `/api/executions/{id}/retry` | RM | Re-run the failed nodes |
| PUT | `/api/executions/{id}/nodes/{nodeId}` | RM | Repair a failed node (`retryNow: true` re-runs at once) |
| POST | `/api/executions/{id}/nodes/{nodeId}/skip` | RM | Continue past a failed node |
| POST | `/api/executions/{id}/nodes/{nodeId}/reset` | RM | Queue a skipped/failed node again |
| POST | `/api/executions/{id}/rollback` | RM | Prepare a rollback run |
| POST | `/api/ai/names/node` | SRE+ | AI name for a node from its details (`{stage, groupName, node}`) |
| POST | `/api/ai/names/group` | SRE+ | AI name for a group from its nodes (`{stage, parallel, nodes}`) |
| GET | `/api/jenkins/token` | any | The caller's Jenkins token status (never the token) |
| PUT | `/api/jenkins/token` | any | Set/replace the caller's token (`{token}`); verified against Jenkins first |
| DELETE | `/api/jenkins/token` | any | Remove the caller's token |
| GET | `/api/jenkins/jobs` | any | Cached job catalogue |
| POST | `/api/jenkins/jobs/refresh` | SRE+ | Re-read the catalogue |
| GET | `/api/jenkins/job-parameters?job=` | any | Live build-parameter definitions, Active Choices included |
| POST | `/api/jenkins/job-parameters/choices` | any | Re-evaluate Active Choices for the values picked so far (`{job, values}`) |
| GET | `/api/db/engines` | any | Engines with their configured hosts |
| GET | `/api/users` | RM | Allowed-user list |
| POST | `/api/users` | RM | Upsert by email |
| DELETE | `/api/users/{id}` | RM | Remove |

`GET /actuator/health` is public, for load-balancer and container probes.

---

## 5. Configuration

There is **no `APP_TYPE` / spring profile**. npm-service needs one because it ships seven app types
out of a single jar, each with its own `application-<profile>.properties`; this service ships one,
so all configuration lives in `application.properties` and a profile would select nothing. An
`APP_TYPE` in the environment is still honoured by `start.sh` if a chart sets one, so adding a
second app type later needs no change there. `CONFIG_SERVICE_NAME` is a different variable and is
still required — that is what the config service keys on.

Properties come from the **msgai config service** at startup via
`ai.msg.config:msgai-config-client` — an `EnvironmentPostProcessor` registered through
`META-INF/spring.factories` inside that jar. It reads four **system properties**, which `start.sh`
sets from environment variables:

| System property | start.sh env var | Purpose |
|---|---|---|
| `config.host.url` | `CONFIG_HOST` | config service `/v1/client/register` URL |
| `env.serviceName` | `CONFIG_SERVICE_NAME` | service name to look up |
| `env.region` | `REGION` | region |
| `env` | `APP_ENV` | environment (dev1/qa/prod/…) |


Whatever the config service returns is added as a property source **above** the bundled
`application.properties`, so nothing secret needs to be committed. If the call fails the client
retries 3× and falls back to the bundled files — which is what makes a local run work with
`CONFIG_HOST` unset (the retry stack traces in the log are the client's own behaviour, not a
misconfiguration).

Any property can also be overridden by its `SCREAMING_SNAKE_CASE` environment variable — **except
one the config service also returns**: the client adds its values with `addFirst`, above
environment variables too, so for those keys an env var in the task definition is silently ignored.
Keep each key in exactly one place. Values are read once at startup; a config push needs a redeploy.

### What has to be set for a real deployment

```properties
# state store — the Aurora WRITER endpoint (the orchestrator writes on every node transition)
spring.jpa.orchestrator.datasource.url=jdbc:mysql://<writer>:3306/deployment_orchestrator?useSSL=true&requireSSL=false
spring.jpa.orchestrator.datasource.user=...
spring.jpa.orchestrator.datasource.password=...

# google sso
orchestrator.auth.google.client-id=<oauth web client id>
orchestrator.auth.jwt.secret=<32+ byte random string>
orchestrator.auth.jenkins-token-key=<random string>   # encrypts users' Jenkins tokens; defaults to the JWT secret
orchestrator.auth.allowed-domains=netomi.com
orchestrator.auth.bootstrap-release-managers=you@netomi.com   # first login only, see below

# jenkins
orchestrator.jenkins.url=https://jenkins.internal.netomi.com
# no jenkins user/token — each user saves their own API token in the UI (see "Jenkins tokens")
orchestrator.jenkins.job-filter-regex=.*      # narrow to declutter the job picker

# ai naming — the in-house LLM gateway (OpenAI Responses API); blank url turns it off
orchestrator.ai.gateway-url=http://llm-gw-qa.internal.netomi.com/openai-api/v1/responses
orchestrator.ai.model=gpt-5.1-2025-11-13

# github, read-only Contents access — lists choices for Active Choices parameters such as
# config-update's ServiceName (jenkins/script-sources.json); without it those stay text boxes
orchestrator.github.token=...

# query targets — one credential for every host of every engine
orchestrator.db.username=orchestrator
orchestrator.db.password=...
orchestrator.db.engines.aurora-mysql.hosts=aurora-devops.internal:3306,aurora-qa.internal
orchestrator.db.engines.mysql.hosts=db-studio-qa.internal.netomi.com:3306
orchestrator.db.engines.postgres.hosts=pg-analytics.internal:5432
```

The engine host list is config, not a table, so onboarding a database is a config push and a flow
definition can never smuggle in a host operators have not sanctioned — `FlowValidator` rejects an
unknown host at save time, and `DbQueryNodeExecutor` rejects it again at run time.

> **Env-var form:** `DbTargetConfig` reads each key literally with `@Value`, and Spring resolves an
> environment variable for it by turning both the dots and the hyphen into underscores — so
> `orchestrator.db.engines.aurora-mysql.hosts` is `ORCHESTRATOR_DB_ENGINES_AURORA_MYSQL_HOSTS`.
> There is one property per engine and no lenient key matching; `DbTargetConfigBindingTest` pins
> this, because a misspelled name fails silently as an engine with no hosts.

### Active Choices parameters

Jenkins' REST api returns **no choices** for Active Choices parameters — they only exist as Groovy
run on the build page — so on their own they would render as text boxes. For the jobs listed in
`orchestrator-core/src/main/resources/jenkins/job-params.json` (same format as the Jenkins seed
config; today `config-manager-operation-execution-new` and `config-update`), the designer shows them
as selects that update when a referenced parameter changes. Nothing is executed, here or on Jenkins:

- **Inline `paramGroovyScript`** in the usual if / else-if shape (`NAME == 'value'` joined by `&&`,
  each branch returning a literal list) is read as data by `ReactiveChoiceRules`. Any other shape
  is rejected and stays a text box, with a hint saying why.
- **`paramScriptId`** (a Scriptler file on Jenkins) works only when `jenkins/script-sources.json`
  maps it to the GitHub folder it lists — e.g. `loadConfigManagerServiceNamesFromGithub.groovy` →
  `msgai/devops` `application_config_metadata/runtime_static_configs/{ClusterName}-existing`. That
  needs `orchestrator.github.token`; without it the parameter stays a text box saying so.
- `CHECKBOX` / `MULTI_SELECT` parameters render as a checkbox list and are sent comma-separated.
- Live Jenkins stays authoritative for *which* parameters exist; the bundled file only adds choices
  (and stands in entirely when Jenkins is unreachable).

To cover another job, add its seed-config entry to `job-params.json` and redeploy. The copy does not
follow the seed config automatically — update it when the job's parameters change.

### Google SSO setup

1. Create an **OAuth 2.0 Web application** client in Google Cloud Console.
2. Authorised JavaScript origins: the frontend origin — `http://localhost:3000` for local,
   plus the deployed hostname. No redirect URI is needed; the browser gets the id_token directly.
3. Set `orchestrator.auth.google.client-id`. The frontend reads it from `/api/auth/config`, so the
   same frontend image works in every environment.

Two gates apply on every login: the Google token must verify (signature, expiry, issuer, **and
audience = our client id**) and be on an allowed domain, *and* there must be an enabled `app_user`
row. A valid Google account with no row gets a 403 that says so.

**Bootstrap:** on a fresh database nobody can sign in, because signing in needs a row and creating
a row needs a signed-in release manager. `orchestrator.auth.bootstrap-release-managers` breaks that
deadlock — the listed emails are seeded as `RELEASE_MANAGER` **only when `app_user` is empty**, so
it can never silently re-grant access somebody revoked.

### AI-generated names

In the designer, a node is named by the in-house LLM gateway once its details are filled in (a
Jenkins job picked, a curl command or a query entered), and a group once all of its nodes have names.
Names marked ✨ are regenerated when the details change; typing a name turns that off for that node
or group, and clearing it asks again. Saved flows are not renamed on open — only on an edit.

What is sent: the node's type, job and parameters, curl command, or SQL, **with credentials masked**
(`SecretMasker`, as in the logs), plus the stage and group name. Names are de-duplicated across the
flow. If the gateway is down or `orchestrator.ai.gateway-url` is blank, names simply stay as typed —
and a blank one still gets the backend's default on save.

### Jenkins tokens

There is no shared Jenkins credential. Every Jenkins call is made as a person, with **their own API
token** and **their sign-in email as the Jenkins username**:

- Designer calls (job list, parameters) use the signed-in user's token.
- A run's Jenkins nodes use the token of whoever **last started it** — the approver, then whoever
  resumes or retries it (`flow_execution.run_as`). Builds show up in Jenkins under that person.

Each user adds theirs under **Jenkins token** in the header (Jenkins → their user → Configure →
API Token). It is checked against `/me/api/json` before it is stored, and stored AES-GCM-encrypted
with `orchestrator.auth.jenkins-token-key` (falls back to the JWT secret).

When Jenkins answers **401** for a saved token it is marked invalid, and the API replies 403 with
`code: JENKINS_TOKEN_INVALID` (or `JENKINS_TOKEN_MISSING`); the UI opens the token dialog on either.
Approve / resume / retry check for a usable token *before* starting, so a missing token is fixed and
the button pressed again instead of failing a node mid-release. A node whose token is rejected
mid-run fails with that message and no build triggered; update the token and retry.

Existing databases need `sql/migrations/2026-10-28-per-user-jenkins-tokens.sql` applied once.

---

## 6. Security notes

- **cURL steps do not use a shell.** The pasted command is tokenized quote-aware
  (`CommandLineTokenizer`) and the tokens go straight to `ProcessBuilder`, and the first token must
  be `curl`. So `curl https://host ; rm -rf /` passes `;`, `rm`, `-rf`, `/` to curl as literal
  arguments — it does not run anything. This matters because a flow definition is written by an
  SRE and executed by the backend process; through a shell, a curl step would be a remote shell.
- **Session tokens are re-validated against the database on every request.** The role in the JWT is
  not trusted, so disabling an account or demoting a release manager takes effect on their next
  request rather than whenever their 12-hour token expires.
- **Query nodes can write.** Tick *read-only* on verification queries and the connection is opened
  read-only, so a `SELECT` typo'd as an `UPDATE` is refused by the server.
- **The shared query credential's blast radius is every host you list.** Scope its grants
  accordingly — it is reachable by anyone who can edit a flow.
- **Jenkins TLS verification is off** for the `RestTemplate` in `WebConfig`, because the internal
  Jenkins presents a self-signed certificate. It is scoped to that one bean.
- **CORS** defaults to `*` (`orchestrator.web.allowed-origin-patterns`). In dev and in the container
  the frontend proxies `/api`, so requests are same-origin and CORS never applies; narrow it if the
  backend is ever exposed to a browser on another origin.
- **`maven/settings/settings.xml` contains the live `msgai-artifact-repo` access key**, copied
  verbatim from npm-service. This is a git repo, so it will land in history on commit. Add it to
  `.gitignore` or move it to a Jenkins credential binding if that is not wanted.

---

## 7. Build

```bash
./mvnw -s maven/settings/settings.xml clean package
# -> orchestrator-application/target/orchestrator-application-1.0-SNAPSHOT-exec.jar
```

`maven/settings/settings.xml` carries the `msgai-artifact-repo` S3 credentials, so the private
dependencies — `msgai-config-client` among them — resolve without extra setup.

```bash
./mvnw -s maven/settings/settings.xml test     # 100 tests
```

Tests cover the logic that is easy to get subtly wrong and cheap to pin down: the curl tokenizer's
behaviour on hostile and multi-line input, placeholder resolution, JDBC url construction per
engine, engine/host matching, the flow validator's rejections, Jenkins folder-path encoding, the
Active Choices rules and catalogue (against the real bundled file), and the model defaults (see the comment in `CurlSpec` for why those have a test at all).

---

## 8. Run it: docker compose

```bash
cp .env.example .env                          # fill in GOOGLE_CLIENT_ID, JWT_SECRET, GITHUB_TOKEN
./mvnw -s maven/settings/settings.xml clean package -DskipTests
docker compose up --build
```

For CMR build lookup, add `JIRA_BASE_URL=https://pomsgai.atlassian.net`, your Atlassian login
`JIRA_EMAIL`, and `JIRA_API_TOKEN` to `.env`. In a flow's designer, enter a CMR key and choose
**Load Jenkins builds**. Matching Jenkins nodes get the build number from the CMR's **Deployment
Steps** field (and their CMR parameter when present); save the flow to persist the values. A job
must expose one build-number parameter in Jenkins for its number to be filled automatically.

| Service | Address | Notes |
|---|---|---|
| `mysql` | `localhost:3306` | schema auto-applied from `sql/schema.sql` on a fresh volume |
| `backend` | `localhost:7432` | health at `/actuator/health` |
| `frontend` | `localhost:3000` | production bundle, `BACKEND_URL=http://backend:7432` |

For the local no-login dashboard, Compose uses `JIRA_EMAIL` as the user identity (and Jenkins
username) unless `LOCAL_USER_EMAIL` is set. Set `LOCAL_USER_EMAIL` to the exact Jenkins login ID if
it differs from the Jira email, then restart the local stack and save that account's Jenkins token.

Compose overrides the backend's `BASE_IMAGE` with a public `eclipse-temurin:23-jdk-alpine` so it
works without ECR access; Jenkins builds use the private base baked into the `Dockerfile`.

Host `8080` is deliberately unused — Jenkins commonly owns it — so the frontend container's
internal `8080` is published on `3000`, matching the port `npm run dev` uses.

`docker compose down` to stop; add `-v` to wipe the volume and the release history.

## 9. Run it: without compose

```bash
# 1. schema, once
mysql -h <host> -u <admin> -p < orchestrator-repository/src/main/resources/sql/schema.sql

# 2. backend, the same way start.sh does in the container
java -jar \
  -Dconfig.host.url=$CONFIG_HOST \
  -Denv.serviceName=deployment-orchestrator \
  -Denv.region=us-east-1 \
  -Denv=local \
  orchestrator-application/target/orchestrator-application-1.0-SNAPSHOT-exec.jar

# 3. frontend
cd frontend
npm install
npm run dev            # http://localhost:3000, proxies /api/* to http://localhost:7432
```

`VITE_BACKEND_URL=http://localhost:9000 npm run dev` points the dev proxy elsewhere.

### Container serving

`npm run dev` is Vite; in a container there is no Vite, so `server.js` does the two jobs the dev
server was doing: serve `frontend/dist` (immutable caching on Vite's content-hashed assets,
`no-cache` on `index.html`, SPA fallback), and proxy `/api/*` to `BACKEND_URL` preserving the
prefix — the bundle calls the backend with **relative** urls, so `/api` has to be same-origin with
the page. An unreachable backend gets a clear `502` rather than the app shell.

It reads `PORT` (default `8080`) and `BACKEND_URL` (default `http://localhost:7432`, with a
startup warning when unset — on ECS it must be set, see below). `GET /healthz` backs the
healthcheck; the image itself defines none, so compose and the ECS task definition each declare it.

`frontend/Dockerfile` is two-stage by necessity: `vite` and `@vitejs/plugin-react` are
devDependencies, so the prod-only `npm ci --omit=dev` runtime stage cannot build the bundle.

### ECS: two services

Backend and frontend are separate ECS services, each redeployed by its own pipeline. The pipelines
only run `aws ecs update-service --force-new-deployment` against a service that already exists, so
the task definitions — and every environment variable below — are created and changed in ECS, not
in this repo.

| | Backend | Frontend |
|---|---|---|
| ECS service | `deployment-orchestrator-backend` | `deployment-orchestrator-frontend` |
| Image (ECR) | `deployment-orchestrator-backend` | `deployment-orchestrator-frontend` |
| Pipeline | `build-backend-knox.Jenkinsfile` | `build-fronend-knox.Jenkinsfile` |
| Container port | `7432` | `8080` |
| Environment | `APP_ENV`, `CONFIG_HOST`, `CONFIG_SERVICE_NAME=deployment-orchestrator`, `REGION`, `XMS_VALUE`, `XMX_VALUE` | `BACKEND_URL=http://<backend internal address>:7432`, `PORT=8080` |
| Health check | `curl -fsS http://127.0.0.1:7432/actuator/health` | `node -e "fetch('http://127.0.0.1:8080/healthz').then(r=>process.exit(r.ok?0:1)).catch(()=>process.exit(1))"` (no curl in the image) |
| Reachable from | the frontend only | the load balancer users hit |

- **`BACKEND_URL` is the one setting that makes the pair work.** The two run in different tasks, so
  the frontend's `localhost` default is wrong on ECS. Point it at the backend's internal address —
  an ECS Service Connect / Cloud Map name for `deployment-orchestrator-backend`, or an internal load balancer in
  front of it. The browser never calls the backend directly: the bundle uses relative `/api` urls
  and the frontend proxies them, so CORS stays out of the picture.
- **Security groups:** the backend's allows `7432` from the frontend's security group (plus the
  internal load balancer's, if you use one) and nothing else; only the frontend is behind the
  user-facing load balancer.
- **Idle timeouts:** `server.js` never times out a proxied request, but each load balancer on the
  path cuts idle connections at 60s by default — raise it (e.g. 300s) so a slow Jenkins call is
  not dropped mid-request.
- **Memory:** the backend heap is fixed by `XMX_VALUE`; give the container roughly 512 MB above it
  for non-heap memory and curl subprocesses, or it is killed for exceeding its limit.
- **Deploys are independent.** While the backend redeploys the frontend answers `/api` with a clear
  `502` and recovers by itself. A backend deploy does fail any release that is mid-run (a replaced
  task stops heartbeating, and ECS allows at most 120s to stop), so deploy it outside release
  windows.
- **Google SSO:** add the frontend's public hostname to the OAuth client's authorised JavaScript
  origins (see above).

---

## 10. How a release runs

1. A release manager triggers a flow. Its **current definition is snapshotted onto the run**, so
   editing the flow afterwards changes the next release, never this one. The one exception is a
   release manager repairing a *failed* node of that run (step 6) — recorded in the log and the
   audit trail, and never permitted for a node that already ran successfully.
2. The run lands `PENDING_APPROVAL` (or `APPROVED` if the trigger self-approved — recorded as a
   self-approval either way). Node rows are created up front, so the plan is visible before
   anything executes.
3. On approval the engine claims the run and walks pre-deployment → deployment → post-deployment;
   inside a stage, groups in order; inside a group, `PARALLEL` fans out and `SEQUENTIAL` chains.
4. Every node transition is committed before the next node starts, so the UI follows the run live
   and a crash leaves a truthful record.
5. A failed node halts the release unless it is marked *continue on failure*. A `MANUAL_GATE` parks
   the run as `PAUSED` until a release manager resumes it.
6. **Retry** resets the failed nodes and re-runs them. Resume is decided **per node**, not per
   stage — so a retry of a run where two of three parallel jobs passed re-triggers only the third,
   and a node added to the flow after a failure still gets its turn.

   A failed node can also be **repaired in place** (fix the query, correct a build parameter) and
   re-run, or **skipped** so the release proceeds without it. Both are release-manager only, both
   are refused for a node that already succeeded, and a repaired node is re-validated — so it still
   cannot be pointed at an unsanctioned database host or turned into a shell command. The repair
   applies to *this run only*: the flow keeps its original definition, so fix it there too if the
   next release needs the same change.
7. **Rollback** builds a *new* run from the succeeded nodes' declared rollback actions, in reverse
   order, one sequential group each — if the release migrated a schema and then deployed, undoing
   redeploys the old build before reverting the schema. It needs its own approval, and the original
   run is left untouched so the record of what went wrong survives.

`${PLACEHOLDER}` references in build parameters, queries and curl commands resolve from the run's
metadata, which the release manager fills in when triggering. An unknown key is left visibly
unresolved rather than blanked.

**Retention:** `orchestrator.execution.history-retention-days` (90 by default); finished runs older
than that are deleted by a scheduled sweep, and node rows, logs and approvals cascade.

---

## 11. Worth knowing before production

- **Schema management is manual.** `ddl-auto=none`, same as npm-service — `sql/schema.sql` is the
  source of truth and is applied out of band. It is idempotent, so re-running it is safe.
- **The app will not start without a reachable database.** The Hikari pool is initialised eagerly
  when the entity manager factory is built.
- **An unreachable Jenkins does not stop startup.** The job catalogue is empty and the designer
  says so; *Refresh jobs* picks it up once Jenkins is back.
- **Cancelling a running release stops it after the node in flight finishes.** An
  already-triggered Jenkins build cannot be recalled, and pretending otherwise would be worse.
- **A curl step's `-w` status trailer appears once per URL.** A command with several URLs reports
  the last one's status; the full body is captured either way.
