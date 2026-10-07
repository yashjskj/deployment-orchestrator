// Production static server for the built SPA — what `npm run server` (and the Dockerfile's tini
// entrypoint) runs.
//
// Why this rather than `vite preview`: the bundle calls the backend with RELATIVE urls
// (fetch("/api/...")), which only works when /api is same-origin with the page. In dev,
// vite.config.js's proxy does that. In a container there is no Vite, so this server does the same
// two jobs: serve dist/, and proxy /api to the backend.

import express from 'express'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import { createProxyMiddleware } from 'http-proxy-middleware'

const __dirname = path.dirname(fileURLToPath(import.meta.url))

const PORT = Number(process.env.PORT || 8080)
const BACKEND_URL = process.env.BACKEND_URL || 'http://localhost:7432'
if (!process.env.BACKEND_URL) {
  // Right for a local run, wrong on ECS where the backend is a separate service — say so up front
  // rather than letting every /api call 502.
  console.warn(`BACKEND_URL is not set; proxying /api to ${BACKEND_URL}`)
}
const DIST_DIR = path.join(__dirname, 'dist')

const app = express()
app.disable('x-powered-by')

// Liveness/readiness — backs the compose and k8s healthchecks.
app.get('/healthz', (_req, res) => res.type('text/plain').send('ok'))

app.use(
  createProxyMiddleware({
    // pathFilter rather than app.use('/api', ...): Express strips the mount path, and the backend
    // maps /api/flows, not /flows. Vite's dev proxy forwards the prefix intact and so must this.
    pathFilter: '/api',
    target: BACKEND_URL,
    changeOrigin: true,
    xfwd: true,
    // Triggering a release can sit on a Jenkins build; don't cut requests off at a default
    // socket timeout.
    proxyTimeout: 0,
    timeout: 0,
    on: {
      error: (err, _req, res) => {
        console.error(`[proxy] ${BACKEND_URL} -> ${err.code || err.message || err}`)
        if (res && !res.headersSent && typeof res.status === 'function') {
          res.status(502).json({ message: `Backend unreachable at ${BACKEND_URL}` })
        }
      },
    },
  }),
)

// Vite emits content-hashed asset filenames, so those are immutable; index.html is not.
app.use(
  express.static(DIST_DIR, {
    index: false,
    setHeaders: (res, filePath) => {
      res.setHeader(
        'Cache-Control',
        filePath.endsWith('index.html') ? 'no-cache' : 'public, max-age=31536000, immutable',
      )
    },
  }),
)

// SPA fallback: anything not matched above renders the app shell.
app.use((_req, res) => {
  res.setHeader('Cache-Control', 'no-cache')
  res.sendFile(path.join(DIST_DIR, 'index.html'))
})

const server = app.listen(PORT, '0.0.0.0', () => {
  console.log(`frontend listening on http://0.0.0.0:${PORT}`)
  console.log(`proxying /api -> ${BACKEND_URL}`)
})

// tini forwards SIGTERM/SIGINT; close the listener so in-flight requests finish.
for (const signal of ['SIGTERM', 'SIGINT']) {
  process.on(signal, () => {
    console.log(`${signal} received, shutting down`)
    server.close(() => process.exit(0))
  })
}
