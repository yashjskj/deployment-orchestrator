import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// Proxies /api to the backend during `npm run dev`, so the app can use relative
// fetch("/api/...") calls everywhere. server.js reproduces exactly this for the
// container, where there is no Vite — see the comment there.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 3000,
    proxy: {
      "/api": {
        target: process.env.VITE_BACKEND_URL || "http://localhost:7432",
        changeOrigin: true,
      },
    },
  },
});
