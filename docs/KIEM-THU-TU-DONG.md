# Kiểm thử tự động

Hai lớp test, chạy độc lập, **không đụng dữ liệu thật** (DB riêng trong Docker).

| Lớp | Công cụ | Vị trí | Số test | Lệnh |
|---|---|---|---|---|
| API / nghiệp vụ backend | JUnit 5 + Spring Boot Test + Testcontainers (PostgreSQL 17) | `backend/src/test` | 115 | `cd backend; mvn test` |
| Giao diện (E2E) | Playwright (Chromium) | `frontend/e2e` | 34 | `cd frontend; npm run e2e` |

Cần: Docker Desktop đang chạy, Java 21, Maven, Node 20.

## Chạy E2E

```powershell
cd frontend
npm install
npx playwright install chromium   # lần đầu
npm run e2e                        # tự build jar, dựng DB test + backend :8089 + Vite :5179
$env:E2E_SKIP_BUILD=1; npm run e2e # bỏ bước build jar khi backend không đổi
npm run e2e:ui                     # chế độ xem trực quan, chạy từng test
npm run e2e:report                 # mở báo cáo HTML (ảnh chụp + trace khi lỗi)
```

`e2e/stack.mjs` dựng container `perfume-e2e-db` (cổng 127.0.0.1:55432, có dữ liệu mẫu `db/seed`) và backend với
tài khoản admin test `admin@e2e.local`; kết thúc thì container tự bị xóa. Mỗi test tự tạo sản phẩm riêng (SKU `E2E-…`).

Chạy trên môi trường có sẵn (vd staging), không dựng gì:

```powershell
$env:E2E_BASE_URL="https://staging.example.com"; $env:E2E_ADMIN_EMAIL="..."; $env:E2E_ADMIN_PASSWORD="..."; npm run e2e
```

Lưu ý: chế độ này tạo sản phẩm/đơn test thật trên môi trường đó (cuối test sẽ ẩn sản phẩm và hủy đơn còn hủy được).

## Tính năng và test phủ

| Tính năng | Test API (backend) | Test giao diện (E2E) |
|---|---|---|
| Danh mục, tìm kiếm không dấu, lọc (giá, loại, nốt, thương hiệu, flash sale), gợi ý | ShopApiIntegrationTest, FeatureCoverage | shop-catalog: tìm kiếm, gợi ý, lọc giá |
| Chi tiết sản phẩm, đổi slug -> 301, sản phẩm nháp/lưu trữ bị ẩn | ShopApiIntegrationTest, FeatureCoverage | shop-catalog: trang chi tiết, 404 |
| Giỏ hàng (thêm, cộng dồn, sửa số lượng, xóa) | FeatureCoverage | shop-checkout: tăng/giảm/xóa |
| Chọn món trong giỏ để thanh toán, mua kèm deal sốc, combo | DealPricerTest, DealIntegrationTest | shop-deals |
| Đặt hàng COD, idempotency, chống bán vượt tồn (100 request đồng thời) | ShopApiIntegrationTest | shop-checkout: đặt hàng, validate form |
| Thanh toán online MoMo / ZaloPay / VNPay / PayOS / VietQR, IPN, chữ ký, ngắt mạch | OnlinePayments, VnPayFlow, GatewaySignature, PaymentCircuitOpen, PaymentDisabled | (chưa: cổng thật cần khóa sandbox) |
| Khuyến mãi: mã giảm giá, flash sale, giới hạn 1 lần/SĐT, bật/tắt | ShopApiIntegrationTest, FeatureCoverage | admin: tạo mã rồi khách áp dụng; shop-checkout: mã sai báo lỗi |
| Tra cứu đơn (mã + SĐT) | ShopApiIntegrationTest | shop-checkout: tra cứu đúng/sai SĐT |
| Đánh giá có ảnh, khách vãng lai đánh giá, bình luận, lượt thích, admin ẩn | GuestReview, ShopApiIntegrationTest, FeatureCoverage | shop-checkout: đánh giá từ trang tra cứu, sao hiện trên trang SP |
| Tài khoản: đăng ký, đăng nhập, refresh/đăng xuất, hồ sơ, đổi mật khẩu, địa chỉ, yêu thích, đơn của tôi, tự hủy đơn | ShopApiIntegrationTest, FeatureCoverage | shop-account (8 kịch bản) |
| Passkey: thêm, đăng nhập, challenge một lần, sai origin, thiếu vân tay, xóa | PasskeyIntegrationTest (thiết bị giả lập webauthn4j) | shop-passkey (thiết bị ảo của Chromium) |
| Phân quyền ADMIN / STAFF / khách | ApiContractRestAssured, FeatureCoverage | admin: chưa đăng nhập, tài khoản khách bị chặn |
| Admin sản phẩm, biến thể, thương hiệu, danh mục, nốt hương, upload ảnh | ShopApiIntegrationTest, FeatureCoverage, ImageResizer | admin: tạo SP bằng form, xuất bản, tìm theo SKU |
| Kho: nhập kho (giá vốn bình quân), điều chỉnh, sắp hết | ShopApiIntegrationTest, FeatureCoverage | admin: phiếu nhập làm tăng tồn |
| Đơn hàng admin: chuyển trạng thái, không nhảy cóc, hủy trả kho, đánh dấu đã nhận tiền | ShopApiIntegrationTest, OnlinePayments | admin: Xác nhận -> Giao -> Đã giao, hủy có lý do |
| Banner | FeatureCoverage | admin: thêm, ẩn, xóa |
| Dashboard, báo cáo, xuất Excel/PDF, mục tiêu tháng | ShopApiIntegrationTest, RevenueExport, FeatureCoverage | admin: dashboard hiện các khối |
| Tracking nguồn truy cập, phễu chuyển đổi | ShopApiIntegrationTest, TrafficSourceTest | (gián tiếp qua dashboard) |
| SEO: sitemap.xml, robots.txt | FeatureCoverage | shop-catalog |
| Hạ tầng: cache, rate limit, Redis/DB lỗi, n8n webhook, sự kiện, scheduler lock, chaos | Cache, RateLimit, RedisRateLimiterFallback, DbPoolExhausted, N8n*, EventPublication, SchedulerLock, Chaos* | — |
