import { spawnSync } from "node:child_process";

/** Xóa container DB của E2E (webServer bị dừng bằng kill nên không tự dọn được trên Windows). */
export default function teardown() {
  if (!process.env.E2E_BASE_URL) spawnSync("docker", ["rm", "-f", "perfume-e2e-db"], { stdio: "ignore" });
}
