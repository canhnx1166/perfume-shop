# Tài liệu hệ thống Perfume Shop

Ngày 05/12/2026. Bản đầy đủ, có sơ đồ vẽ: Claude Doc "Tài liệu hệ thống Perfume Shop". File này là bản markdown đi kèm repo.

Quy ước: **[Sự thật]** đã thấy trong code/cấu hình/số liệu · **[Ý kiến]** đánh giá có thể tranh luận · **[Chưa kiểm chứng]** chưa xác minh được.

## 1. Tổng quan

Shop nước hoa một người bán: **modular monolith** Spring Boot 4.2 (Java 21) cung cấp REST API, web React 19 (Vite, SPA), PostgreSQL 17 là nguồn dữ liệu duy nhất. Redis, MinIO, Prometheus, Grafana chạy bằng Docker và đều **có đường lui**: tắt đi thì app vẫn chạy.

Đối chiếu với code trên nhánh `feature/chaos-demo` (repo có `main`, `feature/tech-stack`, `feature/chaos-demo`).

```mermaid
flowchart TD
  B[Trình duyệt: khách và admin] --> W[React SPA + nginx :3000<br/>chuyển tiếp /api, /media]
  W -->|REST /api/v1| A[Spring Boot API :8080<br/>13 module Modulith]
  P[Prometheus :9090 + Grafana :3002] -.scrape.-> A
  A --> PG[(PostgreSQL 17<br/>dữ liệu, function, outbox, shedlock)]
  A -.-> R[Redis 7: cache, rate limit]
  A -.-> M[MinIO: ảnh 160/600/1200]
  A -.-> G[VNPay, MoMo, PayOS<br/>circuit breaker]
  A -.-> N[n8n webhook]
```

Nét đứt: dịch vụ tùy chọn, tắt đi thì API vẫn chạy (cache đọc DB, ảnh lưu ổ đĩa, chỉ COD).

| Thành phần | Công nghệ | Cổng dev |
| --- | --- | --- |
| API | Spring Boot 4.2.0, Java 21, Maven | 8080 (bản 2: 8081) |
| Web | React 19 + Vite + React Router (SPA), nginx khi chạy Docker | 3000 (bản 2: 3001) |
| CSDL | PostgreSQL 17 + Flyway (V1–V5) | 5432 |
| Cache, rate limit | Redis 7 | 6379 |
| Lưu ảnh | MinIO (image Chainguard) | 9000 API, 9001 console |
| Giám sát | Prometheus, Grafana, Loki, Tempo, Alloy | 9090, 3002, 3100, 3200 |
| Cổng thanh toán giả | nginx `payment-stub` (profile chaos) | 9099 |

Mọi cổng trong `docker-compose.infra.yml` chỉ mở trên `127.0.0.1` [Sự thật].

## 2. Bộ công nghệ và lý do chọn

Công nghệ có trong `pom.xml` / `docker-compose.infra.yml` [Sự thật]; "Lý do" là [Ý kiến]; "Cái giá" là phản biện.

| Công nghệ | Làm gì | Lý do | Cái giá |
| --- | --- | --- | --- |
| Spring Boot 4.2.0, Java 21 | Nền API | Hệ sinh thái đầy đủ | Bản 4.x còn mới |
| Spring Modulith 2.2 | Chia module, chặn phụ thuộc vòng, outbox | Một app, ranh giới rõ | Chỉ kiểm khi chạy test |
| PostgreSQL 17 + Flyway | Dữ liệu, tìm không dấu (`unaccent`, `pg_trgm`), function | Khóa dòng, transaction mạnh | Logic SQL khó debug |
| JPA + JdbcClient | CRUD; gọi function `reserve_stock`… | SQL nguyên tử viết tay rõ | Hai cách truy cập dữ liệu |
| Spring Security + OAuth2 RS | JWT HS256 15 phút, refresh 30 ngày lưu hash, dùng 1 lần | Chuẩn, stateless | Token ở localStorage |
| Caffeine / Redis cache | Brand, danh mục 1h; chi tiết SP 30s; dashboard 2 phút | Bật bằng `CACHE_TYPE` | Có thể trả dữ liệu cũ |
| Bucket4j | Login 10/phút, đặt đơn 10/phút → 429 + `Retry-After` | Chống dò mật khẩu | Sau proxy phải cấu hình `trusted-proxies` |
| Modulith outbox | Sự kiện đơn lưu `event_publication` cùng transaction | Không mất webhook | Bảng sự kiện cần dọn |
| ShedLock 7.12 | Job chạy 1 instance | Chuẩn bị scale | Hiện 1 instance |
| MapStruct 1.6 | Entity → DTO | Lỗi build nếu quên field | Code sinh khó đọc |
| RestClient + Resilience4j 2.4 | VNPay/MoMo/PayOS sandbox, n8n; CB `payment`, `n8n` | Cổng chết thì ngắt nhanh | Mặc định `PAYMENT_PROVIDER=none` |
| MinIO + Thumbnailator | Resize 160/600/1200 JPEG 0.85 | API S3 | `minio/minio` ngừng phát hành; dùng `cgr.dev/chainguard/minio:latest` |
| Apache POI 5.5, OpenPDF 3.0 | Xuất báo cáo Excel/PDF | Không phụ thuộc ngoài | Tốn heap |
| Actuator, Micrometer, Prometheus, Grafana | `/actuator/prometheus`, dashboard "Perfume API" | Thấy độ trễ, lỗi, heap, pool | Thêm container |
| Loki, Tempo, Alloy, OpenTelemetry | Log JSON, trace (lấy mẫu 10%) | Đối chiếu log–trace | Chưa dùng nhiều |
| Testcontainers, RestAssured | Test với Postgres 17/Redis/MinIO thật | Gần môi trường thật | Cần Docker, chậm |
| React + Vite (SPA) | Đơn giản, build nhanh, nginx phục vụ file tĩnh | Không SSR: SEO dựa vào Googlebot chạy JS, xem trước link mạng xã hội chỉ có thẻ mặc định | Hai ngôn ngữ |

## 3. Các module backend

13 package dưới `vn.shop.perfume`; `ModularityTest` gọi `ApplicationModules.verify()` [Sự thật].

| Module | Trách nhiệm |
| --- | --- |
| `auth` | Đăng nhập (mật khẩu, [Passkey](DANG-NHAP-PASSKEY.md)), JWT, refresh token, `AdminBootstrap`, `MetricsAccess` |
| `catalog` | Brand, danh mục, sản phẩm, biến thể FULL/DECANT/TESTER, tìm kiếm, upload ảnh |
| `customer` | Hồ sơ, đổi mật khẩu, địa chỉ, yêu thích |
| `order` | Giỏ, báo giá, đặt đơn idempotent, trạng thái, `CartCleanupJob`, `PendingPaymentCanceller` |
| `inventory` | Giữ/trả/xuất kho, phiếu nhập giá vốn bình quân, sắp hết hàng |
| `promotion` | Flash sale, mã giảm giá |
| `payment` | VNPay, MoMo, PayOS, ký HMAC, circuit breaker |
| `review` | Đánh giá, chỉ khách có đơn DELIVERED |
| `content` | Banner |
| `reporting` | Dashboard, báo cáo, xuất Excel/PDF |
| `integration` | Webhook n8n `order.placed/paid/cancelled` |
| `chaos` | Giả lập sự cố, chỉ profile `chaos` |
| `shared` | ProblemDetail, cache, rate limit, ShedLock, `DbErrors` |

Giao tiếp: gọi service công khai (`order` → `inventory.reserve`) hoặc sự kiện `OrderPlaced`, `OrderPaid`, `OrderCancelled`, `OrderStatusChanged` nghe bằng `@ApplicationModuleListener` [Sự thật].

## 4. Cơ sở dữ liệu

| Migration | Nội dung |
| --- | --- |
| V1 init | brands, categories, products (tsvector + trigram), product_variants, notes, images, slug_redirects, inventory_movements, users, refresh_tokens, addresses, carts, orders, order_status_history, audit_log |
| V2 commerce | coupons, coupon_usages, flash_sales, flash_sale_items, reviews, wishlists, banners; view `active_flash_items`, `product_stats` |
| V3 db_functions | function/procedure plpgsql + trigger `set_updated_at` |
| V4 event_publication | outbox Modulith |
| V5 shedlock | bảng `shedlock` |
| R demo_data | 4 sản phẩm demo, chỉ profile `dev` |

| Function / procedure | Việc | Gọi từ |
| --- | --- | --- |
| `reserve_stock`, `release_stock`, `commit_sale` | `UPDATE ... WHERE stock_qty - reserved_qty >= qty` | `InventoryService` |
| `claim/release_flash_sale_quota` | Suất flash sale | `PromotionService` |
| `check_coupon` | Xem trước, không ném lỗi | báo giá |
| `claim_coupon`, `release_coupon` | `pg_advisory_xact_lock` theo mã + SĐT | đặt/hủy đơn |
| `fn_revenue_by_day`, `fn_top_products`, `fn_low_stock` | Báo cáo giờ VN, bỏ đơn hủy | `DashboardService` |
| PROCEDURE `sp_cleanup_expired_carts` | Xóa giỏ cũ, COMMIT mỗi lô | `CartCleanupJob` 3h sáng, ngoài transaction |

Mã lỗi: `PS001` hết hàng → 409, `PS002` coupon → 422, `PS003` sai lệch kho → 500 [Sự thật].

[Ý kiến] Nguyên tử ở gần dữ liệu là điểm mạnh; logic chia đôi Java/SQL là điểm yếu. V3 chỉ chuyển câu SQL đã nguyên tử sẵn vào function, không làm an toàn hơn trước.

## 5. Luồng nghiệp vụ

**Đặt đơn** (`POST /api/v1/orders`), tất cả trong một transaction [Sự thật]:

1. Bắt buộc `Idempotency-Key` (≤ 80 ký tự), hash SHA-256 nội dung.
2. Key đã có: cùng nội dung trả đơn cũ, khác nội dung 422.
3. Đọc lại giá từ catalog.
4. `reserve_stock` theo variant_id tăng dần (tránh deadlock); thiếu → 409.
5. `claim_flash_sale_quota`; hết suất bán giá thường.
6. `claim_coupon`; lỗi → 422.
7. Lưu đơn `NEW`, xóa giỏ, phát `OrderPlaced` vào outbox.
8. Hai request cùng key song song: bên thua rollback, trả đơn bên thắng.
9. Sau commit: webhook n8n, cập nhật báo cáo.

README nói có test 100 request mua SKU còn 5 → đúng 5 đơn [Chưa kiểm chứng lần này].

**Trạng thái**: NEW/PENDING_PAYMENT → CONFIRMED → SHIPPING → DELIVERED; hủy được từ NEW, PENDING_PAYMENT, CONFIRMED. Giữ chỗ ở 3 trạng thái đầu, xuất kho thật khi SHIPPING, trả chỗ khi hủy.

**Thanh toán online**: checkout → cổng → IPN/webhook, kiểm HMAC và số tiền, `markPaid` idempotent. Mặc định `PAYMENT_PROVIDER=none`.

**Lỗ hổng** [Sự thật, độ chắc chắn cao]: không code nào đặt đơn vào `PENDING_PAYMENT`; đơn online cũng tạo ở `NEW`, nên `PendingPaymentCanceller` không bao giờ hủy được gì và đơn online bỏ ngang giữ kho tới khi admin hủy tay.

## 6. Frontend

Bảng route ở `frontend/src/App.tsx`: nhánh cửa hàng và `/admin/*` (`pages/admin/AdminApp.tsx`, chunk riêng); đăng nhập quản trị riêng `/admin/dang-nhap` (chỉ ADMIN/STAFF). Admin: tổng quan, sản phẩm, thương hiệu, danh mục, đơn hàng, kho, khuyến mãi, banner, đánh giá, giả lập sự cố (chỉ khi profile chaos). Vite dev / nginx chuyển tiếp `/api/v1`, `/uploads`, `/media`, `/sitemap.xml`, `/robots.txt`. Token ở `localStorage` (`lib/auth.ts`). Ảnh sản phẩm là ảnh minh họa Wikimedia, phải thay trước khi bán.

## 7. Cách chạy và giám sát

1. `scripts\gen-env.ps1` tạo `.env` (trong `.gitignore`).
2. `docker compose -f docker-compose.infra.yml up -d` (`--profile chaos` để có payment-stub).
3. IntelliJ, JDK 21, chạy cấu hình trong `.run/`: PerfumeApi (dev) 8080, (dev, 8081), (dev, chaos), PerfumeWeb (3001), Backend tests.
4. `cd frontend; npm install; npm run dev`.
5. `mvn verify` (cần Docker).

`.run/` nằm trong `.gitignore` nên cấu hình chạy không theo git [Sự thật]. Prometheus đọc 8080 và 8081 mỗi 15 giây qua Basic auth; Grafana ở 3002. Docker Desktop lưu ổ ảo ở `D:\DockerDesktopWSL`. Mật khẩu demo không chép vào tài liệu này.

## 8. Giả lập sự cố (tối 05/12, ~21:58–22:12)

Profile `chaos` (từ chối chạy cùng `prod`), k6 ~20 req/s, `scripts\chaos-demo.ps1`. Số liệu từ `docs/diag/promql-so-lieu.txt` [Sự thật]:

| Sự cố | Bình thường | Khi sự cố |
| --- | --- | --- |
| Độ trễ p95 `/products/{slug}` | 0,014 s | 3,05 s |
| Tỉ lệ 5xx | 0% | 15% |
| GC/phút khi xuất báo cáo | 1,3 | 25,3 |
| Heap khi rò rỉ | 210 MB | 1.373 MB → 125 MB sau giải phóng |
| Luồng JVM | 48 | 346 |
| Hikari chờ / acquire p95 | 0 / 0,002 s | 281 / 30 s |
| Circuit breaker `payment` | CLOSED | OPEN (lỗi 50%) → HALF_OPEN |

**Heap khi rò rỉ**: `byte[]` 539 MB, `FillerElement[]` 504 MB; heap G1 1.758 MB, region 2 MB. Đường tới GC root: 480 mảng `byte[1048576]` (480 MB) trong `ChaosService.leak` [Sự thật].

[Suy luận] Mảng 1 MB ≥ nửa region 2 MB nên là humongous object, chiếm trọn region; phần dư ~1 MB thành filler. Kiểm lại bằng `-XX:G1HeapRegionSize=4m` hoặc mảng 512 KB.

`docs\BAO-CAO-SU-CO.md` không có trên ổ lúc viết. `docs/diag/leak.hprof` ~1,17 GB (đã gitignore).

## 9. Bài học hôm nay [Ý kiến]

1. Chống bán vượt nằm ở câu SQL có điều kiện, không ở `if` Java.
2. Khóa theo thứ tự cố định để tránh deadlock.
3. Idempotency-Key + hash + ràng buộc duy nhất.
4. Procedure COMMIT bên trong được, nên gọi ngoài transaction Spring.
5. Outbox: không mất sự kiện, nhưng có thể gửi trùng.
6. Dịch vụ phụ trợ cần đường lui.
7. Circuit breaker cần được nhìn thấy trên dashboard.
8. Pool DB cạn làm sập cả app.
9. Histogram: phân biệt object sống và khoảng trống; tìm nguyên nhân bằng đường tới GC root.
10. Image `latest` và image công khai có thể biến mất: ghim phiên bản.

## 10. Rủi ro và việc chưa làm

| Rủi ro | Mức | Hướng xử lý |
| --- | --- | --- |
| Không có sao lưu dữ liệu (không script backup) | Cao | `pg_dump` theo lịch ra ổ khác, thử khôi phục |
| Token ở localStorage | Cao khi lên mạng | Refresh token sang cookie HttpOnly |
| Không dùng `PENDING_PAYMENT` | Trung bình | Tạo đơn online ở PENDING_PAYMENT, bật canceller |
| Mật khẩu demo trong README | Thấp ở dev | Không dùng lại ngoài dev |
| Chưa có WebP | Thấp | Encoder WebP hoặc CDN |
| Image `latest` | Trung bình | Ghim phiên bản |
| `.run/` không theo git | Thấp | Bỏ khỏi `.gitignore` |
| Thiếu báo cáo sự cố | Thấp | Tìm nhánh khác hoặc viết lại từ `docs/diag` |
| Ảnh minh họa | Cao khi bán | Ảnh tự chụp |

Chưa làm theo README: workflow n8n mẫu, 2FA admin, materialized view, revalidate theo webhook.

**Quan điểm ngược lại mạnh nhất**: với < 100 đơn/ngày và 1 instance, ShedLock, outbox, Redis rate limit, circuit breaker, Loki, Tempo đang giải quyết vấn đề chưa tồn tại, trong khi rủi ro lớn nhất (không sao lưu) chưa xử lý. Phản biện: nếu mục tiêu là học thì đáng, và hầu hết tắt được bằng biến môi trường; nhưng cần nói rõ mục tiêu là học hay bán.

**Câu hỏi tự kiểm tra**

- Nếu ổ D hỏng tối nay, mất gì và mất bao lâu để chạy lại?
- Công nghệ nào bạn sẽ bỏ nếu phải tự bảo trì một mình?
