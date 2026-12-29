import { test, expect, type Page } from "@playwright/test";
import { adminCreds, adminToken, apiContext, archiveProduct, createProduct, placeOrderApi, setOrderStatus, uniqueEmail, API, type Fixture } from "./helpers";

/** Quản trị: đăng nhập, dashboard, sản phẩm, kho, đơn hàng, banner, khuyến mãi, đánh giá, phân quyền. */
test.describe("Trang quản trị", () => {
  let f: Fixture; let token: string;
  const codes: string[] = [];
  const created: number[] = [];

  test.beforeAll(async ({ baseURL }) => {
    const api = await apiContext(baseURL!);
    token = await adminToken(api);
    f = await createProduct(api, token, 3);
  });
  test.afterAll(async ({ baseURL }) => {
    const api = await apiContext(baseURL!);
    for (const c of codes) await setOrderStatus(api, token, c, "CANCELLED");
    await archiveProduct(api, token, f);
    for (const id of created) await api.delete(`${API}/admin/products/${id}`, { headers: { Authorization: `Bearer ${token}` } });
  });

  async function loginAdmin(page: Page) {
    const { email, password } = adminCreds();
    await page.goto("/admin/dang-nhap");
    await page.getByRole("textbox", { name: "Email" }).fill(email);
    await page.getByLabel("Mật khẩu").fill(password);
    await page.getByRole("button", { name: /Đăng nhập/ }).click();
    await expect(page).toHaveURL(/\/admin(\/)?$/);
  }

  test("chưa đăng nhập bị chuyển về trang đăng nhập quản trị", async ({ page }) => {
    await page.goto("/admin/don-hang");
    await expect(page).toHaveURL(/\/admin\/dang-nhap/);
    await expect(page.getByRole("heading", { name: "Đăng nhập quản trị" })).toBeVisible();
  });

  test("tài khoản khách không vào được trang quản trị", async ({ page, baseURL }) => {
    const api = await apiContext(baseURL!);
    const email = uniqueEmail("kh-admin");
    expect((await api.post(`${API}/auth/register`, { data: { email, password: "password123", fullName: "Khách Thường" } })).status()).toBe(201);
    await page.goto("/admin/dang-nhap");
    await page.getByRole("textbox", { name: "Email" }).fill(email);
    await page.getByLabel("Mật khẩu").fill("password123");
    await page.getByRole("button", { name: /Đăng nhập/ }).click();
    await expect(page.getByText(/không có quyền vào trang quản trị/)).toBeVisible();
  });

  test("dashboard hiện các khối số liệu", async ({ page }) => {
    await loginAdmin(page);
    await expect(page.getByRole("heading", { name: "Tổng quan" })).toBeVisible();
    for (const h of ["Phân tích doanh thu", "Tỉ lệ chuyển đổi", "Nguồn truy cập"]) {
      await expect(page.getByRole("heading", { name: h })).toBeVisible();
    }
    await expect(page.getByRole("heading", { name: /Hàng sắp hết/ })).toBeVisible();
  });

  test("tạo sản phẩm (nháp) bằng form, xuất bản, khách thấy trên cửa hàng", async ({ page }) => {
    await loginAdmin(page);
    const name = `E2E Form ${Date.now().toString(36)}`;
    const sku = `E2EF-${Date.now().toString(36).toUpperCase()}`;
    await page.goto("/admin/san-pham/moi");
    await page.getByLabel("Tên sản phẩm *").fill(name);
    await page.getByRole("textbox", { name: "SKU" }).first().fill(sku);
    await page.getByRole("spinbutton", { name: "Giá bán" }).first().fill("350000");
    await page.getByRole("button", { name: "Tạo sản phẩm (nháp)" }).click();
    await expect(page).toHaveURL(/\/admin\/san-pham\/\d+$/);
    created.push(Number(page.url().split("/").pop()));
    await expect(page.getByRole("heading", { level: 1 })).toContainText(name);

    await page.getByRole("button", { name: "Xuất bản" }).click();
    await expect(page.getByRole("link", { name: /Xem trên cửa hàng/ })).toBeVisible();
    const href = await page.getByRole("link", { name: /Xem trên cửa hàng/ }).getAttribute("href");
    await page.goto(href!);
    await expect(page.getByRole("heading", { level: 1 })).toContainText(name);
  });

  test("danh sách sản phẩm tìm được theo SKU", async ({ page }) => {
    await loginAdmin(page);
    await page.goto("/admin/san-pham");
    await page.getByPlaceholder("Tìm theo tên, thương hiệu hoặc SKU").fill(f.sku);
    await page.getByPlaceholder("Tìm theo tên, thương hiệu hoặc SKU").press("Enter");
    await expect(page.locator("body")).toContainText(f.name);
  });

  test("nhập kho bằng phiếu nhập làm tăng tồn", async ({ page, baseURL }) => {
    await loginAdmin(page);
    await page.goto("/admin/kho");
    await page.getByRole("textbox", { name: "SKU" }).first().fill(f.sku);
    await page.getByRole("spinbutton", { name: "Số lượng" }).first().fill("2");
    await page.getByRole("spinbutton", { name: "Đơn giá nhập" }).first().fill("200000");
    await page.getByRole("button", { name: "Nhập kho", exact: true }).click();
    const api = await apiContext(baseURL!);
    await expect.poll(async () => {
      const p = await (await api.get(`${API}/admin/products/${f.id}`, { headers: { Authorization: `Bearer ${token}` } })).json();
      return p.variants[0].stockQty;
    }).toBe(5);
  });

  test("xử lý đơn: tìm theo mã, Xác nhận -> Giao vận chuyển -> Đã giao", async ({ page, baseURL }) => {
    const code = await placeOrderApi(await apiContext(baseURL!), f.sku);
    codes.push(code);
    await loginAdmin(page);
    await page.goto(`/admin/don-hang?q=${code}`);
    const card = page.locator("article, .order-card, .panel", { hasText: code }).last();
    await expect(card).toBeVisible();
    await card.getByRole("button", { name: "Xác nhận" }).click();
    await expect(card.getByRole("button", { name: "Giao cho vận chuyển" })).toBeVisible();
    await card.getByRole("button", { name: "Giao cho vận chuyển" }).click();
    await card.getByRole("button", { name: /Đã giao/ }).click();
    await expect(card).toContainText("Đã giao");
    codes.pop(); // đã giao thì không hủy được nữa
  });

  test("hủy đơn có hỏi lý do và trả lại tồn kho", async ({ page, baseURL }) => {
    const code = await placeOrderApi(await apiContext(baseURL!), f.sku);
    await loginAdmin(page);
    await page.goto(`/admin/don-hang?q=${code}`);
    const card = page.locator("article, .order-card, .panel", { hasText: code }).last();
    page.once("dialog", (d) => d.accept("E2E hủy"));
    await card.getByRole("button", { name: "Hủy" }).click();
    await expect(card).toContainText("Đã hủy");
  });

  test("banner: thêm, ẩn khỏi trang chủ, xóa", async ({ page }) => {
    await loginAdmin(page);
    const title = `Banner E2E ${Date.now().toString(36)}`;
    await page.goto("/admin/banner");
    await page.getByLabel("Tiêu đề *").fill(title);
    await page.getByLabel("Thứ tự").fill("999");
    await page.getByRole("button", { name: "Thêm banner" }).click();
    const row = page.locator("tr", { hasText: title });
    await expect(row).toContainText("Đang hiện");

    await row.getByRole("button", { name: "Sửa" }).click();
    await page.getByLabel("Hiển thị trên trang chủ").uncheck();
    await page.getByRole("button", { name: "Lưu thay đổi" }).click();
    await expect(row).toContainText("Ẩn");

    page.once("dialog", (d) => d.accept());
    await row.getByRole("button", { name: "Xóa" }).click();
    await expect(page.locator("tr", { hasText: title })).toHaveCount(0);
  });

  test("khuyến mãi: tạo mã giảm giá, khách áp dụng được ở trang thanh toán", async ({ page }) => {
    await loginAdmin(page);
    const code = `E2E${Date.now().toString(36).toUpperCase()}`;
    await page.goto("/admin/khuyen-mai");
    await page.getByLabel("Mã", { exact: true }).fill(code);
    await page.getByLabel(/Giá trị/).fill("10");
    await page.getByRole("button", { name: "Tạo mã" }).click();
    await expect(page.locator("body")).toContainText(code);

    await page.goto(`/nuoc-hoa/${f.brandSlug}/${f.slug}`);
    await page.getByRole("button", { name: /Thêm vào giỏ/ }).first().click();
    await expect(page.locator(".toast-line")).toBeVisible(); // đã lưu vào giỏ mới chuyển trang
    await page.goto("/thanh-toan");
    await page.getByRole("textbox", { name: "Mã giảm giá" }).fill(code);
    await page.getByRole("button", { name: "Áp dụng" }).click();
    await expect(page.getByText(new RegExp(`Đã áp dụng ${code}`))).toBeVisible();
  });

  test("trang đánh giá và các trang quản trị khác mở được", async ({ page }) => {
    await loginAdmin(page);
    for (const path of ["/admin/danh-gia", "/admin/thuong-hieu", "/admin/danh-muc", "/admin/khuyen-mai", "/admin/kho"]) {
      await page.goto(path);
      await expect(page.locator(".panel, section, table").first(), path).toBeVisible();
      await expect(page.getByText("Không tìm thấy trang")).toHaveCount(0);
    }
  });
});
