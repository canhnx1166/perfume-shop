# Luồng xử lý và liên kết file trong backend Perfume Shop

Ngày 06/12/2026. Đối chiếu với code trong `backend/src/main` trên ổ D.

> **Cập nhật 08/12/2026:** frontend đã chuyển từ Next.js sang React + Vite. Các dòng nhắc `next.config.ts`, `src/app/...` và SSR bên dưới là của bản cũ: chuyển tiếp `/api/v1` nay nằm ở `frontend/vite.config.ts` (dev) và `frontend/nginx.conf.template` (Docker); trang nằm ở `frontend/src/pages/...` và gọi API từ trình duyệt (`src/lib/useApi.ts`).

Tài liệu này là **bản đồ file**: file nào làm gì, ai gọi ai, và một request đi qua những dòng code nào. Tổng quan hệ thống, công nghệ, lý do chọn, bảng function SQL và sự cố đã có ở `docs/TAI-LIEU-HE-THONG.md`, nên ở đây không nhắc lại.

Quy ước:

- `File.java:12` là file và số dòng; `:12-20` là một khoảng dòng. Đường dẫn Java tính từ `backend/src/main/java/vn/shop/perfume/`.
- **[Sự thật]** đã thấy trong code · **[Ý kiến]** nhận xét · **[Chưa kiểm chứng]** chưa xác minh được.
- Số dòng có thể lệch vài dòng khi code đổi; tìm theo tên hàm nếu không khớp.

---

## 1. Đọc code theo thứ tự nào

Với người mới học Spring Boot, đi theo thứ tự này sẽ đỡ lạc:

1. `PerfumeApplication.java` → biết app khởi động thế nào.
2. `resources/application.yml` → biết có những cấu hình gì.
3. `auth/SecurityConfig.java` → biết URL nào mở, URL nào cần đăng nhập.
4. Một module đơn giản: `content/` (2 file: Controller → Service → bảng `banners`).
5. Module `catalog/` (đọc) rồi `order/` (ghi, transaction, sự kiện).
6. `shared/` khi gặp lớp lạ (`ApiException`, `CurrentUser`, `CacheNames`…).

Mẫu chung của mọi module:

```mermaid
flowchart LR
  C["*Controller<br/>(@RestController)<br/>nhận HTTP, kiểm @Valid"] --> S["*Service<br/>(@Service)<br/>nghiệp vụ, @Transactional"]
  S --> R["*Repository<br/>(JpaRepository)"]
  S --> J["JdbcClient<br/>(SQL viết tay)"]
  R --> E["Entity<br/>(@Entity, @Table)"]
  E --> T[("Bảng PostgreSQL<br/>tạo bởi Flyway V1..V5")]
  J --> T
  S -. "publishEvent" .-> L["Listener ở module khác<br/>(@ApplicationModuleListener)"]
```

**[Sự thật]** Dự án dùng **hai cách truy cập dữ liệu**: JPA (Entity + Repository) cho CRUD đơn giản như `User`, `Order`, `Product`; và `JdbcClient` với SQL viết tay cho truy vấn đọc phức tạp (tìm kiếm, chi tiết sản phẩm) và cho gọi stored function (`reserve_stock`, `claim_coupon`…). Vì vậy nhiều Service **không có Repository** nào, chỉ có `JdbcClient`.

**[Sự thật]** Hibernate để `ddl-auto: validate` (`application.yml:18`): Hibernate không tạo bảng, chỉ kiểm Entity có khớp bảng do Flyway tạo không. Muốn thêm cột thì viết migration mới `V6__...sql`, rồi mới sửa Entity.

---

## 2. Khởi động: từ `main()` tới khi app nhận request

```mermaid
flowchart TD
  M["PerfumeApplication.main()"] --> SB["@SpringBootApplication<br/>quét mọi package dưới vn.shop.perfume"]
  SB --> CFG["Đọc application.yml<br/>(+ profile dev: đọc .env, seed R__demo_data)"]
  CFG --> FW["Flyway chạy V1..V5<br/>(+ db/seed nếu profile dev)"]
  FW --> HB["Hibernate validate Entity ↔ bảng"]
  HB --> BEANS["Tạo bean: @Configuration, @Service,<br/>@RestController, @Component"]
  BEANS --> RUN["ApplicationRunner: AdminBootstrap<br/>tạo tài khoản ADMIN nếu có ADMIN_EMAIL"]
  BEANS --> SCH["@EnableScheduling: bật các job @Scheduled"]
  BEANS --> MOD["Modulith: gửi lại sự kiện chưa xong<br/>(republish-outstanding-events-on-restart)"]
  RUN --> READY["Tomcat nghe cổng 8080"]
```

| Nơi | Dòng | Ý nghĩa |
| --- | --- | --- |
| `PerfumeApplication.java` | 8-11 | `@SpringBootApplication`, `@EnableScheduling`, `@Modulithic(sharedModules = "shared")`: package `shared` được mọi module dùng mà không bị coi là phụ thuộc. |
| `application.yml` | 21-22 | Flyway đọc `classpath:db/migration`. |
| `application.yml` | 182-191 | Profile `dev`: đọc `../.env`, thêm `db/seed` (dữ liệu demo). |
| `application.yml` | 204-206 | Profile `dev` có JWT secret mặc định (chỉ dùng ở máy dev). |
| `application.yml` | 42-49 | Modulith không tự tạo bảng sự kiện (đã có V4), gửi lại sự kiện dang dở khi khởi động. |
| `auth/AdminBootstrap.java` | 14-33 | Chạy sau khi context sẵn sàng; gọi `CustomerService.ensureUser(...)`. |
| `auth/JwtProperties.java` | 6-15 | Gắn `app.jwt.*`; **app từ chối khởi động** nếu secret < 32 ký tự. |

### Cấu hình nào được đọc ở file nào

Spring gắn cấu hình vào code theo hai cách: `@ConfigurationProperties(prefix=...)` (gắn cả nhóm vào một record) và `@Value("${...}")` (lấy một giá trị lẻ).

| Khóa trong `application.yml` | Dòng | Được đọc ở |
| --- | --- | --- |
| `spring.datasource.*`, `hikari.*` | 7-14 | Spring Boot tự tạo `DataSource` (dùng chung cho JPA, JdbcClient, ShedLock) |
| `spring.cache.type` | 40-41 | Spring Boot chọn Caffeine/Redis; TTL ở `shared/CacheConfig.java:28-34` |
| `app.jwt.*` | 52-56 | `auth/JwtProperties.java` → `SecurityConfig.jwtEncoder/jwtDecoder` |
| `app.admin.*` | 57-59 | `auth/AdminBootstrap.java:20-21` (`@Value`) |
| `app.cors.allowed-origins` | 60-61 | `auth/SecurityConfig.java` bean `corsConfigurationSource` |
| `app.upload-dir`, `app.storage.*` | 63-72 | `catalog/StorageConfig.java`, `LocalStorageService`, `S3StorageService`, `UploadResourceConfig` |
| `app.shipping.*` | 73-75 | `order/ShippingProperties.java` (bật ở `order/OrderConfig.java:7`) |
| `app.orders.*` | 76-81 | `order/PendingPaymentCanceller.java:19,25,29` |
| `app.payment.*` | 83-102 | `payment/PaymentProperties.java`, chọn cổng ở `payment/PaymentConfig.java:51,59,69` |
| `app.rate-limit.*` | 104-112 | `shared/RateLimitProperties.java` → `RateLimitConfig` → `RateLimitFilter` |
| `app.reports.*` | 114-116 | `reporting/ReportExportLimiter`, `reporting/DashboardService` |
| `app.n8n.*` | 118-120 | `integration/N8nOrderWebhook.java:30,40`, `reporting/N8nDailyReportController.java:23,30` |
| `app.metrics.*` | 122-124 | `auth/MetricsAccess.java:27-28` |
| `resilience4j.*` | 126-143 | Mạch `payment` (`PaymentConfig.java:28`), mạch + retry `n8n` (`N8nOrderWebhook.java:47-48`) |

Mẹo: nhiều bean có `@ConditionalOnProperty` / `@ConditionalOnExpression`, tức là **chỉ tồn tại khi cấu hình bật**. Nếu đặt breakpoint mà không dừng, kiểm điều kiện này trước (bảng ở mục 9).

---

## 3. Một request HTTP đi qua những lớp nào

Mọi request vào `/api/...` đều đi qua cùng một "đường ống". Đây là khung cho cả ba ví dụ ở mục 5–7.

```mermaid
sequenceDiagram
  autonumber
  participant B as Trình duyệt / Next.js
  participant RL as RateLimitFilter<br/>(order -200)
  participant SEC as Spring Security<br/>(order -100)
  participant DS as DispatcherServlet
  participant C as Controller
  participant S as Service (@Transactional)
  participant DB as PostgreSQL
  participant EH as GlobalExceptionHandler

  B->>RL: HTTP request
  RL->>RL: khớp luật trong app.rate-limit.rules?
  alt vượt giới hạn
    RL-->>B: 429 + Retry-After (ProblemDetail)
  end
  RL->>SEC: chain.doFilter
  SEC->>SEC: đọc Bearer token, kiểm quyền URL
  alt thiếu/sai token ở URL cần đăng nhập
    SEC-->>B: 401/403 (ProblemDetail)
  end
  SEC->>DS: đi tiếp
  DS->>C: chọn hàm theo @GetMapping/@PostMapping, @Valid body
  C->>S: gọi service
  S->>DB: JPA / JdbcClient / stored function
  DB-->>S: dữ liệu hoặc lỗi
  S-->>C: DTO (record)
  C-->>B: JSON
  Note over S,EH: Nếu có exception ở Controller/Service
  S--)EH: ApiException / DataAccessException / ...
  EH-->>B: ProblemDetail (RFC 9457) với status tương ứng
```

| Bước | File:dòng | Ghi chú |
| --- | --- | --- |
| Đăng ký filter rate limit | `shared/RateLimitConfig.java:32-38` | `addUrlPatterns("/api/*")`, `setOrder(-200)` để chạy **trước** Security. |
| Xử lý rate limit | `shared/RateLimitFilter.java:43-67` | Khóa bucket = `rl:<tên luật>:<IP>`; chọn `InMemoryRateLimiter` hoặc `RedisRateLimiter` ở `RateLimitConfig.java:18-30`. |
| Quy tắc URL | `auth/SecurityConfig.java:40-70` | Thứ tự `requestMatchers` quan trọng: luật đầu tiên khớp thắng. |
| Giải mã JWT | `auth/SecurityConfig.java:63` → `jwtDecoder` `:107-111` | HS256, kiểm hạn và `issuer`. |
| Claim `roles` → quyền | `auth/SecurityConfig.java:84-90` | `["ADMIN"]` thành `ROLE_ADMIN`, dùng cho `hasRole('ADMIN')`. |
| Kiểm quyền ở hàm | `@PreAuthorize` trên controller admin | Bật bởi `@EnableMethodSecurity` (`SecurityConfig`). |
| Đổi lỗi thành JSON | `shared/GlobalExceptionHandler.java:48-128` | `ApiException` → status riêng; hết pool DB → 503; lỗi PS* từ SQL → `DbErrors.translate`. |
| Lỗi 401/403 của Security | `auth/SecurityConfig.java:64-68, 74-82` | Không đi qua `GlobalExceptionHandler` (xảy ra trước Controller) nên tự viết ProblemDetail. |

---

## 4. Bản đồ module và file

### 4.1. Module nào phụ thuộc module nào

Rút từ các dòng `import vn.shop.perfume.<module>...` [Sự thật]. Mũi tên liền là **gọi trực tiếp** service công khai; mũi tên đứt là **nghe sự kiện**. `shared` được tất cả dùng nên không vẽ.

```mermaid
flowchart LR
  auth --> customer
  customer --> catalog
  order --> catalog
  order --> inventory
  order --> promotion
  payment --> order
  chaos --> order
  order -. "OrderPlaced / Paid / Cancelled" .-> integration
  inventory -. "LowStockDetected" .-> integration
  order -. "OrderPlaced / Cancelled" .-> reporting
  inventory -. "LowStockDetected" .-> inventory
```

Những module không có mũi tên ra (`catalog`, `inventory`, `promotion`, `review`, `content`) không import module nào khác. `ModularityTest` (`src/test/.../ModularityTest.java`) gọi `ApplicationModules.verify()` để chặn phụ thuộc vòng và chặn dùng lớp không công khai của module khác.

**[Ý kiến]** Ranh giới module chỉ được kiểm ở mức Java. Ở mức SQL thì vẫn có module đọc thẳng bảng của module khác: `review/ReviewService` đọc `orders`, `order_items`; `reporting/DashboardService` đọc `orders`, `users`; `catalog/CatalogAdminService` đọc `order_items`, `cart_items`, `flash_sale_items` (để kiểm trước khi xóa). Đây là lựa chọn thực dụng cho monolith, nhưng nếu tách service sau này thì đó là chỗ phải sửa.

### 4.2. Từng module gồm file nào

Cột "Gọi tới" chỉ liệt kê phụ thuộc chính. "Bảng" là bảng/view/function PostgreSQL mà file đó chạm tới; số dòng là nơi `CREATE` trong migration.

#### `auth` — đăng nhập, JWT, bảo mật

| File | Vai trò | Gọi tới | Bảng |
| --- | --- | --- | --- |
| `AuthController.java` | `/api/v1/auth/register, login, refresh, logout` | `CustomerService`, `TokenService` | — |
| `TokenService.java` | Tạo access JWT, refresh token (lưu hash), xoay vòng, thu hồi | `JwtEncoder`, `JdbcClient`, `CustomerService` | `refresh_tokens` (V1:132) |
| `SecurityConfig.java` | Filter chain, CORS, `PasswordEncoder`, `JwtEncoder/Decoder` | `JwtProperties`, `MetricsAccess` | — |
| `JwtProperties.java` | Record gắn `app.jwt.*` | — | — |
| `MetricsAccess.java` | Ai được đọc `/actuator/**` (localhost, ADMIN, Basic) | — | — |
| `AdminBootstrap.java` | Tạo admin đầu tiên khi khởi động | `CustomerService.ensureUser` | `users` |

Điểm hay gây nhầm: `auth` **không có** Entity `User`. Người dùng thuộc module `customer`; `auth` chỉ gọi `CustomerService` (public) và nhận về `UserView` (record), không đụng Entity.

#### `customer` — tài khoản khách

| File | Vai trò | Gọi tới | Bảng |
| --- | --- | --- | --- |
| `CustomerService.java` | API công khai: `register`, `authenticate`, `findActiveById`, `ensureUser`; record `UserView` | `UserRepository`, `PasswordEncoder` | `users` (V1:120) |
| `AccountService.java` | Hồ sơ, đổi mật khẩu, địa chỉ, yêu thích | `JdbcClient`, `CatalogQueryService.summariesByIds` | `users`, `addresses` (V1:141), `wishlists` (V2:74), `refresh_tokens` |
| `MeController.java` | `/api/v1/me/**` (cần đăng nhập) | `CustomerService`, `AccountService`, `CurrentUser` | — |
| `User.java` | Entity `@Table("users")` | — | `users` |
| `UserRepository.java` | `findByEmailIgnoreCase`, `existsByEmailIgnoreCase` | — | `users` |
| `Role.java` | enum `CUSTOMER`, `STAFF`, `ADMIN` | — | — |

#### `catalog` — sản phẩm, thương hiệu, ảnh

| File | Vai trò | Gọi tới | Bảng |
| --- | --- | --- | --- |
| `CatalogController.java` | API công khai: `/products`, `/products/{slug}`, `/products/suggest`, `/related`, `/brands`, `/categories`, `/notes`, `/seo/sitemap-data` | `CatalogQueryService`, `CatalogAdminService` (chỉ các hàm list có cache) | — |
| `CatalogQueryService.java` | Đọc cho khách bằng SQL thuần: tìm kiếm, chi tiết (có cache 30 s), liên quan, gợi ý | `JdbcClient` | `products` (V1:28), `brands` (V1:11), `categories` (V1:21), `product_variants` (V1:55), `product_notes`, `fragrance_notes`, `product_images`, `slug_redirects` (V1:99), view `active_flash_items` (V2:96), `product_stats` (V2:105), function `f_unaccent` (V1:6) |
| `CatalogAdminController.java` | `/api/v1/admin/brands, categories, notes, products, variants` | `CatalogAdminService` | — |
| `CatalogAdminService.java` | CRUD admin, đổi slug (ghi redirect), xóa cache khi sửa | Repository của catalog, `JdbcClient`, `AuditLogger`, `CatalogMapper` | bảng catalog + `audit_log` |
| `VariantLookup.java` | **API công khai** cho `order`: tra biến thể theo SKU/id, kèm giá flash sale, tồn khả dụng | `JdbcClient` | `product_variants`, `products`, `brands`, `active_flash_items` |
| `CatalogDtos.java` | Các record trả ra API (`ProductSummary`, `ProductDetail`, `VariantView`…) | — | — |
| `CatalogMapper.java` | MapStruct: Entity → DTO admin | — | — |
| `Product`, `ProductVariant`, `Brand`, `Category`, `ProductImage`, `ProductNote`, `FragranceNote` | Entity JPA | — | bảng tương ứng |
| `*Repository.java` (5 file) | Spring Data JPA | — | — |
| `Concentration`, `Gender`, `NoteLayer`, `ProductStatus`, `VariantType` | enum | — | — |
| `ProductSearchCriteria.java` | Record gom tham số lọc | — | — |
| `ImageUploadController.java` | `POST /api/v1/admin/uploads/images` | `StorageService`, `ImageResizer` | — |
| `StorageService.java` + `LocalStorageService` / `S3StorageService` | Lưu ảnh ra ổ đĩa hoặc MinIO | — | — |
| `StorageConfig.java` | Chọn S3 khi `app.storage.type=s3` (dòng 14) | — | — |
| `ImageResizer.java` | Thumbnailator: tạo bản 160/600/1200 | — | — |
| `UploadResourceConfig.java` | Phục vụ file tĩnh `/uploads/**` | — | — |

#### `order` — giỏ hàng, đặt đơn, trạng thái

| File | Vai trò | Gọi tới | Bảng |
| --- | --- | --- | --- |
| `OrderController.java` | `/api/v1/cart/**`, `/orders`, `/orders/quote`, `/orders/{code}`, `/me/orders/**` | `OrderService`, `CartService` | — |
| `OrderAdminController.java` | `/api/v1/admin/orders/**`, đổi trạng thái (`:35-37`) | `OrderService.changeStatus` | — |
| `OrderService.java` | Báo giá, đặt đơn idempotent, tra cứu, đổi trạng thái, `markPaid`; **phát sự kiện** | `OrderRepository`, `VariantLookup`, `InventoryService`, `PromotionService`, `CartService`, `ShippingProperties`, `OrderMapper`, `JdbcClient`, `ApplicationEventPublisher` | `orders` (V1:170), `order_items` (V1:196), `order_status_history` (V1:209) |
| `CartService.java` | Giỏ lưu DB theo UUID, giá luôn đọc lại từ catalog | `JdbcClient`, `VariantLookup` | `carts` (V1:154), `cart_items` (V1:161) |
| `Order.java`, `OrderItem.java` | Entity; `Order` có `addItem`, `price`, `moveTo`, `markPaid`, `cancel` | — | `orders`, `order_items` |
| `OrderRepository.java` | `findByIdempotencyKey`, `lockByCode` (khóa `PESSIMISTIC_WRITE`), `adminSearch` | — | `orders` |
| `OrderStatus.java` | enum + bảng chuyển trạng thái hợp lệ `canMoveTo`, `holdsReservation` | — | — |
| `OrderEvents.java` | Record sự kiện `OrderPlaced`, `OrderPaid`, `OrderCancelled`, `OrderStatusChanged` | — | (lưu vào `event_publication`) |
| `OrderDtos.java` | Record request/response (`PlaceOrderRequest`, `OrderView`, `Quote`…) | — | — |
| `OrderMapper.java` | MapStruct: `Order` → `OrderView` | — | — |
| `PaymentMethod`, `PaymentStatus` | enum | — | — |
| `ShippingProperties.java` + `OrderConfig.java` | Phí ship cố định, ngưỡng miễn phí | — | — |
| `CartCleanupJob.java` | Job 3h sáng + endpoint admin dọn giỏ | `JdbcClient` | procedure `sp_cleanup_expired_carts` (V3:211) |
| `PendingPaymentCanceller.java` | Job hủy đơn chờ thanh toán quá hạn (mặc định tắt) | `OrderService` | — |

#### `inventory` — tồn kho

| File | Vai trò | Gọi tới | Bảng / function |
| --- | --- | --- | --- |
| `InventoryService.java` | `reserve`, `release`, `commitSale` (bắt buộc trong transaction của người gọi), `importStock`, `adjust`, `lowStock`; phát `LowStockDetected` | `JdbcClient`, `ApplicationEventPublisher` | `reserve_stock` (V3:16), `release_stock` (V3:34), `commit_sale` (V3:46), `fn_low_stock` (V3:196), `inventory_movements` (V1:106) |
| `InventoryAdminController.java` | `/api/v1/admin/inventory/imports, adjustments, low-stock` | `InventoryService` | — |
| `LowStockDetected.java` | Record sự kiện | — | — |
| `LowStockLogger.java` | Nghe `LowStockDetected`, ghi log WARN | — | — |

#### `promotion` — flash sale, mã giảm giá

| File | Vai trò | Gọi tới | Bảng / function |
| --- | --- | --- | --- |
| `PromotionService.java` | API công khai cho `order`: `preview`, `redeem`, `recordUsage`, `releaseCoupon`, `claimFlash`, `releaseFlash`, `normalizePhone` | `JdbcClient` | `check_coupon` (V3:95), `claim_coupon` (V3:123), `release_coupon` (V3:144), `claim/release_flash_sale_quota` (V3:65, 76), `coupon_usages` (V2:21) |
| `PromotionController.java` | `/flash-sales/current, upcoming`, `/coupons`, `/admin/coupons`, `/admin/flash-sales` | `PromotionQueries`, `PromotionAdminService` | — |
| `PromotionQueries.java` | Đọc flash sale/coupon cho trang chủ | `JdbcClient` | `flash_sales` (V2:34), `flash_sale_items` (V2:43), `coupons` (V2:2) |
| `PromotionAdminService.java` | Tạo/sửa coupon, flash sale | `JdbcClient` | như trên |

#### `payment` — thanh toán online

| File | Vai trò | Gọi tới |
| --- | --- | --- |
| `PaymentController.java` | `/payments/provider`, `/{code}/checkout`, `/vnpay/return`, `/vnpay/ipn`, `/momo/ipn`, `/payos/webhook` | `OrderService.paymentTarget`, `OrderService.markPaid`, các gateway |
| `PaymentGateway.java` | Interface chung (`createCheckout`, `verify`) | — |
| `VnPayGateway`, `MomoGateway`, `PayOsGateway` | Mỗi cổng một lớp; ký/kiểm chữ ký | `Signatures`, `ResilientCall` |
| `PaymentConfig.java` | Tạo **đúng một** gateway theo `app.payment.provider` (`:51, 59, 69`); bọc gọi mạng bằng circuit breaker `payment` (`:27-28`) | `CircuitBreakerRegistry` |
| `PaymentProperties.java` | Record gắn `app.payment.*` | — |
| `ResilientCall.java` | Interface bọc lời gọi mạng | — |
| `Signatures.java` | HMAC SHA-256/512, so sánh hằng thời gian | — |
| `GatewayException`, `GatewayUnavailableException` | Lỗi cổng / mạch đang mở | — |

Mặc định `PAYMENT_PROVIDER=none` nên không có bean gateway nào; `checkout` trả 503 "Thanh toán online chưa bật".

#### `review`, `content` — nhỏ, đọc trước để làm quen

| File | Vai trò | Bảng |
| --- | --- | --- |
| `review/ReviewController.java` | `/products/{slug}/reviews`, `/summary`, `/eligibility`, `/admin/reviews` | — |
| `review/ReviewService.java` | Chỉ cho đánh giá khi có đơn `DELIVERED` chứa sản phẩm | `reviews` (V2:59), đọc `orders`, `order_items`, `products`, `users` |
| `content/BannerController.java` | `/banners` (công khai), `/admin/banners` | — |
| `content/BannerService.java` | CRUD banner | `banners` (V2:82) |

#### `reporting` — dashboard, báo cáo

| File | Vai trò | Gọi tới | Bảng / function |
| --- | --- | --- | --- |
| `DashboardController.java` | `/admin/dashboard/summary`, `/admin/reports/*` (gồm `.xlsx`, `.pdf`) | `DashboardService`, `RevenueReportExporter`, `ReportExportLimiter` | — |
| `DashboardService.java` | Số liệu tổng quan (cache 2 phút), doanh thu, top sản phẩm, sắp hết | `JdbcClient` | `fn_revenue_by_day` (V3:159), `fn_top_products` (V3:182), `fn_low_stock`, `orders`, `users` |
| `RevenueReportExporter.java` | Apache POI / OpenPDF | `DashboardService` | — |
| `ReportExportLimiter.java` | Giới hạn số file xuất đồng thời (vượt → 503) | — | — |
| `ReportCacheRefresher.java` | Job mỗi phút làm mới cache tổng quan | `DashboardService.refreshSummary` | — |
| `OrderActivityListener.java` | Nghe `OrderPlaced`, `OrderCancelled` → ghi log | — | — |
| `N8nDailyReportController.java` | `GET /api/v1/integration/n8n/daily-report` cho n8n (kiểm `X-Webhook-Secret`) | `DashboardService` | — |

#### `integration` — n8n

| File | Vai trò | Gọi tới |
| --- | --- | --- |
| `N8nOrderWebhook.java` | Nghe 4 sự kiện, POST JSON `{event, data}` sang n8n; retry + circuit breaker `n8n`; HTTP/1.1 bắt buộc (`:52-54`) | `RestClient`, `CircuitBreakerRegistry`, `RetryRegistry` |

Chỉ tồn tại khi `N8N_WEBHOOK_URL` khác rỗng (`:30`).

#### `chaos` — giả lập sự cố (chỉ profile `chaos`)

`ChaosController` (`/api/v1/admin/chaos/*`, chỉ ADMIN), `ChaosService` (gây trễ, lỗi, rò bộ nhớ, giữ kết nối DB), `ChaosConfig`, `LoadtestCleaner` (gọi `OrderService` để dọn đơn tải thử). Mọi lớp có `@Profile("chaos")`.

#### `shared` — dùng chung

| File | Vai trò | Ai dùng |
| --- | --- | --- |
| `ApiException.java` | Lỗi nghiệp vụ có status, title, `Retry-After` | Mọi service |
| `OutOfStockException.java` | 409 kèm `sku` | `InventoryService.reserve` |
| `GlobalExceptionHandler.java` | `@RestControllerAdvice`: exception → ProblemDetail | Spring MVC tự gọi |
| `DbErrors.java` | Đọc SQLSTATE `PS001..PS004` từ stored function → `ApiException` | `InventoryService`, `PromotionService`, `GlobalExceptionHandler` |
| `CurrentUser.java` | Lấy `uid`, `sub` từ JWT trong `SecurityContextHolder` | `OrderService`, `CartService`, `MeController`, `AuditLogger`… |
| `CacheConfig.java`, `CacheNames.java` | Tên cache + TTL; lỗi cache = cache miss | `@Cacheable/@CacheEvict` ở catalog, reporting |
| `RateLimitConfig/Filter/Properties`, `RateLimiter`, `InMemoryRateLimiter`, `RedisRateLimiter` | Bucket4j | Filter trước Security |
| `SchedulingConfig.java` | ShedLock dùng bảng `shedlock` (V5) | Mọi `@SchedulerLock` |
| `AuditLogger.java` | Ghi `audit_log` (V1:220) | `CatalogAdminService`, `PromotionAdminService` |
| `PageResponse.java` | Kiểu trả về có phân trang | Controller danh sách |
| `Slugs.java` | Tạo slug không dấu | `CatalogAdminService` |
| `OpenApiConfig.java` | Swagger `/swagger-ui.html`, scheme `bearer` | — |

---

## 5. Truy vết 1: Đăng nhập và dùng JWT

### 5.1. `POST /api/v1/auth/login`

```mermaid
sequenceDiagram
  autonumber
  participant FE as frontend lib/auth.ts:85
  participant NX as Next.js rewrite<br/>next.config.ts:14
  participant RL as RateLimitFilter
  participant SEC as SecurityConfig
  participant AC as AuthController
  participant CS as CustomerService
  participant UR as UserRepository
  participant TS as TokenService
  participant DB as PostgreSQL

  FE->>NX: POST /api/v1/auth/login {email, password}
  NX->>RL: chuyển tới :8080
  RL->>RL: luật "login" 10 lần/phút/IP (application.yml:109)
  RL->>SEC: qua
  SEC->>AC: /api/v1/auth/** permitAll (SecurityConfig.java:49)
  AC->>CS: authenticate(email, password) (AuthController.java:35)
  CS->>UR: findByEmailIgnoreCase (CustomerService.java:38)
  UR->>DB: SELECT ... FROM users WHERE lower(email)=lower(?)
  DB-->>UR: User
  CS->>CS: lọc enabled + PasswordEncoder.matches (bcrypt) (:39-40)
  CS-->>AC: Optional<UserView>
  AC->>TS: tokens::issue(UserView)
  TS->>TS: tạo claims iss, sub=email, uid, roles, exp=+15m (TokenService.java:39-42)
  TS->>TS: ký HS256 (:43-44)
  TS->>DB: INSERT refresh_tokens(user_id, token_hash=sha256, expires_at) (:49-51)
  TS-->>AC: TokenPair(accessToken, refreshToken, 900, "Bearer", user)
  AC-->>FE: 200 JSON
  FE->>FE: lưu vào localStorage (lib/auth.ts:17)
```

Bảng chi tiết:

| Bước | File:dòng | Chuyện gì xảy ra |
| --- | --- | --- |
| 1 | `frontend/src/lib/auth.ts:85` | Gọi `api("/auth/login", {method: "POST", json})`. |
| 2 | `frontend/next.config.ts:14` | `/api/v1/:path*` được Next.js chuyển sang `API_URL` (mặc định `localhost:8080`). |
| 3 | `shared/RateLimitFilter.java:45-64` | Khớp luật `login`; quá 10 lần/phút → 429. |
| 4 | `auth/SecurityConfig.java:49` | `permitAll`: không cần token. |
| 5 | `auth/AuthController.java:25` | Record `LoginRequest(@NotBlank email, @NotBlank password)`; `@Valid` sai → 400 qua `GlobalExceptionHandler.java:118-128`. |
| 6 | `auth/AuthController.java:33-36` | `customers.authenticate(...).map(tokens::issue).orElseThrow(401)`. |
| 7 | `customer/CustomerService.java:36-42` | `@Transactional(readOnly = true)`; tìm user, bỏ tài khoản bị khóa, so mật khẩu bằng `PasswordEncoder` (bean ở `SecurityConfig.java:94-97`, dạng `{bcrypt}...`). |
| 8 | `customer/UserRepository.java:7` | Spring Data tự sinh SQL từ tên hàm `findByEmailIgnoreCase`. |
| 9 | `customer/User.java:6-8` | Entity ↔ bảng `users` (`V1__init.sql:120`). |
| 10 | `auth/TokenService.java:36-53` | `@Transactional`: ký JWT bằng `JwtEncoder` (bean `SecurityConfig.java:104`), sinh refresh token 32 byte ngẫu nhiên, **chỉ lưu hash** vào `refresh_tokens` (`V1__init.sql:132`). |
| 11 | `auth/JwtProperties.java:7` | TTL lấy từ `application.yml:55-56`. |
| Lỗi | `shared/ApiException.java:44-46` → `GlobalExceptionHandler.java:48-59` | Sai mật khẩu → 401 `{"title":"Chưa xác thực","detail":"Sai email hoặc mật khẩu"}`. |

### 5.2. Các request sau khi đã đăng nhập (ví dụ `GET /api/v1/me`)

| Bước | File:dòng |
| --- | --- |
| Gắn header `Authorization: Bearer <access>` | `frontend/src/lib/auth.ts:46` |
| Bật resource server JWT | `auth/SecurityConfig.java:63` |
| Kiểm chữ ký HS256, hạn, issuer | `auth/SecurityConfig.java:107-111` (`JwtValidators.createDefaultWithIssuer`) |
| Đổi claim `roles` thành `ROLE_*` | `auth/SecurityConfig.java:84-90` |
| `/api/v1/me` rơi vào `anyRequest().authenticated()` | `auth/SecurityConfig.java:62` |
| Controller đọc id người dùng | `customer/MeController.java:25` → `shared/CurrentUser.java:20-22` (đọc claim `uid` từ `SecurityContextHolder`) |
| Token hết hạn/sai | `SecurityConfig.java:64` → 401 "Token không hợp lệ hoặc đã hết hạn" |

Không có bảng session: server không nhớ ai đã đăng nhập, mọi thông tin nằm trong JWT (stateless, `SecurityConfig.java:43`).

### 5.3. Làm mới token `POST /api/v1/auth/refresh`

`AuthController.java:38-39` → `TokenService.refresh` `:56-67`: một câu `UPDATE refresh_tokens SET revoked_at = now() WHERE token_hash = ? AND revoked_at IS NULL AND expires_at > now() RETURNING user_id`. Câu này vừa kiểm vừa thu hồi trong một bước, nên một refresh token **chỉ dùng được một lần** kể cả khi hai request gửi cùng lúc. Sau đó gọi lại `issue(...)` để cấp cặp mới.

---

## 6. Truy vết 2: Xem chi tiết sản phẩm `GET /api/v1/products/{slug}`

```mermaid
sequenceDiagram
  autonumber
  participant P as Next.js page.tsx (SSR)
  participant CC as CatalogController
  participant CACHE as Cache "productDetail"<br/>(Caffeine/Redis, 30 s)
  participant Q as CatalogQueryService
  participant DB as PostgreSQL

  P->>CC: GET /api/v1/products/dior-sauvage-edp (serverGet, revalidate 30 s)
  CC->>CACHE: query.findBySlug(slug) qua proxy @Cacheable
  alt có trong cache
    CACHE-->>CC: SlugLookup đã lưu
  else chưa có
    CACHE->>Q: gọi hàm thật
    Q->>DB: products ⨝ brands ⨝ categories ⨝ product_stats
    alt không thấy slug
      Q->>DB: slug_redirects (tối đa 5 bước)
      Q-->>CACHE: Moved(newSlug) hoặc ApiException 404
    else thấy
      Q->>DB: product_variants ⟕ active_flash_items
      Q->>DB: product_notes ⨝ fragrance_notes
      Q->>DB: product_images
      Q-->>CACHE: Found(ProductDetail)
    end
  end
  CC-->>P: 200 ProductDetail | 301 {redirectSlug} | 404 ProblemDetail
```

| Bước | File:dòng | Chuyện gì xảy ra |
| --- | --- | --- |
| 1 | `frontend/src/app/(shop)/nuoc-hoa/[brand]/[slug]/page.tsx:15` | Server component gọi `serverGet("/products/{slug}", 30)`. |
| 2 | `frontend/src/lib/api.ts:39-48` | `fetch` thẳng tới `API_URL` (không qua rewrite vì chạy trên server), `redirect: "manual"` để tự xử lý 301. |
| 3 | `auth/SecurityConfig.java:51-53` | `GET /api/v1/products/**` là `permitAll`. |
| 4 | `catalog/CatalogController.java:53-62` | `switch` trên kết quả: `Found` → 200, `Moved` → 301 + `Location`. |
| 5 | `catalog/CatalogQueryService.java:170-172` | `@Cacheable(cacheNames = PRODUCT_DETAIL, key = "#slug")`. Lần đầu chạy SQL, các lần sau trong 30 s lấy từ cache. |
| 6 | `shared/CacheConfig.java:25, 28-34` | Bật cache, TTL `productDetail` = 30 s; `:40-43` lỗi Redis thì coi như miss, đọc DB. |
| 7 | `catalog/CatalogQueryService.java:173-183` | SQL chính; `product_stats` là view (`V2:105`) tính số đã bán, điểm đánh giá. |
| 8 | `:184-187`, `:233-242` | Không thấy → tra `slug_redirects` (admin đổi slug thì slug cũ chuyển hướng). |
| 9 | `:191-201` | Biến thể + giá flash sale từ view `active_flash_items` (`V2:96`); `available = stock_qty - reserved_qty`. |
| 10 | `:203-213` | Nốt hương, ảnh. |
| 11 | `:222-227` | Gom vào record `ProductDetail` (`CatalogDtos.java`) → Jackson thành JSON. |

**Cache bị xóa khi nào:** mọi hàm sửa catalog trong `CatalogAdminService.java` có `@CacheEvict(cacheNames = PRODUCT_DETAIL, allEntries = true)` (dòng 45, 52, 60, 68, 77, 99, 127, 144, 168, 180, 198, 208, 219). `CacheConfig` đặt cache "bọc ngoài" transaction (`:21-25`) nên cache bị xóa **sau** khi DB commit.

**[Sự thật]** Tồn kho trên trang có thể trễ tới 30 s (cache API) cộng thêm `revalidate` của Next.js. Lúc đặt hàng thì kho được kiểm lại bằng `reserve_stock`, nên trễ hiển thị không làm bán vượt.

**Danh sách / tìm kiếm** (`GET /api/v1/products?q=...`): `CatalogController.java:23-42` gom tham số vào `ProductSearchCriteria` → `CatalogQueryService.search` `:47-108` dựng câu `WHERE` động, tìm không dấu bằng `f_unaccent` + `search_vector` + trigram (`%>`). Không có cache.

---

## 7. Truy vết 3: Đặt đơn `POST /api/v1/orders`

Đây là luồng dài nhất và đi qua 5 module. Phần nghiệp vụ (các bước 1–9) đã tóm tắt ở `TAI-LIEU-HE-THONG.md` mục 5; ở đây chỉ ra từng dòng code.

```mermaid
sequenceDiagram
  autonumber
  participant FE as thanh-toan/page.tsx:58
  participant OC as OrderController
  participant OS as OrderService
  participant VL as catalog.VariantLookup
  participant INV as inventory.InventoryService
  participant PR as promotion.PromotionService
  participant CS as CartService
  participant DB as PostgreSQL
  participant EV as event_publication (outbox)

  FE->>OC: POST /orders + Idempotency-Key
  OC->>OS: place(key, req) (OrderController.java:46)
  OS->>OS: kiểm key, hash SHA-256 body (OrderService.java:97-100)
  OS->>DB: tìm đơn theo idempotency_key (replayIfExists :112-119)
  alt đã có đơn cùng key
    OS-->>OC: PlaceResult(replayed=true) → 200
  end
  Note over OS,DB: tx.execute(...) mở TRANSACTION (:104)
  OS->>CS: itemsOf(cartId) nếu không gửi items (:158-164)
  OS->>VL: bySkus(skus) → giá, tồn, flash (:172-181)
  loop từng SKU theo variant_id tăng dần
    OS->>INV: reserve(variantId, sku, qty) (:132)
    INV->>DB: SELECT reserve_stock(id, qty)
    DB-->>INV: OK | lỗi PS001 → OutOfStockException 409
  end
  loop từng SKU
    OS->>PR: claimFlash(flashItemId, qty) (:138)
    PR->>DB: claim_flash_sale_quota → true/false
  end
  OS->>PR: redeem(coupon) (:144) → claim_coupon
  OS->>DB: INSERT orders + order_items (saveAndFlush :147)
  OS->>PR: recordUsage (:148) → coupon_usages
  OS->>DB: INSERT order_status_history (:149)
  OS->>CS: clear(cartId) (:150)
  OS->>EV: publishEvent(OrderPlaced) (:152-154) → lưu cùng transaction
  Note over OS,DB: COMMIT
  OS-->>OC: PlaceResult(order, false)
  OC-->>FE: 201 Created + Idempotent-Replayed: false
  EV--)EV: sau commit: gọi các listener (mục 8)
```

| Bước | File:dòng | Chi tiết |
| --- | --- | --- |
| Frontend | `frontend/src/app/(shop)/thanh-toan/page.tsx:58-59` | Sinh `idemKey` một lần cho mỗi lần bấm "Đặt hàng", gửi trong header. |
| Rate limit | `application.yml:111` | Luật `orders`: 10 lần/phút/IP. |
| Quyền | `auth/SecurityConfig.java:57` | `POST /api/v1/orders` mở cho cả khách vãng lai. Nếu có token thì `CurrentUser.id()` có giá trị và đơn gắn `user_id`. |
| Kiểm body | `order/OrderDtos.java:19-26` | `PlaceOrderRequest`: tối đa 20 dòng, SĐT đúng mẫu `^(0\|\+84)[0-9]{9}$`, địa chỉ bắt buộc. |
| Controller | `order/OrderController.java:42-50` | Trả 201 nếu đơn mới, 200 nếu là phát lại. |
| Idempotency | `order/OrderService.java:96-110` | Thiếu key → 400. Hash body; có đơn cùng key mà khác hash → 422 (`:114-115`). |
| Transaction | `order/OrderService.java:54, 104` | Dùng `TransactionTemplate` (transaction viết bằng code) thay cho `@Transactional`, để bắt được `DataIntegrityViolationException` **sau** rollback (`:106-108`): hai request cùng key chạy song song, bên thua đụng ràng buộc `UNIQUE` của `orders.idempotency_key` (`V1__init.sql:181`) và trả về đơn của bên thắng. |
| Lấy hàng | `:158-164`, `:166-170` | Lấy từ `items` hoặc từ giỏ (`CartService.itemsOf` `CartService.java:88-94`), gộp dòng trùng SKU. |
| Giá thật | `:172-181` → `catalog/VariantLookup.java:46-49` | Giá luôn đọc lại từ DB, không tin giá client gửi. SKU không bán → 422. |
| Tạo `Order` | `:125-127` → `order/Order.java:47-53` | Mã đơn `PSyyMMdd` + 6 ký tự ngẫu nhiên (`:334-338`). Trạng thái `NEW`. |
| Giữ kho | `:130-132` → `inventory/InventoryService.java:29-37` → `reserve_stock` (`V3__db_functions.sql:16-31`) | `Propagation.MANDATORY`: bắt buộc chạy trong transaction của đơn. Câu `UPDATE ... WHERE stock_qty - reserved_qty >= qty`; không đủ → `RAISE ... ERRCODE 'PS001'` → `OutOfStockException` → 409 có `sku`. Sắp theo `variant_id` để hai đơn không khóa chéo nhau (deadlock). |
| Flash sale | `:134-141` → `promotion/PromotionService.java:69-73` | Hết suất thì vẫn bán, nhưng giá thường. |
| Tính tiền | `:142-145` → `Order.java:60-66` | `total = subtotal - discount + phí ship` (`ShippingProperties.feeFor`). |
| Mã giảm giá | `:144` → `PromotionService.java:42-51` | `claim_coupon` khóa theo mã + SĐT; lỗi `PS002` → 422 qua `DbErrors.translate`. |
| Ghi đơn | `:147` → `OrderRepository` (JPA) | `saveAndFlush` để có `order.id` ngay (cần cho `coupon_usages`). `order_items` được lưu theo nhờ `cascade = ALL` (`Order.java:41`). |
| Lịch sử | `:149`, `:317-323` | `INSERT order_status_history`. |
| Xóa giỏ | `:150` → `CartService.java:96-98` | |
| Sự kiện | `:151-154` | `events.publishEvent(new OrderPlaced(...))`. Spring Modulith lưu bản ghi vào `event_publication` (`V4__event_publication.sql:4`) **trong cùng transaction**. |
| Trả về | `:155`, `:325-332` | `toView` đọc lại lịch sử, `OrderMapper` (MapStruct) đổi sang `OrderView`. |

Nếu bất kỳ bước nào ném exception (hết hàng, coupon sai…), **toàn bộ** transaction rollback: chỗ đã giữ kho, suất flash sale, lượt coupon đều không bị trừ.

### Sau khi đặt: đổi trạng thái (admin)

`PATCH /api/v1/admin/orders/{code}/status` → `OrderAdminController.java:35-37` → `OrderService.changeStatus` `:282-286` (khóa dòng bằng `lockByCode`, `OrderRepository.java:18-20`) → `applyTransition` `:288-309`:

- Kiểm `OrderStatus.canMoveTo` (bảng ở `OrderStatus.java`).
- Sang `SHIPPING`: `InventoryService.commitSale` (`commit_sale`, `V3:46`) trừ kho thật; nếu tồn ≤ ngưỡng thì phát `LowStockDetected` (`InventoryService.java:63-65`).
- Sang `CANCELLED` khi còn giữ chỗ: `release`, `releaseFlash`, `releaseCoupon`.
- Ghi lịch sử, phát `OrderCancelled` hoặc `OrderStatusChanged`.

---

## 8. Sự kiện Spring Modulith: ai phát, ai nghe

| Sự kiện (record) | Phát ở | Nghe ở | Kết quả |
| --- | --- | --- | --- |
| `OrderEvents.OrderPlaced` | `order/OrderService.java:152` | `integration/N8nOrderWebhook.java:62-63` | POST `order.placed` sang n8n |
| | | `reporting/OrderActivityListener.java:17-20` | Log "Đơn mới ..." |
| `OrderEvents.OrderPaid` | `order/OrderService.java:232` (`markPaid`, từ `PaymentController`) | `N8nOrderWebhook.java:65-66` | POST `order.paid` |
| `OrderEvents.OrderCancelled` | `order/OrderService.java:305-306` | `N8nOrderWebhook.java:68-69` | POST `order.cancelled` |
| | | `OrderActivityListener.java:22-25` | Log "Đơn ... đã hủy" |
| `OrderEvents.OrderStatusChanged` | `order/OrderService.java:307` | **chưa có ai nghe** | Chỉ lưu trong `event_publication` |
| `inventory.LowStockDetected` | `inventory/InventoryService.java:64` | `inventory/LowStockLogger.java:16-19` | Log WARN |
| | | `N8nOrderWebhook.java:71-72` | POST `inventory.low_stock` |

```mermaid
flowchart LR
  subgraph TX["Transaction đặt đơn (OrderService.doPlace)"]
    A["INSERT orders, order_items ..."] --> B["publishEvent(OrderPlaced)"]
    B --> C["INSERT event_publication<br/>(completion_date = NULL)"]
  end
  TX -->|COMMIT| D{"Modulith gọi từng listener<br/>sau commit, transaction mới"}
  D --> E["N8nOrderWebhook.on(OrderPlaced)<br/>retry 3 lần, circuit breaker n8n"]
  D --> F["OrderActivityListener.on(OrderPlaced)"]
  E -->|thành công| G["UPDATE event_publication<br/>SET completion_date = now()"]
  E -->|ném lỗi| H["Bản ghi giữ completion_date NULL<br/>→ gửi lại khi app khởi động lại<br/>(application.yml:49)"]
  F --> G
```

Ghi chú:

- `@ApplicationModuleListener` = `@TransactionalEventListener` (chạy **sau commit**) + `@Transactional(REQUIRES_NEW)` + `@Async`. Nếu đơn bị rollback, listener không bao giờ chạy. **[Chưa kiểm chứng]** repo không có `@EnableAsync` riêng; theo tài liệu Spring Modulith thì auto-config của Modulith tự bật async, và comment ở `LowStockLogger.java:9` cũng nói "chạy bất đồng bộ". Muốn chắc, đặt breakpoint trong listener và xem tên thread.
- Mỗi listener có một dòng riêng trong `event_publication`, nên n8n lỗi không làm listener log bị gửi lại.
- `N8nOrderWebhook` coi lỗi 4xx là "n8n còn sống nhưng từ chối" và chỉ log WARN (`:82-93`), không ném lỗi, nên sự kiện đó được đánh dấu xong và **không** gửi lại.
- Test minh họa: `src/test/java/vn/shop/perfume/EventPublicationIntegrationTest.java`.

---

## 9. Job định kỳ và bean có điều kiện

### Job `@Scheduled`

| Job | File:dòng | Lịch | Khóa ShedLock | Bật khi |
| --- | --- | --- | --- | --- |
| Dọn giỏ cũ | `order/CartCleanupJob.java:29-34` | 3h sáng giờ VN | `cartCleanup` | Luôn bật |
| Hủy đơn chờ thanh toán | `order/PendingPaymentCanceller.java:29-39` | mỗi 5 phút | `pendingPaymentCanceller` | `ORDER_AUTO_CANCEL=true` |
| Làm mới cache tổng quan | `reporting/ReportCacheRefresher.java:19-23` | mỗi 1 phút | `dashboardRefresh` | Mặc định bật |

Chuỗi liên kết: `PerfumeApplication.java:9` (`@EnableScheduling`) bật lịch → `shared/SchedulingConfig.java:15-24` (`@EnableSchedulerLock`, `JdbcTemplateLockProvider`) dùng bảng `shedlock` (`V5__shedlock.sql:2`) để nhiều instance không chạy trùng.

`CartCleanupJob` cố ý **không** có `@Transactional` vì procedure `sp_cleanup_expired_carts` tự `COMMIT` theo lô (`CartCleanupJob.java:16-19`).

### Bean chỉ có khi cấu hình bật

| Bean | Điều kiện | File:dòng |
| --- | --- | --- |
| `N8nOrderWebhook` | `N8N_WEBHOOK_URL` khác rỗng | `integration/N8nOrderWebhook.java:30` |
| `N8nDailyReportController` | `N8N_WEBHOOK_SECRET` khác rỗng | `reporting/N8nDailyReportController.java:23` |
| `PendingPaymentCanceller` | `app.orders.auto-cancel.enabled=true` | `order/PendingPaymentCanceller.java:19` |
| `VnPayGateway` / `MomoGateway` / `PayOsGateway` | `PAYMENT_PROVIDER=vnpay/momo/payos` | `payment/PaymentConfig.java:51/59/69` |
| `S3StorageService` | `STORAGE_TYPE=s3` | `catalog/StorageConfig.java:14` |
| `RateLimitConfig` (cả filter) | `RATE_LIMIT_ENABLED` ≠ false | `shared/RateLimitConfig.java:14` |
| `RedisRateLimiter` | `RATE_LIMIT_BACKEND=redis` | `shared/RateLimitConfig.java:19` |
| Mọi lớp `chaos` | profile `chaos` | `chaos/*.java` (`@Profile("chaos")`) |

---

## 10. Migration Flyway và module sở hữu

```mermaid
flowchart TD
  V1["V1__init.sql<br/>catalog, users, carts, orders,<br/>inventory_movements, audit_log"] --> V2["V2__commerce_features.sql<br/>coupons, flash_sales, reviews,<br/>wishlists, banners + 2 view"]
  V2 --> V3["V3__db_functions.sql<br/>reserve/release/commit, coupon,<br/>flash quota, báo cáo, procedure, trigger"]
  V3 --> V4["V4__event_publication.sql<br/>outbox Modulith"]
  V4 --> V5["V5__shedlock.sql"]
  V5 -.profile dev.-> R["db/seed/R__demo_data.sql<br/>(repeatable, chạy lại khi file đổi)"]
```

| Bảng | Migration:dòng | Module ghi | Module đọc thêm |
| --- | --- | --- | --- |
| `brands`, `categories`, `products`, `product_variants`, `fragrance_notes`, `product_notes`, `product_images`, `slug_redirects` | V1:11-99 | catalog | order (qua `VariantLookup`), promotion, review |
| `product_variants.stock_qty/reserved_qty` | V1:55 | **inventory** (qua function) | catalog |
| `inventory_movements` | V1:106 | inventory, catalog admin | — |
| `users` | V1:120 | customer | review, reporting |
| `refresh_tokens` | V1:132 | auth (`TokenService`) | customer (thu hồi khi đổi mật khẩu) |
| `addresses` | V1:141 | customer | — |
| `carts`, `cart_items` | V1:154, 161 | order (`CartService`) | catalog admin |
| `orders`, `order_items`, `order_status_history` | V1:170-209 | order | review, reporting, chaos |
| `audit_log` | V1:220 | shared (`AuditLogger`) | — |
| `coupons`, `coupon_usages`, `flash_sales`, `flash_sale_items` | V2:2-43 | promotion | catalog (view) |
| `reviews` | V2:59 | review | view `product_stats` |
| `wishlists` | V2:74 | customer | — |
| `banners` | V2:82 | content | — |
| `event_publication(_archive)` | V4:4, 20 | Spring Modulith | — |
| `shedlock` | V5:2 | ShedLock | — |

---

## 11. Tự kiểm tra hiểu bài

Mỗi câu trả lời được bằng cách mở đúng file trong bảng trên:

1. Đăng nhập sai 11 lần trong 1 phút thì lần thứ 11 dừng ở file nào, trước hay sau `AuthController`?
2. Vì sao `InventoryService.reserve` dùng `Propagation.MANDATORY`? Điều gì xảy ra nếu một controller gọi thẳng nó?
3. Admin đổi giá một biến thể. Khách thấy giá mới sau tối đa bao lâu, và dòng nào xóa cache?
4. Tắt n8n rồi đặt đơn. Đơn có được tạo không? Bản ghi nào trong DB cho biết thông báo chưa gửi được?
5. Thêm một listener gửi email khi `OrderStatusChanged`: đặt file ở module nào, dùng annotation gì, cần sửa `OrderService` không?

Gợi ý cách tự lần theo một luồng mới: bắt đầu từ URL → tìm `@GetMapping/@PostMapping` chứa đường dẫn đó → đọc controller gọi service nào → trong service tìm `jdbc.sql(`, `Repository.` và `publishEvent(` → tra bảng ở mục 10 và listener ở mục 8.
