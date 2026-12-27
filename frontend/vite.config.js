import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
import tailwindcss from "@tailwindcss/vite";
const proxy = Object.fromEntries(
  ["/api", "/docs", "/swagger-ui", "/v3", "/actuator"].map((p) => [
    p,
    { target: "http://127.0.0.1:8090", changeOrigin: false },
  ]),
);
const allowedHosts = process.env.CODEX_PREVIEW_HOST
  ? [process.env.CODEX_PREVIEW_HOST]
  : [];
export default defineConfig({
  plugins: [react(), tailwindcss()],
  css: { postcss: { plugins: [] } },
  build: { rollupOptions: { output: { manualChunks: { map: ["leaflet"] } } } },
  server: { proxy, allowedHosts },
  preview: { proxy, allowedHosts },
});
