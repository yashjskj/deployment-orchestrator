# Two stages by necessity: vite and @vitejs/plugin-react are devDependencies, so the prod-only
# runtime stage cannot build the bundle. The build stage installs everything and emits dist/; the
# runtime stage installs prod deps only and serves dist/ through server.js.

# ---------- build ----------
FROM node:24-bookworm-slim AS build

WORKDIR /build

# node-gyp toolchain, in case a transitive dependency needs to compile.
RUN apt-get update \
  && apt-get install -y --no-install-recommends g++ make python3 git \
  && rm -rf /var/lib/apt/lists/*

# Copy the manifests first so `npm ci` is cached until a dependency actually changes.
COPY package.json package-lock.json .npmrc ./
RUN npm ci

COPY . .
RUN npm run build

# ---------- runtime ----------
FROM node:24-bookworm-slim AS runtime

ENV NODE_ENV=production
ENV PORT=8080
ENV BACKEND_URL=http://localhost:7432

WORKDIR /apps/deployment-orchestrator-frontend

RUN apt-get update \
  && apt-get install -y --no-install-recommends tini \
  && rm -rf /var/lib/apt/lists/*

COPY package.json package-lock.json .npmrc ./
RUN npm ci --omit=dev && npm cache clean --force

COPY server.js ./
COPY --from=build /build/dist ./dist

RUN chown -R node:node /apps/deployment-orchestrator-frontend
USER node

EXPOSE 8080

# tini reaps and forwards signals; server.js closes the listener on SIGTERM so in-flight requests
# finish instead of being cut off mid-deployment.
ENTRYPOINT ["tini", "--"]
CMD ["npm", "run", "server"]
