// Local single-command launcher for already built artifacts and existing Compose dependencies.
import { spawn, execFileSync } from "node:child_process";
import { setTimeout as sleep } from "node:timers/promises";
import { resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { parseEnv } from "node:util";
import { readFileSync } from "node:fs";
process.chdir(fileURLToPath(new URL("..", import.meta.url)));
const env = parseEnv(readFileSync(".env", "utf8"));
if (process.env.CODEX_PREVIEW_HOST)
  env.FRONTEND_URL = "https://" + process.env.CODEX_PREVIEW_HOST;
execFileSync("docker", ["compose", "start", "db", "mq", "redis"], {
  stdio: "inherit",
});
let web;
const api = spawn(
  "java",
  ["-Xmx768m", "-jar", "backend/target/tomato-1.0.0.jar"],
  {
    stdio: "inherit",
    env: {
      ...process.env,
      ...env,
      SERVER_PORT: "8090",
      SERVER_ADDRESS: "127.0.0.1",
    },
  },
);
api.once("exit", (code) => {
  web?.kill();
  process.exit(code ?? 1);
});
for (const sig of ["SIGTERM", "SIGINT"])
  process.on(sig, () => {
    web?.kill();
    api.kill();
  });
for (let i = 0; i < 120; i++) {
  const ok = await fetch("http://127.0.0.1:8090/actuator/health")
    .then((r) => r.ok)
    .catch(() => false);
  if (ok) break;
  if (i === 119) {
    api.kill();
    throw new Error("Backend health check timed out");
  }
  await sleep(1000);
}
web = spawn(
  process.execPath,
  [
    "node_modules/vite/bin/vite.js",
    "preview",
    "--host",
    "0.0.0.0",
    "--port",
    "3000",
    "--strictPort",
  ],
  { cwd: resolve("frontend"), stdio: "inherit" },
);
web.once("exit", () => api.kill());
