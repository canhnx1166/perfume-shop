import { test, expect, type Page } from "@playwright/test";
import { uniqueEmail } from "./helpers";

/** Passkey trên Chromium thật với thiết bị ảo (CDP WebAuthn): chạy đúng mã WebAuthn của trình duyệt, chỉ thay phần quét vân tay. */
async function virtualDevice(page: Page) {
  const cdp = await page.context().newCDPSession(page);
  await cdp.send("WebAuthn.enable");
  const { authenticatorId } = await cdp.send("WebAuthn.addVirtualAuthenticator", { options: {
    protocol: "ctap2", transport: "internal", hasResidentKey: true, hasUserVerification: true, isUserVerified: true,
    automaticPresenceSimulation: true,
  } });
  return { fingerprint: (ok: boolean) => cdp.send("WebAuthn.setUserVerified", { authenticatorId, isUserVerified: ok }) };
}

test("Passkey: thêm ở trang hồ sơ, đăng nhập bằng vân tay, vân tay sai bị chặn, xóa thì không vào được", async ({ page }) => {
  const device = await virtualDevice(page);
  const password = "matkhau-e2e-123";
  const passkeyButton = page.getByRole("button", { name: "Dùng vân tay/khuôn mặt" });

  await page.goto("/dang-ky");
  await page.getByLabel("Họ tên").fill("Khách Passkey");
  await page.getByRole("textbox", { name: "Email" }).fill(uniqueEmail("passkey"));
  await page.getByLabel("Mật khẩu (tối thiểu 8 ký tự)").fill(password);
  await page.getByLabel("Nhập lại mật khẩu").fill(password);
  await page.getByRole("button", { name: "Đăng ký" }).click();
  await expect(page).toHaveURL(/\/$/);

  await page.goto("/tai-khoan");
  const panel = page.getByRole("region", { name: /Passkey/ });
  await expect(panel).toContainText("Chưa có Passkey nào.");
  await panel.getByLabel("Tên thiết bị").fill("Laptop E2E");
  await panel.getByLabel("Nhập mật khẩu để xác nhận").fill("sai-mat-khau");
  await panel.getByRole("button", { name: "Thêm Passkey" }).click();
  await expect(panel.getByRole("alert")).toContainText("Mật khẩu không đúng");
  await panel.getByLabel("Nhập mật khẩu để xác nhận").fill(password);
  await panel.getByRole("button", { name: "Thêm Passkey" }).click();
  await expect(panel.locator(".addr-item")).toContainText("Laptop E2E");
  if (process.env.E2E_SHOTS) await page.screenshot({ path: `${process.env.E2E_SHOTS}/passkey-ho-so.png`, fullPage: true });

  const signOut = () => page.evaluate(() => localStorage.removeItem("perfume_auth"));
  await signOut();
  await page.goto("/dang-nhap");
  await expect(passkeyButton).toBeVisible();
  if (process.env.E2E_SHOTS) await page.screenshot({ path: `${process.env.E2E_SHOTS}/passkey-dang-nhap.png` });
  await device.fingerprint(false);
  await passkeyButton.click();
  await expect(page.locator(".error")).toContainText("Chưa xác nhận được");
  await device.fingerprint(true);
  await passkeyButton.click();
  await expect(page).toHaveURL(/\/$/);

  await page.goto("/tai-khoan");
  await expect(panel.locator(".addr-item")).toContainText("dùng gần nhất");
  page.once("dialog", (d) => d.accept());
  await panel.getByRole("button", { name: "Xóa" }).click();
  await expect(panel).toContainText("Chưa có Passkey nào.");

  await signOut();
  await page.goto("/dang-nhap");
  await passkeyButton.click(); // thiết bị vẫn còn khóa cũ, server phải từ chối
  await expect(page.locator(".error")).toContainText("có thể đã bị xóa");
});
