# Frontend image: the built SPA plus server.js, which serves dist/ and proxies /api to the backend.
#
# Two stages by necessity: vite and @vitejs/plugin-react are devDependencies, so the prod-only
# runtime stage cannot build the bundle. The build stage installs everything and emits dist/; the
# runtime stage installs prod deps only and serves dist/ through server.js.
#
# On ECS this is its own service (deployment-orchestrator-frontend), separate from the backend's
# (deployment-orchestrator-backend), so BACKEND_URL must be set in its task definition to the backend's internal
# address — see "ECS: two services" in the README. The localhost default only suits a local run.
ARG NODE_IMAGE=node:24-bookworm-slim

# ---------- build ----------
FROM ${NODE_IMAGE} AS build

WORKDIR /build

# No compiler toolchain: the only dependencies with install scripts are esbuild, which fetches a
# prebuilt binary, and fsevents, which is macOS-only and skipped on Linux.

# Copy the manifests first so `npm ci` is cached until a dependency actually changes.
COPY package.json package-lock.json .npmrc ./
RUN npm ci

COPY . .
RUN npm run build

# ---------- runtime ----------
FROM ${NODE_IMAGE} AS runtime

ENV NODE_ENV=production
ENV PORT=8080
# No BACKEND_URL default here on purpose: server.js warns at startup when it is unset, which a
# baked-in value would hide.

WORKDIR /apps/deployment-orchestrator-frontend

RUN apt-get update \
  && apt-get install -y --no-install-recommends tini \
  && rm -rf /var/lib/apt/lists/*

COPY --chown=node:node package.json package-lock.json .npmrc ./
RUN npm ci --omit=dev && npm cache clean --force

COPY --chown=node:node server.js ./
COPY --chown=node:node --from=build /build/dist ./dist

USER node

EXPOSE 8080

# node directly, not `npm run server`: with npm in between, SIGTERM reaches npm rather than
# server.js, whose handler closes the listener so in-flight requests finish during a deploy.
ENTRYPOINT ["tini", "--"]
CMD ["node", "server.js"]
