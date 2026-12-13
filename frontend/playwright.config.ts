import { defineConfig, devices } from "@playwright/test";

/**
 * E2E giao diện (Playwright). Chạy: npm run e2e   (cần Docker, Java 21, Maven)
 *
 * Mặc định tự dựng môi trường riêng, không đụng dữ liệu thật (xem e2e/stack.mjs):
 *   PostgreSQL test (Docker, 127.0.0.1:55432, dữ liệu mẫu) + backend :8089 + Vite :5179.
 * Muốn chạy trên môi trường có sẵn (vd staging): đặt E2E_BASE_URL, E2E_ADMIN_EMAIL, E2E_ADMIN_PASSWORD.
 */
const external = process.env.E2E_BASE_URL;
const baseURL = external ?? "http://localhost:5179";
if (!external) {
  // tài khoản admin test do e2e/stack.mjs tạo trong DB test
  process.env.E2E_ADMIN_EMAIL = "admin@e2e.local";
  process.env.E2E_ADMIN_PASSWORD = "e2e-admin-password-123";
}

export default defineConfig({
  testDir: "./e2e",
  timeout: 60_000,
  expect: { timeout: 10_000 },
  fullyParallel: false,
  workers: 1,
  retries: process.env.CI ? 1 : 0,
  reporter: [["list"], ["html", { open: "never", outputFolder: "playwright-report" }]],
  globalTeardown: "./e2e/global-teardown.ts",
  use: {
    baseURL,
    locale: "vi-VN",
    trace: "retain-on-failure",
    screenshot: "only-on-failure",
  },
  projects: [{ name: "desktop", use: { ...devices["Desktop Chrome"] } }],
  webServer: external ? undefined : [
    {
      command: "node e2e/stack.mjs",
      url: "http://localhost:8089/actuator/health/readiness",
      timeout: 300_000,
      reuseExistingServer: !process.env.CI,
      stdout: "ignore",
      stderr: "pipe",
    },
    {
      command: "npx vite --port 5179 --strictPort --bypass-lock",
      url: baseURL,
      env: { API_URL: "http://localhost:8089" },
      timeout: 60_000,
      reuseExistingServer: !process.env.CI,
    },
  ],
});
