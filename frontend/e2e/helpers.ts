import { expect, request, type APIRequestContext, type Page } from "@playwright/test";

/** Gọi API backend qua cùng origin với web (Vite proxy / nginx chuyển /api/v1 sang Spring). */
export const API = "/api/v1";

export const PHONE = "0911222333";
export const CUSTOMER = { name: "Khách E2E", phone: PHONE, line1: "12 Lê Lợi", district: "Quận 1", province: "TP. Hồ Chí Minh" };

export function adminCreds() {
  const email = process.env.E2E_ADMIN_EMAIL, password = process.env.E2E_ADMIN_PASSWORD;
  if (!email || !password) throw new Error("Thiếu E2E_ADMIN_EMAIL / E2E_ADMIN_PASSWORD (chỉ cần khi đặt E2E_BASE_URL)");
  return { email, password };
}

export async function apiContext(baseURL: string): Promise<APIRequestContext> {
  return request.newContext({ baseURL });
}

export async function adminToken(api: APIRequestContext): Promise<string> {
  const r = await api.post(`${API}/auth/login`, { data: adminCreds() });
  expect(r.status(), "đăng nhập admin bằng API").toBe(200);
  return (await r.json()).accessToken;
}

export type Fixture = { id: number; sku: string; slug: string; brandSlug: string; name: string };

/** Tạo sản phẩm riêng cho test (Dior, SKU E2E-...), nhập kho và xuất bản để không đụng hàng thật. */
export async function createProduct(api: APIRequestContext, token: string, stock = 5, price = 450_000): Promise<Fixture> {
  const auth = { Authorization: `Bearer ${token}` };
  const brands = await (await api.get(`${API}/brands`)).json();
  const brand = brands.find((b: { slug: string }) => b.slug === "dior") ?? brands[0];
  const suffix = Date.now().toString(36).toUpperCase() + Math.floor(Math.random() * 1000);
  const name = `E2E Test ${suffix}`;
  const sku = `E2E-${suffix}`;
  const p = await api.post(`${API}/admin/products`, { headers: auth, data: {
    brandId: brand.id, name, concentration: "EDP", gender: "UNISEX", description: "Sản phẩm tạo tự động cho test E2E",
    variants: [{ sku, volumeMl: 50, type: "FULL", price, costPrice: 200_000 }],
  } });
  expect(p.status(), await p.text()).toBe(201);
  const prod = await p.json();
  expect((await api.post(`${API}/admin/inventory/imports`, { headers: auth,
    data: { items: [{ sku, qty: stock, unitCost: 200_000 }], note: "E2E" } })).status()).toBe(201);
  expect((await api.patch(`${API}/admin/products/${prod.id}/status`, { headers: auth, data: { status: "PUBLISHED" } })).status()).toBe(200);
  return { id: prod.id, sku, slug: prod.slug, brandSlug: brand.slug, name };
}

/** Ẩn sản phẩm test (sản phẩm đã có đơn/nhập kho thì không xóa được, chỉ lưu trữ). */
export async function archiveProduct(api: APIRequestContext, token: string, f: Fixture) {
  await api.patch(`${API}/admin/products/${f.id}/status`, { headers: { Authorization: `Bearer ${token}` }, data: { status: "ARCHIVED" } });
}

export async function setOrderStatus(api: APIRequestContext, token: string, code: string, status: string) {
  const r = await api.patch(`${API}/admin/orders/${code}/status`, { headers: { Authorization: `Bearer ${token}` }, data: { status } });
  return r.status();
}

/** Đơn COD qua API (để chuẩn bị dữ liệu cho test giao diện khác). */
export async function placeOrderApi(api: APIRequestContext, sku: string, qty = 1, phone = PHONE): Promise<string> {
  const r = await api.post(`${API}/orders`, {
    headers: { "Idempotency-Key": crypto.randomUUID() },
    data: { items: [{ sku, qty }], customerName: CUSTOMER.name, customerPhone: phone, paymentMethod: "COD",
      shippingAddress: { line1: CUSTOMER.line1, district: CUSTOMER.district, province: CUSTOMER.province } },
  });
  expect(r.status(), await r.text()).toBe(201);
  return (await r.json()).code;
}

/** Điền form địa chỉ ở trang thanh toán (khách vãng lai). */
export async function fillCheckoutAddress(page: Page, phone = PHONE) {
  await page.getByLabel("Họ tên *").fill(CUSTOMER.name);
  await page.getByLabel("Số điện thoại *").fill(phone);
  await page.getByLabel("Địa chỉ *").fill(CUSTOMER.line1);
  await page.getByLabel("Quận/Huyện").fill(CUSTOMER.district);
  await page.getByLabel("Tỉnh/Thành phố *").fill(CUSTOMER.province);
}

export function uniqueEmail(prefix = "e2e") {
  return `${prefix}.${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}@test.local`;
}
