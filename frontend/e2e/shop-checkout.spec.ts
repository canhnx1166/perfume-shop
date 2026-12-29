import { test, expect } from "@playwright/test";
import { adminToken, apiContext, archiveProduct, createProduct, fillCheckoutAddress, setOrderStatus, PHONE, type Fixture } from "./helpers";

/** Khách vãng lai: giỏ hàng -> thanh toán COD -> tra cứu đơn -> nhận hàng -> đánh giá. */
test.describe("Giỏ hàng, đặt hàng và tra cứu đơn", () => {
  let f: Fixture; let token: string;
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

  test("thêm vào giỏ, tăng/giảm số lượng, xóa", async ({ page }) => {
    await page.goto(`/nuoc-hoa/${f.brandSlug}/${f.slug}`);
    await page.getByRole("button", { name: /Thêm vào giỏ/ }).first().click();
    await expect(page.getByRole("link", { name: /Giỏ hàng, 1 sản phẩm/ })).toBeVisible();

    await page.goto("/gio-hang");
    const row = page.locator(".cart-row", { hasText: f.name });
    await expect(row).toBeVisible();
    await row.getByRole("button", { name: "Tăng" }).click();
    await expect(row.getByRole("textbox", { name: /Số lượng/ })).toHaveValue("2");
    await expect(page.locator(".checkout-bar")).toContainText("900.000");
    await row.getByRole("button", { name: "Giảm" }).click();
    await expect(row.getByRole("textbox", { name: /Số lượng/ })).toHaveValue("1");
    await row.getByRole("button", { name: "Xóa" }).click();
    await expect(page.getByText("Giỏ hàng của bạn còn trống")).toBeVisible();
  });

  test("đặt hàng COD thành công rồi tra cứu bằng mã + SĐT", async ({ page }) => {
    await page.goto(`/nuoc-hoa/${f.brandSlug}/${f.slug}`);
    await page.getByRole("button", { name: /Mua ngay/ }).first().click();
    await expect(page).toHaveURL(/\/(gio-hang|thanh-toan)/);
    if (page.url().includes("/gio-hang")) await page.getByRole("link", { name: "Mua hàng" }).click();

    await expect(page.getByRole("heading", { name: /Địa chỉ nhận hàng/ })).toBeVisible();
    await fillCheckoutAddress(page);
    await expect(page.locator(".summary")).toContainText("30.000"); // dưới ngưỡng miễn phí ship
    await page.getByLabel("Lời nhắn cho shop").fill("E2E: không giao thật");
    await page.getByRole("button", { name: "Đặt hàng", exact: true }).click();

    await expect(page.getByRole("heading", { name: "Đặt hàng thành công" })).toBeVisible();
    const code = (await page.locator(".done strong").first().textContent())!.trim();
    expect(code).toMatch(/^PS/);
    codes.push(code);
    await expect(page.getByRole("link", { name: /Giỏ hàng, 0 sản phẩm/ })).toBeVisible();

    await page.getByRole("main").getByRole("link", { name: "Tra cứu đơn" }).click();
    await expect(page.getByPlaceholder("Mã đơn (PS…)")).toHaveValue(code);
    await page.getByPlaceholder("Số điện thoại đặt hàng").fill("0900000000");
    await page.getByRole("button", { name: "Tra cứu" }).click();
    await expect(page.getByText("Không tìm thấy đơn với mã và số điện thoại này.")).toBeVisible();
    await page.getByPlaceholder("Số điện thoại đặt hàng").fill(PHONE);
    await page.getByRole("button", { name: "Tra cứu" }).click();
    await expect(page.locator("body")).toContainText(code);
    await expect(page.locator("body")).toContainText(f.name);
  });

  test("form thanh toán bắt buộc điền thông tin", async ({ page }) => {
    await page.goto(`/nuoc-hoa/${f.brandSlug}/${f.slug}`);
    await page.getByRole("button", { name: /Thêm vào giỏ/ }).first().click();
    await expect(page.locator(".toast-line")).toBeVisible(); // đã lưu vào giỏ mới chuyển trang
    await page.goto("/thanh-toan");
    await page.getByRole("button", { name: "Đặt hàng", exact: true }).click();
    // trình duyệt chặn submit vì trường required còn trống -> vẫn ở trang thanh toán
    await expect(page.getByRole("heading", { name: "Đặt hàng thành công" })).toHaveCount(0);
    expect(await page.getByLabel("Họ tên *").evaluate((el: HTMLInputElement) => el.validity.valueMissing)).toBe(true);
    await page.getByLabel("Số điện thoại *").fill("123");
    expect(await page.getByLabel("Số điện thoại *").evaluate((el: HTMLInputElement) => el.validity.patternMismatch)).toBe(true);
  });

  test("mã giảm giá sai báo lỗi", async ({ page }) => {
    await page.goto(`/nuoc-hoa/${f.brandSlug}/${f.slug}`);
    await page.getByRole("button", { name: /Thêm vào giỏ/ }).first().click();
    await expect(page.locator(".toast-line")).toBeVisible(); // đã lưu vào giỏ mới chuyển trang
    await page.goto("/thanh-toan");
    await page.getByRole("textbox", { name: "Mã giảm giá" }).fill("KHONGCOMANAY");
    await page.getByRole("button", { name: "Áp dụng" }).click();
    await expect(page.locator(".panel p.error")).toBeVisible();
  });

  test("đơn đã giao: khách vãng lai đánh giá từ trang tra cứu, sao hiện trên trang sản phẩm", async ({ page, baseURL }) => {
    await page.goto(`/nuoc-hoa/${f.brandSlug}/${f.slug}`);
    await page.getByRole("button", { name: /Thêm vào giỏ/ }).first().click();
    await expect(page.locator(".toast-line")).toBeVisible(); // đã lưu vào giỏ mới chuyển trang
    await page.goto("/thanh-toan");
    await fillCheckoutAddress(page);
    await page.getByRole("button", { name: "Đặt hàng", exact: true }).click();
    const code = (await page.locator(".done strong").first().textContent())!.trim();

    const api = await apiContext(baseURL!);
    for (const s of ["CONFIRMED", "SHIPPING", "DELIVERED"]) expect(await setOrderStatus(api, token, code, s)).toBe(200);

    await page.goto(`/don-hang?code=${code}`);
    await page.getByPlaceholder("Số điện thoại đặt hàng").fill(PHONE);
    await page.getByRole("button", { name: "Tra cứu" }).click();
    await expect(page.getByRole("heading", { name: "Đánh giá sản phẩm đã mua" })).toBeVisible();
    await page.getByRole("radio", { name: "4 sao" }).click();
    await page.getByPlaceholder(/Mùi hương/).fill("E2E: thơm, lưu hương tốt");
    await page.getByRole("button", { name: "Gửi đánh giá" }).click();
    await expect(page.getByText(/Đã đánh giá/)).toBeVisible();

    await page.goto(`/nuoc-hoa/${f.brandSlug}/${f.slug}`);
    await expect(page.locator(".stat-row")).toContainText("1 Đánh giá");
    await expect(page.locator("#danh-gia")).toContainText("E2E: thơm, lưu hương tốt");
  });
});
