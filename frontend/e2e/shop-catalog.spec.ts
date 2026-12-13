import { test, expect } from "@playwright/test";
import { adminToken, apiContext, archiveProduct, createProduct, type Fixture } from "./helpers";

/** Khách: trang chủ, tìm kiếm có gợi ý, bộ lọc, trang chi tiết, SEO. */
test.describe("Danh mục & tìm kiếm", () => {
  let f: Fixture; let token: string;

  test.beforeAll(async ({ baseURL }) => {
    const api = await apiContext(baseURL!);
    token = await adminToken(api);
    f = await createProduct(api, token);
  });
  test.afterAll(async ({ baseURL }) => { await archiveProduct(await apiContext(baseURL!), token, f); });

  test("trang chủ hiển thị banner, sản phẩm và giỏ trống", async ({ page }) => {
    await page.goto("/");
    await expect(page.getByRole("searchbox").or(page.getByRole("combobox", { name: "Tìm kiếm" }))).toBeVisible();
    await expect(page.locator("a[href^='/nuoc-hoa/']").first()).toBeVisible();
    await expect(page.getByRole("link", { name: /Giỏ hàng, 0 sản phẩm/ })).toBeVisible();
  });

  test("tìm kiếm không dấu từ ô tìm kiếm ra kết quả", async ({ page }) => {
    await page.goto("/");
    const box = page.getByRole("combobox", { name: "Tìm kiếm" });
    await box.fill(f.name.toLowerCase());
    await box.press("Enter");
    await expect(page).toHaveURL(/\/tim-kiem\?q=/);
    await expect(page.getByRole("link", { name: new RegExp(f.name) }).first()).toBeVisible();
  });

  test("gợi ý tìm kiếm khi gõ tên thương hiệu", async ({ page }) => {
    await page.goto("/");
    await page.getByRole("combobox", { name: "Tìm kiếm" }).fill("dio");
    await expect(page.locator("#search-suggest")).toBeVisible();
    await expect(page.locator("#search-suggest")).toContainText(/Dior/i);
  });

  test("bộ lọc theo giá loại bỏ sản phẩm ngoài khoảng", async ({ page }) => {
    await page.goto(`/tim-kiem?q=${encodeURIComponent(f.name)}&minPrice=400000&maxPrice=500000`);
    await expect(page.getByRole("link", { name: new RegExp(f.name) }).first()).toBeVisible();
    await page.goto(`/tim-kiem?q=${encodeURIComponent(f.name)}&maxPrice=100000`);
    await expect(page.getByRole("link", { name: new RegExp(f.name) })).toHaveCount(0);
  });

  test("trang chi tiết: tên, giá, dung tích, thông số và tab đánh giá", async ({ page }) => {
    await page.goto(`/nuoc-hoa/${f.brandSlug}/${f.slug}`);
    await expect(page.getByRole("heading", { level: 1 })).toContainText(f.name);
    await expect(page.getByRole("radiogroup", { name: "Chọn dung tích" })).toContainText("50ml");
    await expect(page.getByText("450.000").first()).toBeVisible();
    await expect(page.getByRole("heading", { name: "Chi tiết sản phẩm" })).toBeVisible();
    await expect(page.getByText("Chưa có đánh giá").first()).toBeVisible();
  });

  test("sản phẩm không tồn tại báo lỗi, URL lạ ra trang 404", async ({ page }) => {
    await page.goto("/nuoc-hoa/dior/khong-ton-tai-e2e");
    await expect(page.getByRole("heading", { level: 1 })).toContainText(/Không/);
    await page.goto("/duong-dan-khong-co-e2e");
    await expect(page.locator("body")).toContainText(/không tìm thấy|404/i);
  });

  test("robots.txt và sitemap.xml có sẵn", async ({ request }) => {
    const robots = await request.get("/robots.txt");
    expect(await robots.text()).toContain("Disallow: /admin");
    const sitemap = await request.get("/sitemap.xml");
    expect(await sitemap.text()).toContain(f.slug);
  });
});
