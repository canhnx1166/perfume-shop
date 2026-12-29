import { test, expect } from "@playwright/test";
import { adminCreds, adminToken, apiContext, archiveProduct, createProduct, fillCheckoutAddress, setOrderStatus, type Fixture } from "./helpers";

/** Chọn từng món trong giỏ để thanh toán, mua kèm deal sốc, combo. */
test.describe("Chọn món trong giỏ, mua kèm và combo", () => {
  let a: Fixture, b: Fixture, c: Fixture; let token: string;
  const codes: string[] = [];

  test.beforeAll(async ({ baseURL }) => {
    const api = await apiContext(baseURL!);
    token = await adminToken(api);
    a = await createProduct(api, token, 5, 400_000);
    b = await createProduct(api, token, 5, 200_000);
    c = await createProduct(api, token, 5, 300_000);
  });
  test.afterAll(async ({ baseURL }) => {
    const api = await apiContext(baseURL!);
    for (const x of codes) await setOrderStatus(api, token, x, "CANCELLED");
    for (const f of [a, b, c]) await archiveProduct(api, token, f);
  });

  test("bỏ chọn một món: chỉ thanh toán món còn lại, món bỏ chọn vẫn trong giỏ", async ({ page }) => {
    for (const f of [a, c]) {
      await page.goto(`/nuoc-hoa/${f.brandSlug}/${f.slug}`);
      await page.getByRole("button", { name: /Thêm vào giỏ/ }).first().click();
      await expect(page.locator(".toast-line")).toBeVisible();
    }
    await page.goto("/gio-hang");
    await expect(page.locator(".checkout-bar")).toContainText("700.000");
    await page.getByRole("checkbox", { name: /Chọn tất cả/ }).uncheck();
    await expect(page.getByRole("button", { name: "Chọn sản phẩm để mua" })).toBeDisabled();
    await page.getByRole("checkbox", { name: new RegExp(a.name) }).check();
    await expect(page.locator(".checkout-bar")).toContainText("400.000");

    await page.getByRole("link", { name: "Mua hàng" }).click();
    await expect(page.locator(".co-row")).toHaveCount(1);
    await expect(page.locator(".co-row")).toContainText(a.name);
    await fillCheckoutAddress(page);
    await page.getByRole("button", { name: "Đặt hàng", exact: true }).click();
    await expect(page.getByRole("heading", { name: "Đặt hàng thành công" })).toBeVisible();
    codes.push((await page.locator(".done strong").first().textContent())!.trim());

    await page.goto("/gio-hang");
    await expect(page.locator(".cart-row")).toHaveCount(1);
    await expect(page.locator(".cart-row")).toContainText(c.name);
  });

  test("admin tạo deal mua kèm và combo, khách mua được đúng giá", async ({ page }) => {
    const { email, password } = adminCreds();
    await page.goto("/admin/dang-nhap");
    await page.getByRole("textbox", { name: "Email" }).fill(email);
    await page.getByLabel("Mật khẩu").fill(password);
    await page.getByRole("button", { name: /Đăng nhập/ }).click();
    await expect(page).toHaveURL(/\/admin\/?$/);
    await page.goto("/admin/khuyen-mai");
    await page.getByLabel("Tên deal").fill(`Deal ${a.sku}`);
    await page.getByLabel("SKU sản phẩm chính").fill(a.sku);
    await page.getByPlaceholder("SKU mua kèm").fill(b.sku);
    await page.getByLabel("Giá mua kèm").fill("99000");
    await page.getByRole("button", { name: "Tạo deal" }).click();
    await expect(page.getByText("Đã tạo deal")).toBeVisible();

    await page.getByLabel("Loại deal").selectOption("COMBO");
    await page.getByLabel("Tên deal").fill(`Combo ${c.sku}`);
    await page.getByLabel("SKU trong combo").fill(c.sku);
    await page.getByRole("button", { name: "Tạo deal" }).click();
    await expect(page.locator(".flash-admin", { hasText: `Combo ${c.sku}` })).toContainText("Mua 2 giảm 10%");

    await page.goto(`/nuoc-hoa/${a.brandSlug}/${a.slug}`);
    const box = page.locator(".deal-box");
    await box.getByRole("checkbox").check();
    await expect(box.locator(".deal-foot")).toContainText("499.000");
    if (process.env.E2E_SHOTS) await box.screenshot({ path: `${process.env.E2E_SHOTS}/deal.png` });
    await box.getByRole("button", { name: "Mua kèm deal sốc" }).click();
    await box.getByRole("link", { name: "Xem giỏ hàng" }).click();
    await expect(page.locator(".checkout-bar")).toContainText("499.000");
    await expect(page.locator(".cart-row", { hasText: b.name })).toContainText("99.000");

    // tăng món kèm lên 2: chỉ 1 suất giá sốc
    const rowB = page.locator(".cart-row", { hasText: b.name });
    await rowB.getByRole("button", { name: "Tăng" }).click();
    await expect(page.locator(".checkout-bar")).toContainText("699.000");
    if (process.env.E2E_SHOTS) {
      await page.screenshot({ path: `${process.env.E2E_SHOTS}/cart.png`, fullPage: true });
      await page.setViewportSize({ width: 390, height: 844 });
      await page.screenshot({ path: `${process.env.E2E_SHOTS}/cart-mobile.png`, fullPage: true });
      await page.setViewportSize({ width: 1280, height: 800 });
    }
    // bỏ chọn sản phẩm chính: món kèm về giá thường
    await page.getByRole("checkbox", { name: new RegExp(a.name) }).uncheck();
    await expect(page.locator(".checkout-bar")).toContainText("400.000");

    // combo: Mua ngay chỉ chọn đúng món vừa mua, thêm cái thứ 2 thì giảm 10%
    await page.goto(`/nuoc-hoa/${c.brandSlug}/${c.slug}`);
    await expect(page.getByText(/giảm 10%/)).toBeVisible();
    await page.getByRole("button", { name: /Mua ngay/ }).first().click();
    await expect(page.locator(".checkout-bar")).toContainText("300.000");
    await page.locator(".cart-row", { hasText: c.name }).getByRole("button", { name: "Tăng" }).click();
    await expect(page.locator(".checkout-bar")).toContainText("540.000");
    await page.getByRole("link", { name: "Mua hàng" }).click();
    await expect(page.locator(".summary")).toContainText("540.000");
  });
});
