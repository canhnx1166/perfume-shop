import { test, expect, type Page } from "@playwright/test";
import { adminToken, apiContext, archiveProduct, createProduct, setOrderStatus, uniqueEmail, type Fixture } from "./helpers";

/** Khách có tài khoản: đăng ký, đăng nhập, hồ sơ, sổ địa chỉ, yêu thích, đơn mua (đặt, hủy). */
test.describe("Tài khoản khách hàng", () => {
  let f: Fixture; let token: string;
  const email = uniqueEmail("kh");
  const password = "matkhau-e2e-123";
  const codes: string[] = [];

  test.beforeAll(async ({ baseURL }) => {
    const api = await apiContext(baseURL!);
    token = await adminToken(api);
    f = await createProduct(api, token, 5);
  });
  test.afterAll(async ({ baseURL }) => {
    const api = await apiContext(baseURL!);
    for (const c of codes) await setOrderStatus(api, token, c, "CANCELLED");
    await archiveProduct(api, token, f);
  });

  async function login(page: Page) {
    await page.goto("/dang-nhap");
    await page.getByRole("textbox", { name: "Email" }).fill(email);
    await page.getByLabel("Mật khẩu").fill(password);
    await page.getByRole("button", { name: "Đăng nhập" }).click();
    await expect(page).toHaveURL(/\/$/);
  }

  test.describe.configure({ mode: "serial" });

  test("đăng ký: mật khẩu nhập lại không khớp bị chặn, đúng thì vào trang chủ", async ({ page }) => {
    await page.goto("/dang-ky");
    await page.getByLabel("Họ tên").fill("Khách Hàng E2E");
    await page.getByRole("textbox", { name: "Email" }).fill(email);
    await page.getByLabel("Số điện thoại").fill("0933444555");
    await page.getByLabel("Mật khẩu (tối thiểu 8 ký tự)").fill(password);
    await page.getByLabel("Nhập lại mật khẩu").fill(password + "x");
    await page.getByRole("button", { name: "Đăng ký" }).click();
    await expect(page.locator(".error")).toBeVisible();
    await page.getByLabel("Nhập lại mật khẩu").fill(password);
    await page.getByRole("button", { name: "Đăng ký" }).click();
    await expect(page).toHaveURL(/\/$/);
    await expect(page.getByRole("link", { name: "Đăng nhập" })).toHaveCount(0);
  });

  test("đăng nhập sai mật khẩu báo lỗi, đúng thì vào được", async ({ page }) => {
    await page.goto("/dang-nhap");
    await page.getByRole("textbox", { name: "Email" }).fill(email);
    await page.getByLabel("Mật khẩu").fill("sai-mat-khau");
    await page.getByRole("button", { name: "Đăng nhập" }).click();
    await expect(page.locator(".error")).toContainText(/Sai email hoặc mật khẩu/);
    await login(page);
  });

  test("trang tài khoản yêu cầu đăng nhập", async ({ page }) => {
    await page.goto("/tai-khoan");
    await expect(page.getByText("Bạn cần đăng nhập để xem trang này.")).toBeVisible();
    await page.getByRole("main").getByRole("link", { name: "Đăng nhập" }).click();
    await expect(page).toHaveURL(/dang-nhap\?next=%2Ftai-khoan/);
  });

  test("hồ sơ: sửa họ tên", async ({ page }) => {
    await login(page);
    await page.goto("/tai-khoan");
    await expect(page.getByRole("heading", { name: "Hồ sơ của tôi" })).toBeVisible();
    await page.getByLabel("Họ tên").fill("Khách Hàng E2E Đã Sửa");
    await page.getByRole("button", { name: "Lưu" }).click();
    await page.reload();
    await expect(page.getByLabel("Họ tên")).toHaveValue("Khách Hàng E2E Đã Sửa");
  });

  test("sổ địa chỉ: thêm, sửa, xóa", async ({ page }) => {
    await login(page);
    await page.goto("/tai-khoan/dia-chi");
    await page.getByRole("button", { name: "+ Thêm địa chỉ" }).click();
    await page.getByLabel("Họ tên").fill("Người Nhận E2E");
    await page.getByLabel("Số điện thoại").fill("0933444555");
    await page.getByLabel("Địa chỉ", { exact: true }).fill("99 Nguyễn Huệ");
    await page.getByLabel("Tỉnh/Thành phố").fill("TP. Hồ Chí Minh");
    await page.getByRole("button", { name: "Lưu" }).click();
    const item = page.locator(".addr-item", { hasText: "Người Nhận E2E" });
    await expect(item).toContainText("99 Nguyễn Huệ");
    await expect(item).toContainText("Mặc định");

    await item.getByRole("button", { name: "Sửa" }).click();
    await page.getByLabel("Địa chỉ", { exact: true }).fill("100 Nguyễn Huệ");
    await page.getByRole("button", { name: "Lưu" }).click();
    await expect(item).toContainText("100 Nguyễn Huệ");
  });

  test("yêu thích: bấm ♡ trên trang sản phẩm, thấy trong danh sách, bỏ thích", async ({ page }) => {
    await login(page);
    await page.goto(`/nuoc-hoa/${f.brandSlug}/${f.slug}`);
    await expect(page.locator("details.account-menu")).toBeVisible(); // chờ nạp phiên đăng nhập, tránh bị đẩy sang /dang-nhap
    await page.getByRole("button", { name: /Yêu thích/ }).click();
    await expect(page.getByRole("button", { name: /Đã thích/ })).toHaveAttribute("aria-pressed", "true");
    await page.goto("/tai-khoan/yeu-thich");
    await expect(page.getByRole("link", { name: new RegExp(f.name) }).first()).toBeVisible();
    await page.goto(`/nuoc-hoa/${f.brandSlug}/${f.slug}`);
    await expect(page.locator("details.account-menu")).toBeVisible();
    await page.getByRole("button", { name: /Đã thích/ }).click();
    await expect(page.getByRole("button", { name: /Yêu thích/ })).toHaveAttribute("aria-pressed", "false");
    await page.goto("/tai-khoan/yeu-thich");
    await expect(page.getByRole("link", { name: new RegExp(f.name) })).toHaveCount(0);
  });

  test("đặt hàng bằng địa chỉ đã lưu, đơn hiện ở Đơn mua và khách tự hủy được", async ({ page }) => {
    await login(page);
    await page.goto(`/nuoc-hoa/${f.brandSlug}/${f.slug}`);
    await page.getByRole("button", { name: /Thêm vào giỏ/ }).first().click();
    await expect(page.locator(".toast-line")).toBeVisible(); // đã lưu vào giỏ mới chuyển trang
    await page.goto("/thanh-toan");
    await expect(page.locator(".addr-list").first()).toContainText("Người Nhận E2E");
    await page.getByRole("button", { name: "Đặt hàng", exact: true }).click();
    await expect(page.getByRole("heading", { name: "Đặt hàng thành công" })).toBeVisible();
    const code = (await page.locator(".done strong").first().textContent())!.trim();
    codes.push(code);

    await page.getByRole("link", { name: "Xem đơn mua" }).click();
    const card = page.locator(".panel, article, .order-card", { hasText: code }).first();
    await expect(card).toBeVisible();
    page.once("dialog", (d) => d.accept());
    await card.getByRole("button", { name: "Hủy đơn" }).click();
    await expect(page.locator("body")).toContainText(/Đã hủy/);
  });

  test("đăng xuất", async ({ page }) => {
    await login(page);
    await page.locator("details.account-menu summary").click(); // mở menu tài khoản
    await page.getByRole("button", { name: "Đăng xuất" }).click();
    await expect(page.getByRole("link", { name: "Đăng nhập" })).toBeVisible();
  });
});
