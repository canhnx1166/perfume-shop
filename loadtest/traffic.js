// Tải trên CHÍNH các luồng thật của shop (API backend + trang web Next.js), dùng cho giả lập sự cố / Grafana.
// Chạy bằng Docker (image chính thức grafana/k6), xem loadtest/README.md và scripts\chaos-demo.ps1.
//
// Biến môi trường:
//   API_URL   backend (mặc định http://host.docker.internal:8080)
//   WEB_URL   web Next.js (mặc định http://host.docker.internal:3000)
//   DURATION  thời gian (mặc định 10m)          RATE  lượt xem hàng/giây (mặc định 15)
//   SCENARIOS danh sách kịch bản, cách nhau dấu phẩy (mặc định: browse,web,bad,loginSpam,orders)
//             thêm "reports" để xuất báo cáo Excel/PDF liên tục (nặng DB + bộ nhớ/GC)
//   ADMIN_EMAIL / ADMIN_PASSWORD  cho kịch bản reports và để dọn đơn
//
// Dữ liệu tạo ra: đơn COD thật với tên khách "LOADTEST k6 …" và ghi chú "LOADTEST". Dọn bằng
// POST /api/v1/admin/chaos/cleanup-loadtest (scripts\chaos-demo.ps1 tự gọi ở cuối). Không đụng đơn thật.
import http from 'k6/http';
import { check } from 'k6';

const API = __ENV.API_URL || 'http://host.docker.internal:8080';
const WEB = __ENV.WEB_URL || 'http://host.docker.internal:3000';
const DURATION = __ENV.DURATION || '10m';
const RATE = parseInt(__ENV.RATE || '15', 10);
const ENABLED = (__ENV.SCENARIOS || 'browse,web,bad,loginSpam,orders').split(',').map((s) => s.trim());
const JSON_HEADERS = { 'Content-Type': 'application/json' };

const ALL = {
  // khách xem hàng: danh sách, tìm kiếm không dấu, chi tiết, thương hiệu/danh mục (API web gọi)
  browse: { executor: 'constant-arrival-rate', rate: RATE, timeUnit: '1s', preAllocatedVUs: 20, maxVUs: 300, exec: 'browse' },
  // mở trang web thật (SSR Next.js -> backend)
  web: { executor: 'constant-arrival-rate', rate: 1, timeUnit: '1s', preAllocatedVUs: 5, maxVUs: 60, exec: 'web' },
  // request sai: sản phẩm không tồn tại (404), dữ liệu sai (400), không token / token hết hạn (401)
  bad: { executor: 'constant-arrival-rate', rate: 2, timeUnit: '1s', preAllocatedVUs: 5, maxVUs: 60, exec: 'badRequests' },
  // dò mật khẩu từ 1 IP: rate limit Bucket4j (Redis) chặn sau 10 lần/phút -> 429
  loginSpam: { executor: 'constant-arrival-rate', rate: 1, timeUnit: '1s', preAllocatedVUs: 2, maxVUs: 30, exec: 'loginSpam' },
  // đặt đơn COD thật (LOADTEST) rồi bấm thanh toán online -> adapter PayOS thật qua circuit breaker "payment"
  orders: { executor: 'constant-arrival-rate', rate: 20, timeUnit: '1m', preAllocatedVUs: 3, maxVUs: 60, exec: 'orders' },
  // admin xuất báo cáo doanh thu Excel/PDF khoảng ~1 năm (fn_revenue_by_day, fn_top_products, POI, OpenPDF)
  reports: { executor: 'constant-arrival-rate', rate: 6, timeUnit: '1s', preAllocatedVUs: 10, maxVUs: 60, exec: 'reports' },
};

export const options = {
  scenarios: Object.fromEntries(ENABLED.filter((n) => ALL[n]).map((n) => [n, { ...ALL[n], duration: DURATION }])),
  thresholds: {}, // giả lập sự cố: không đánh trượt theo ngưỡng
};

export function setup() {
  const res = http.get(`${API}/api/v1/products?size=40`);
  const products = res.status === 200 ? res.json('content') : [];
  const slugs = products.map((p) => ({ slug: p.slug, brand: p.brandSlug }));
  const skus = [];
  for (const p of slugs.slice(0, 15)) {
    const d = http.get(`${API}/api/v1/products/${p.slug}`);
    if (d.status === 200) for (const v of d.json('variants') || []) if (v.available > 3) skus.push(v.sku);
  }
  let admin = null;
  if (__ENV.ADMIN_EMAIL && (ENABLED.includes('reports'))) {
    const r = http.post(`${API}/api/v1/auth/login`, JSON.stringify({ email: __ENV.ADMIN_EMAIL, password: __ENV.ADMIN_PASSWORD }),
      { headers: { ...JSON_HEADERS, 'X-Forwarded-For': '192.0.2.10' } });
    if (r.status === 200) admin = r.json('accessToken');
  }
  return { slugs, skus, admin };
}

const pick = (a) => a[Math.floor(Math.random() * a.length)];
const words = ['nuoc hoa nam', 'hoa hong', 'go dan huong', 'vanilla', 'chanel', 'dior', 'ho phach', 'tuoi mat', 'xa huong'];
// mỗi lượt giả một khách khác (backend chỉ tin X-Forwarded-For từ proxy tin cậy)
const clientIp = () => `10.${20 + (__VU % 200)}.${Math.floor(Math.random() * 250)}.${1 + Math.floor(Math.random() * 250)}`;

export function browse(data) {
  const r = Math.random();
  const headers = { 'X-Forwarded-For': clientIp() };
  let res;
  if (r < 0.3) res = http.get(`${API}/api/v1/products?size=12&page=${Math.floor(Math.random() * 3)}&sort=${pick(['newest', 'price_asc', 'best_selling'])}`, { headers });
  else if (r < 0.55) res = http.get(`${API}/api/v1/products?q=${encodeURIComponent(pick(words))}`, { headers });
  else if (r < 0.85 && data.slugs.length) res = http.get(`${API}/api/v1/products/${pick(data.slugs).slug}`, { headers });
  else if (r < 0.93) res = http.get(`${API}/api/v1/brands`, { headers });
  else res = http.get(`${API}/api/v1/categories`, { headers });
  check(res, { 'xem hàng không lỗi server': (x) => x.status < 500 });
}

export function web(data) {
  const r = Math.random();
  if (r < 0.4 || !data.slugs.length) http.get(`${WEB}/`);
  else if (r < 0.7) http.get(`${WEB}/tim-kiem?q=${encodeURIComponent(pick(words))}`);
  else { const p = pick(data.slugs); http.get(`${WEB}/nuoc-hoa/${p.brand}/${p.slug}`); }
}

export function badRequests() {
  const r = Math.random();
  const headers = { ...JSON_HEADERS, 'X-Forwarded-For': clientIp() };
  if (r < 0.4) http.get(`${API}/api/v1/products/khong-ton-tai-${Math.floor(Math.random() * 1e6)}`, { headers });
  else if (r < 0.6) http.post(`${API}/api/v1/auth/register`, JSON.stringify({ email: 'sai-dinh-dang', password: '1' }), { headers });
  else if (r < 0.75) http.get(`${API}/api/v1/orders/PM-KHONG-CO?phone=0900000000`, { headers });
  else if (r < 0.9) http.get(`${API}/api/v1/admin/products`, { headers });
  else {
    // token hết hạn/ký sai -> 401
    const expired = 'eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIiwiZXhwIjoxNjAwMDAwMDAwfQ.c2lnbmF0dXJlLWtob25nLWhvcC1sZQ';
    http.get(`${API}/api/v1/me`, { headers: { ...headers, Authorization: `Bearer ${expired}` } });
  }
}

export function loginSpam() {
  // cùng 1 IP (TEST-NET-2): sau 10 lần/phút bị chặn 429 (Redis nếu RATE_LIMIT_BACKEND=redis)
  const res = http.post(`${API}/api/v1/auth/login`, JSON.stringify({ email: 'attacker@example.com', password: 'doan-mat-khau' }),
    { headers: { ...JSON_HEADERS, 'X-Forwarded-For': '198.51.100.66' } });
  check(res, { 'đăng nhập sai: 401 hoặc 429': (x) => x.status === 401 || x.status === 429 });
}

export function orders(data) {
  if (!data.skus.length) return;
  const headers = { ...JSON_HEADERS, 'X-Forwarded-For': clientIp() };
  const items = [{ sku: pick(data.skus), qty: 1 }];
  http.post(`${API}/api/v1/orders/quote`, JSON.stringify({ items }), { headers });
  const phone = `09${String(Math.floor(Math.random() * 1e8)).padStart(8, '0')}`;
  const body = {
    items, customerName: `LOADTEST k6 ${__VU}-${__ITER}`, customerPhone: phone,
    shippingAddress: { line1: '1 Đường Thử Tải', ward: 'Phường Test', district: 'Quận Test', province: 'Hà Nội' },
    note: 'LOADTEST', paymentMethod: 'COD',
  };
  const o = http.post(`${API}/api/v1/orders`, JSON.stringify(body),
    { headers: { ...headers, 'Idempotency-Key': `loadtest-${__VU}-${__ITER}-${Date.now()}` } });
  check(o, { 'đặt đơn LOADTEST': (x) => x.status === 201 || x.status === 409 || x.status === 429 });
  if (o.status !== 201) return;
  // khách bấm "Thanh toán online" -> PayOS (stub) qua circuit breaker "payment"
  const pay = http.post(`${API}/api/v1/payments/${o.json('code')}/checkout`, JSON.stringify({ phone }), { headers });
  check(pay, { 'thanh toán: 200 hoặc 502/503 khi cổng lỗi': (x) => [200, 502, 503, 429].includes(x.status) });
}

export function reports(data) {
  if (!data.admin) return;
  // khoảng ngày khác nhau mỗi lần để không trúng cache REPORTS; backend cho tối đa 366 ngày mỗi báo cáo
  const end = new Date(Date.now() - Math.floor(Math.random() * 1000) * 86400000);
  const start = new Date(end.getTime() - (300 + Math.floor(Math.random() * 66)) * 86400000);
  const d = (x) => x.toISOString().slice(0, 10);
  const fmt = Math.random() < 0.5 ? 'xlsx' : 'pdf';
  http.get(`${API}/api/v1/admin/reports/revenue.${fmt}?from=${d(start)}&to=${d(end)}`,
    { headers: { Authorization: `Bearer ${data.admin}`, 'X-Forwarded-For': '192.0.2.10' }, responseType: 'none', timeout: '60s' });
}
