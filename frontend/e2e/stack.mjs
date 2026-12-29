// Dựng môi trường E2E riêng, không đụng DB thật:
//   PostgreSQL 17 trong Docker (container perfume-e2e-db, cổng 127.0.0.1:55432, dữ liệu mẫu db/seed)
//   + backend Spring (jar) ở cổng 8089 với tài khoản admin test.
// Playwright gọi file này qua webServer; globalTeardown xóa container.
// E2E_SKIP_BUILD=1 để bỏ bước build jar (khi jar đã mới).
import { spawn, spawnSync } from "node:child_process";
import { readdirSync, mkdtempSync } from "node:fs";
import { join, resolve } from "node:path";
import { tmpdir } from "node:os";

const root = resolve(import.meta.dirname, "../..");
const backend = join(root, "backend");
export const E2E = {
  container: "perfume-e2e-db", dbPort: 55432, apiPort: 8089,
  adminEmail: "admin@e2e.local", adminPassword: "e2e-admin-password-123",
};

function run(cmd, args, opts = {}) {
  const r = spawnSync(cmd, args, { stdio: "inherit", shell: process.platform === "win32", ...opts });
  if (r.status !== 0 && !opts.allowFail) throw new Error(`${cmd} ${args.join(" ")} -> exit ${r.status}`);
  return r;
}

run("docker", ["rm", "-f", E2E.container], { allowFail: true, stdio: "ignore" });
run("docker", ["run", "-d", "--rm", "--name", E2E.container, "-e", "POSTGRES_DB=perfume", "-e", "POSTGRES_USER=shop",
  "-e", "POSTGRES_PASSWORD=shop", "-p", `127.0.0.1:${E2E.dbPort}:5432`, "postgres:17-alpine"]);

if (!process.env.E2E_SKIP_BUILD) run("mvn", ["-q", "-f", join(backend, "pom.xml"), "package", "-DskipTests"]);

for (let i = 0; i < 60; i++) {
  const r = spawnSync("docker", ["exec", E2E.container, "pg_isready", "-U", "shop", "-d", "perfume"], { stdio: "ignore" });
  if (r.status === 0) break;
  await new Promise((ok) => setTimeout(ok, 1000));
}

const jar = readdirSync(join(backend, "target")).find((f) => /^perfume-api-.*\.jar$/.test(f));
if (!jar) throw new Error("Không thấy backend/target/perfume-api-*.jar");
const env = {
  ...process.env,
  SERVER_PORT: String(E2E.apiPort),
  DB_URL: `jdbc:postgresql://127.0.0.1:${E2E.dbPort}/perfume`, DB_USER: "shop", DB_PASSWORD: "shop",
  FLYWAY_LOCATIONS: "classpath:db/migration,classpath:db/seed",
  JWT_SECRET: "e2e-only-secret-0123456789abcdef0123456789abcdef",
  ADMIN_EMAIL: E2E.adminEmail, ADMIN_PASSWORD: E2E.adminPassword,
  APP_RATELIMIT_ENABLED: "false",
  CORS_ORIGINS: "http://localhost:5179", PASSKEY_ORIGINS: "http://localhost:5179",
  UPLOAD_DIR: mkdtempSync(join(tmpdir(), "perfume-e2e-uploads-")),
  STORAGE_TYPE: "local", CACHE_TYPE: "caffeine",
  REDIS_PORT: "6", // không dùng Redis (rate limit/caches tự dùng bộ nhớ)
  N8N_WEBHOOK_URL: "", OTEL_TRACES_ENABLED: "false", SPRING_PROFILES_ACTIVE: "",
};
const java = spawn("java", ["-jar", join(backend, "target", jar)], { env, stdio: "inherit" });
const stop = () => { java.kill(); spawnSync("docker", ["rm", "-f", E2E.container], { stdio: "ignore" }); process.exit(0); };
process.on("SIGINT", stop); process.on("SIGTERM", stop);
java.on("exit", (c) => { spawnSync("docker", ["rm", "-f", E2E.container], { stdio: "ignore" }); process.exit(c ?? 0); });
