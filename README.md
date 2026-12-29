# Perfume Shop – MVP (Sprint 0–2 + trải nghiệm mua sắm kiểu sàn TMĐT)

Spring Boot 4.2 (Java 21) modular monolith + React 19 (Vite, React Router, SPA) + PostgreSQL. Dựng theo "Kịch bản xây dựng Shop Nước Hoa".

## Chạy nhanh bằng Docker

```powershell
copy .env.example .env      # rồi sửa DB_PASSWORD, JWT_SECRET (>= 32 ký tự), ADMIN_PASSWORD (>= 12 ký tự)
docker compose up -d --build
```

- Web: http://localhost:3000
- Swagger UI: http://localhost:8080/swagger-ui.html (bấm Authorize, dán `accessToken` lấy từ `POST /api/v1/auth/login`)
- Profile `dev` nạp 4 sản phẩm demo (`db/seed/R__demo_data.sql`). Đặt `SPRING_PROFILES_ACTIVE=prod` để không nạp.

## Chạy sẵn hằng ngày không cần IntelliJ (máy dev Windows)

`docker-compose.app.yml` chạy backend + frontend trong Docker, dùng PostgreSQL cài trên máy (5432, `shop/shop`)
và hạ tầng của `docker-compose.infra.yml`. Container có `restart: unless-stopped`, nên chỉ cần Docker Desktop
bật cùng Windows (Settings → General → "Start Docker Desktop when you sign in") là web tự chạy.

| Việc | Lệnh (hoặc bấm đúp `scripts\app.cmd`) | Trong IntelliJ |
|---|---|---|
| Build lại từ mã mới và chạy | `scripts\app.cmd up` | Run "App Docker: build + chạy (3000 + 8080)" |
| Tắt | `scripts\app.cmd down` | Run "App Docker: tắt" |
| Debug backend trong IntelliJ | tự động: "PerfumeApi (dev)" chạy `app.cmd ide` trước khi khởi động | Run/Debug "PerfumeApi (dev)" |
| Trả cổng 8080 về Docker | tắt backend IntelliJ, rồi `scripts\app.cmd api` | |
| Xem trạng thái, log | `scripts\app.cmd status`, `scripts\app.cmd logs api` | |

Web trong Docker gọi backend qua `host.docker.internal:8080`, tức là ai đang giữ cổng 8080 (container api hoặc
IntelliJ) thì web dùng cái đó; web 3000 không phải tắt khi debug backend. Muốn sửa giao diện có hot reload thì
`docker compose -f docker-compose.app.yml stop web` rồi `npm run dev` trong `frontend/`.

Container web là **nginx** phục vụ bản build React (`frontend/Dockerfile`, `frontend/nginx.conf.template`) và chuyển tiếp
`/api/v1`, `/uploads`, `/media`, `/sitemap.xml`, `/robots.txt`. Địa chỉ backend (`API_URL`) và MinIO (`MEDIA_URL`) đọc lúc
container chạy, đổi không cần build lại.

## Chạy không dùng Docker (Windows)

1. Cài PostgreSQL 16/17 (bộ cài Windows đã có sẵn extension `unaccent`, `pg_trgm`). Tạo DB:
   `CREATE USER shop WITH PASSWORD 'shop'; CREATE DATABASE perfume OWNER shop;`
   (`unaccent`, `pg_trgm` là extension "trusted" từ PostgreSQL 13, nên Flyway tự tạo bằng user chủ DB.)
2. Backend:
   ```powershell
   cd backend
   $env:ADMIN_EMAIL="admin@shop.local"; $env:ADMIN_PASSWORD="admin-password-123"
   mvn spring-boot:run "-Dspring-boot.run.profiles=dev"
   ```
3. Frontend:
   ```powershell
   cd frontend
   npm install
   npm run dev        # Vite dev server http://localhost:3000, chuyển tiếp /api/v1 sang http://localhost:8080
   ```
   Biến môi trường của dev server (đặt trước `npm run dev`): `API_URL` (backend, mặc định `http://localhost:8080`),
   `MEDIA_URL` (MinIO), `PORT` (mặc định 3000). Biến `VITE_*` được ghi vào bản build: `VITE_API_PUBLIC_URL` (link Swagger
   trong trang quản trị), `VITE_GRAFANA_URL`, `VITE_SITE_URL` (domain chính thức cho canonical/JSON-LD, mặc định domain đang mở).
   `npm run build` kiểm tra kiểu (tsc) rồi build ra `frontend/dist`; `npm run preview` chạy thử bản build ở cổng 3000.

## Frontend (React + Vite)

- `src/main.tsx` → `src/App.tsx`: bảng route của React Router, URL tiếng Việt giữ nguyên như bản Next.js cũ.
- `src/pages/shop/*`: trang cửa hàng; `src/pages/admin/AdminApp.tsx`: route `/admin/*`, tải thành chunk riêng kèm `admin.css`.
- `src/components/Link.tsx`, `src/lib/router.ts`: giữ API `href`, `useRouter().push/replace`, `usePathname` như Next để code cũ ít phải sửa.
- `src/lib/useApi.ts`: hook tải dữ liệu công khai (thay cho fetch phía server của Next). `src/lib/auth.ts`: API cần đăng nhập.
- `src/components/Seo.tsx`: đặt title, description, canonical, robots, Open Graph cho từng trang (thay `metadata`/`generateMetadata`).
- Sitemap và robots do backend sinh: `GET /api/v1/seo/sitemap.xml`, `GET /api/v1/seo/robots.txt` (URL tuyệt đối theo biến `SITE_URL`
  của backend); Vite/nginx chuyển tiếp `/sitemap.xml`, `/robots.txt` về đó.
- React Router 7 (không dùng bản 8) vì bản 8 cần Node >= 22.22, máy dev đang dùng Node 20.

**Đánh đổi so với Next.js SSR:** HTML gửi về chỉ là khung rỗng, nội dung và thẻ SEO do JavaScript dựng.
Googlebot chạy JavaScript nên vẫn đọc được (chậm hơn, có thể trễ vài ngày khi lập chỉ mục); bot không chạy JavaScript
(Facebook, Zalo, Messenger khi xem trước link, nhiều công cụ tìm kiếm khác) chỉ thấy tiêu đề/mô tả mặc định trong `index.html`.
Trang đầu tiên cũng hiện chậm hơn một nhịp (tải JS rồi mới gọi API). Nếu cần chia sẻ link sản phẩm đẹp trên mạng xã hội,
cách nhẹ nhất là cho nginx chuyển request của bot (theo User-Agent) tới một endpoint backend trả HTML có sẵn thẻ Open Graph,
hoặc prerender sẵn các trang sản phẩm lúc build.

## Test

```powershell
cd backend
mvn verify                    # cần Docker Desktop (Testcontainers, PostgreSQL 17)
# Không có Docker: trỏ vào một DB rỗng dùng riêng cho test (sẽ bị xóa sạch)
$env:TEST_DB_URL="jdbc:postgresql://localhost:5432/perfume_test"; mvn verify
```

Gồm: `ApplicationModules.verify()` (chặn phụ thuộc vòng giữa module), tìm kiếm không dấu, redirect slug 301,
phân quyền, xoay vòng refresh token, đặt đơn idempotent, **100 request đồng thời mua 1 SKU còn 5 → đúng 5 đơn**,
10 request cùng Idempotency-Key → 1 đơn, giá vốn bình quân khi nhập kho.

## Đã làm

| Phần | Ghi chú |
|---|---|
| Schema Flyway `V1__init.sql` | brands, categories, products (tsvector + trigram), product_variants (FULL/DECANT/TESTER, stock/reserved, version), notes, images, slug_redirects, inventory_movements, users, refresh_tokens, addresses, carts, orders (snapshot giá vốn, idempotency_key), order_status_history, audit_log |
| Catalog public | `GET /products` lọc brand/gender/concentration/note/type/minPrice/maxPrice + `q` không dấu ("nuoc hoa nam", "ho phach"); `GET /products/{slug}` (slug cũ → 301); `/brands`, `/categories`, `/notes`, `/seo/sitemap-data` |
| Admin | CRUD brand, danh mục (cây cha/con), product (+ biến thể, nốt hương, ảnh theo URL hoặc upload), đổi trạng thái DRAFT/PUBLISHED/ARCHIVED, ngừng bán biến thể, xóa sản phẩm chưa phát sinh giao dịch; phiếu nhập (giá vốn bình quân), điều chỉnh kiểm kê, danh sách sắp hết hàng; quản lý đơn; mọi thao tác ghi `audit_log` |
| Auth | Đăng ký/đăng nhập, JWT HS256 15 phút, refresh token 30 ngày lưu hash, dùng 1 lần; role ADMIN/STAFF/CUSTOMER; admin đầu tiên tạo từ `ADMIN_EMAIL`/`ADMIN_PASSWORD` |
| Giỏ hàng | Lưu Postgres, khóa bằng UUID; giá luôn đọc lại từ catalog |
| Đặt đơn COD | `Idempotency-Key` bắt buộc; giữ kho bằng `UPDATE ... WHERE stock_qty - reserved_qty >= :q`; xuất kho thật khi chuyển SHIPPING; hủy trả kho; COD tự thành PAID khi DELIVERED; khách tra cứu đơn cần mã + SĐT |
| Lỗi | ProblemDetail (RFC 9457), ví dụ hết hàng trả 409 kèm `sku` |
| Frontend | Trang chủ lọc/tìm (React SPA), trang sản phẩm `/nuoc-hoa/{brand}/{slug}` với metadata, canonical, Open Graph, JSON-LD Product + BreadcrumbList (không có aggregateRating giả), giỏ hàng, thanh toán COD, tra cứu đơn, `sitemap.xml`, `robots.txt`; trang lọc đặt `noindex` + canonical |
| Hạ tầng | docker-compose (postgres, api, web), `docker-compose.infra.yml` (redis, minio, prometheus, grafana — xem mục Hạ tầng Docker), Dockerfile 2 tầng, GitHub Actions CI (`docs/github-ci.yml`: chép vào `.github/workflows/ci.yml` khi đưa lên GitHub) |

## Bản nâng cấp "trải nghiệm kiểu sàn TMĐT" (1 người bán)

Giao diện tự thiết kế (bảng màu rượu vang/hồng/vàng), không dùng logo, màu hay thương hiệu của sàn nào. Tên **"Hương Lưu"** chỉ là tên tạm, đổi trong `frontend/src/components/Header.tsx` và `app/layout.tsx`.

| Tính năng | Backend | Frontend |
|---|---|---|
| Flash sale có đếm ngược, giới hạn suất | `V2`: `flash_sales`, `flash_sale_items`, view `active_flash_items`; trừ suất nguyên tử, hủy đơn trả suất | Khối flash sale trang chủ, thanh "đã bán", dải flash trên trang sản phẩm |
| Mua kèm deal sốc, combo mua nhiều giảm % | `V10`: `deals`, `deal_items`; `promotion/DealPricer` tính giá, không cộng dồn với flash sale (lấy giá thấp hơn) | Khối deal trên trang sản phẩm, nhãn deal ở giỏ/thanh toán, tạo ở Quản trị > Khuyến mãi |
| Chọn từng món trong giỏ để thanh toán | `selectedSkus` ở `/orders/quote` và `/orders`; đặt xong chỉ xóa các món đã đặt | Ô chọn từng món, "Chọn tất cả"; "Mua ngay" chỉ chọn món vừa mua |
| Mã giảm giá (% hoặc số tiền, đơn tối thiểu, giảm tối đa, giới hạn lượt, 1 lần/SĐT) | `coupons`, `coupon_usages`; khóa `pg_advisory_xact_lock`; hủy đơn trả lượt | Dải voucher trang chủ, chọn/nhập mã ở thanh toán, `POST /orders/quote` tính trước |
| Đánh giá sao + bình luận | Chỉ khách có đơn DELIVERED; 1 đánh giá/sản phẩm/khách; admin ẩn/hiện | Tóm tắt điểm, lọc theo sao, form đánh giá |
| Đã bán / điểm trung bình trên thẻ sản phẩm | view `product_stats` (không tính đơn hủy) | Thẻ sản phẩm, trang chi tiết |
| Tìm kiếm gợi ý + bộ lọc | `/products/suggest`, lọc danh mục, flash sale, còn hàng, số sao; sắp xếp bán chạy/đánh giá/mới nhất/giá | Gợi ý khi gõ (phím ↑↓), sidebar lọc, thanh sắp xếp, phân trang |
| Sản phẩm liên quan | `/products/{slug}/related` | "Có thể bạn cũng thích" |
| Tài khoản | Hồ sơ, đổi mật khẩu (thu hồi refresh token), sổ địa chỉ (tối đa 10), yêu thích | `/tai-khoan`, đơn mua theo tab trạng thái + timeline, tự hủy đơn khi chưa giao |
| Banner trang chủ | `banners` + CRUD admin | Carousel tự chạy |
| Trang quản trị web | Dashboard, báo cáo ngày (giờ VN), top sản phẩm | `/admin`: tổng quan + biểu đồ doanh thu, đơn hàng, sản phẩm, thương hiệu, danh mục, kho, khuyến mãi, banner, đánh giá |

## Trang quản trị

Đăng nhập ở **`/admin/dang-nhap`** (trang đăng nhập riêng của khu quản trị) bằng tài khoản ADMIN/STAFF (dev: `admin@shop.local` / `admin-password-123`), sẽ tự chuyển vào `/admin`. Tài khoản khách hàng đăng nhập ở đây bị từ chối.

Giao diện quản trị **tách riêng** khỏi cửa hàng (hai nhánh route trong `frontend/src/App.tsx`):
- `frontend/index.html`, `frontend/src/main.tsx`: khung HTML gốc và CSS chung (`src/styles/globals.css`).
- `ShopLayout` trong `frontend/src/App.tsx`: các trang cửa hàng (trang chủ, `/nuoc-hoa`, `/tim-kiem`, `/gio-hang`, `/thanh-toan`, `/tai-khoan`, `/dang-nhap`, `/dang-ky`, `/don-hang`) dùng header tìm kiếm/giỏ hàng + footer (`components/ShopChrome.tsx`).
- `frontend/src/pages/admin/AdminApp.tsx`: gốc khu quản trị (nạp `admin.css`, tải riêng). `pages/admin/AdminLoginPage.tsx`: trang đăng nhập quản trị riêng, không dùng giao diện cửa hàng.
- Các trang còn lại của `/admin` bọc trong khung quản trị riêng (`components/AdminShell.tsx`): sidebar trái, thanh trên có tên người dùng, nút "Xem cửa hàng" và "Đăng xuất"; không có header/footer cửa hàng. Trên màn hình hẹp, sidebar thu vào nút ☰.
- Chưa đăng nhập mà vào `/admin/...` → tự chuyển tới `/admin/dang-nhap?next=...`; đăng xuất cũng quay về trang này. Tài khoản khách hàng → báo "Không có quyền truy cập" kèm nút đăng nhập tài khoản khác.
- Khi đăng nhập bằng tài khoản ADMIN/STAFF, header cửa hàng có link "Trang quản trị".
- Ảnh chụp: `docs/layout-shop.png`, `docs/layout-admin.png`, `docs/admin-login.png`; trước/sau khi làm lại giao diện: `docs/admin-before-*.png`, `docs/admin-after-*.png`.

Giao diện quản trị (CSS/thành phần dùng chung):

- `frontend/src/styles/admin.css`: CSS chỉ dành cho admin, mọi quy tắc nằm dưới `.admin-shell`, chỉ dùng biến màu/khoảng cách trong `globals.css`, nên không ảnh hưởng cửa hàng. Gồm: sidebar 240px có icon, topbar 56px, thẻ (card), thanh công cụ, bảng (header dính, xen màu dòng, cột số căn phải, cột thao tác, ảnh 48px), badge trạng thái, nút (primary/outline/danger), form 2 cột, phân trang, trạng thái rỗng/đang tải, thông báo. Dưới 900px sidebar trượt ra từ nút ☰.
- `frontend/src/components/admin/ui.tsx`: `PageHeader`, `Card`, `Alerts`, `EmptyState`, `Loading`, `StatusBadge`, `Pager`. Trang admin mới nên dùng các thành phần này thay vì tự viết CSS.

| Trang | Chức năng |
|---|---|
| `/admin/san-pham` | Danh sách có ảnh thu nhỏ, tìm theo tên/thương hiệu/SKU, lọc trạng thái; **Xóa** (chỉ ADMIN) |
| `/admin/san-pham/moi`, `/admin/san-pham/{id}` | Thêm/sửa thông tin, nốt hương, SEO, biến thể; **tải ảnh từ máy** (nhiều ảnh), đặt ảnh chính; xuất bản/ẩn/xóa |
| `/admin/thuong-hieu` | Thêm/sửa/xóa thương hiệu, tải logo từ máy |
| `/admin/danh-muc` | Thêm/sửa/xóa danh mục, chọn danh mục cha (hiển thị dạng cây) |

Quy tắc xóa (API trả 409 kèm lý do):
- Sản phẩm: chỉ xóa được khi chưa có đơn hàng, phiếu nhập/kiểm kê hay flash sale; nếu đã có thì dùng **Ẩn**.
- Thương hiệu: không xóa được khi còn sản phẩm. Danh mục: không xóa được khi còn sản phẩm hoặc danh mục con.
- Xóa sản phẩm/thương hiệu/danh mục chỉ dành cho ADMIN; STAFF được thêm/sửa.

Upload ảnh: `POST /api/v1/admin/uploads/images` (multipart, field `file`). Chỉ nhận JPG/PNG/WebP/GIF ≤ 5 MB (kiểm tra theo chữ ký file, không nhận SVG). File lưu ở `backend/uploads/products/` (đổi bằng biến `UPLOAD_DIR`), phục vụ công khai tại `/uploads/...`; frontend (Vite dev / nginx) chuyển tiếp `/uploads/*` sang backend. Thư mục này nằm trong `.gitignore`, khi triển khai cần gắn volume để không mất ảnh.

## Hệ màu (design tokens)

Phong cách tối giản, nhiều khoảng trắng: nền ngà, chữ nâu espresso, nhấn màu đào. Bảng màu theo ảnh tham khảo của chủ shop.

- Toàn bộ màu nằm ở đầu `frontend/src/styles/globals.css`, gồm hai lớp:
  - **Thang màu** sinh trong không gian **OKLCH**: `--espresso-50…900`, `--peach-50…900`, `--neutral-0…900` (50 là Trắng ngà #FAF8F5, 100 là Be sáng #F3EFEA) và các màu trạng thái.
  - **Vai trò**: `--bg`, `--surface`, `--ink`, `--brand`, `--brand-ink`, `--accent`… Component chỉ dùng biến vai trò. Muốn đổi bảng màu thì sửa thang màu, không sửa component.
- **Tỷ lệ 60-30-10:**
  - 60%: nền ngà/be.
  - 30%: nâu espresso, dùng cho chữ, nút chính và thanh flash sale.
  - 10%: đào, dùng cho giá, voucher, nhãn giảm giá và trạng thái đang chọn.
- **Tương phản:** mọi cặp chữ/nền đạt **WCAG 2.2 AA**, đo bằng công thức WCAG và kiểm lại bằng axe-core trên 6 trang chính (0 vi phạm):
  - chữ thường ≥ 4.5:1;
  - chữ lớn và viền ô nhập ≥ 3:1.
- **Quy tắc:**
  - **Không đặt chữ trắng lên nền đào** (chỉ 2.7:1). Trên nền đào dùng chữ `--espresso-900` (7.4:1).
  - Giá dùng `--peach-600` (5.7:1).
  - Icon dùng `components/Icon.tsx` (nét đơn sắc), không dùng emoji màu.
- Ảnh so sánh trước/sau: `docs/mau-truoc-sau.png`.

## Ảnh minh họa

- Ảnh sản phẩm và banner được tải từ **Wikimedia Commons**, chỉ lấy ảnh giấy phép mở (CC0 / Public domain / CC BY / CC BY-SA). Script bỏ qua ảnh có tên thương hiệu trong tên file hoặc mô tả. Chạy bằng: `node scripts/fetch-images.mjs`.
- Ảnh nằm trong `frontend/public/images/`. Nguồn, tác giả và giấy phép ghi ở `frontend/public/images/CREDITS.md`, có link "Nguồn ảnh minh họa" ở footer (ảnh CC BY bắt buộc ghi công).
- **Đây là ảnh minh họa chung, không phải chai thật của từng SKU.** Đăng ảnh không đúng sản phẩm có thể bị coi là mô tả sai hàng hóa. Trước khi bán thật, hãy thay bằng ảnh tự chụp: sửa bảng `product_images` qua trang admin sản phẩm.
- Muốn loại một ảnh: thêm tên file Commons (vd `File:Abc.jpg`) vào `scripts/image-skip.txt`, rồi chạy lại script. Ảnh được ghi đè đúng đường dẫn cũ nên không phải sửa DB.

## Trạng thái đơn

`NEW` (COD vừa đặt, giữ kho) → `CONFIRMED` → `SHIPPING` (trừ kho thật) → `DELIVERED` (COD = PAID).
`NEW`/`CONFIRMED`/`PENDING_PAYMENT` → `CANCELLED` (trả kho). `PENDING_PAYMENT` dành cho thanh toán online ở Sprint 3; job 5 phút tự hủy đơn quá 30 phút.

## Quyết định mặc định (mục 13 chưa chốt, tôi tự chọn – đổi được)

1. **Pháp nhân**: chưa giả định. Chỉ COD nên chưa cần cổng thanh toán/Zalo OA.
2. **Bán chiết**: CÓ – biến thể `DECANT` có SKU/tồn kho riêng. *Chưa* mô hình "1 chai full chiết thành N ống"; hiện nhập kho ống chiết như một SKU độc lập.
3. **Giao hàng**: tự giao, phí đồng giá 30.000đ, miễn phí từ 1.000.000đ (`app.shipping` trong `application.yml`).
4. **Khối lượng**: giả định < 1.000 SKU, < 100 đơn/ngày → Redis/MinIO là tùy chọn (có fallback), chưa cần CDN.
5. **Nội dung**: mô tả demo là câu ngắn tự viết để test, phải thay bằng nội dung thật trước go-live.

## Khác với kịch bản (cố ý)

- **Spring Boot 4.2.0** thay vì 4.1.2: 4.2.0 đã là bản ổn định mới nhất trên Maven Central lúc tạo dự án.
- **Giỏ hàng khách vãng lai vẫn lưu Postgres, không chuyển sang Redis** (có chủ ý, kể cả khi đã có Redis):
  `sp_cleanup_expired_carts` (job ShedLock 3h sáng) dọn theo bảng `carts`; giỏ dùng chung transaction với kiểm tra
  tồn kho/đặt đơn; Redis ở đây cấu hình là bộ nhớ đệm có thể tắt, mất dữ liệu Redis không được làm mất giỏ của khách.
- **Ảnh không chuyển sang WebP**: Thumbnailator/ImageIO không ghi được WebP nếu không thêm thư viện native; ảnh được
  resize 160/600/1200 px, JPEG 0.85 (PNG nếu có nền trong suốt). Ảnh WebP/GIF upload lên được lưu nguyên.

## Chưa làm (các sprint sau)

- Materialized view cho báo cáo lớn
- 2FA admin; token đăng nhập đang lưu ở localStorage (rủi ro XSS), trước go-live nên chuyển refresh token sang cookie HttpOnly
- Chat người bán, nhiều người bán (multi-vendor), ví/xu, mini-game: không làm vì shop chỉ có 1 người bán
- ISR revalidate theo webhook khi admin sửa sản phẩm (hiện revalidate theo thời gian: 5 phút)

## Công nghệ đã tích hợp

| Công nghệ | Dùng để làm gì | Ở đâu / bật thế nào |
|---|---|---|
| Spring Security + OAuth2 Resource Server (JWT) | Đăng nhập, phân quyền ADMIN/STAFF/CUSTOMER; 401/403 trả ProblemDetail | `auth/SecurityConfig` |
| Spring Cache (Caffeine / Redis) | Cache brand, danh mục, nốt hương (1h), chi tiết sản phẩm (30s), dashboard/báo cáo (2 phút); xóa sau commit khi admin sửa | `shared/CacheConfig`, `CACHE_TYPE=caffeine\|redis` |
| Bucket4j (bộ nhớ / Redis) | Giới hạn theo IP: login 10/phút, đăng ký 5/10 phút, đặt đơn 10/phút, tạo thanh toán 10/phút → 429 + `Retry-After` | `shared/RateLimitFilter`, `RATE_LIMIT_BACKEND=memory\|redis` |
| Spring Modulith Event Publication Registry | Outbox: sự kiện đơn hàng/kho lưu bảng `event_publication`, gửi lại sau khi khởi động lại | `@ApplicationModuleListener` ở `reporting`, `inventory`, `integration` |
| ShedLock (JDBC) | Job chỉ chạy trên 1 instance: dọn giỏ, hủy đơn quá hạn thanh toán, làm mới cache dashboard | bảng `shedlock` |
| RestClient / HTTP Interface | VNPay (ký HMAC-SHA512), MoMo, PayOS (HMAC-SHA256), webhook n8n | `payment/*Gateway`, `integration/N8nOrderWebhook`; `PAYMENT_PROVIDER=none` mặc định |
| Apache Kafka (tùy chọn, mặc định tắt) | Sự kiện đơn hàng/kho: outbox → topic `perfume.shop-events` → consumer → n8n; lỗi kéo dài thì vào topic `-dlt` | `integration/Kafka*`, `KAFKA_ENABLED=true`, xem mục "Kafka" |
| Resilience4j | Circuit breaker `payment`, `n8n`, `kafka` + retry `n8n` | `resilience4j.*` trong `application.yml` |
| springdoc-openapi | Swagger UI `/swagger-ui.html`, `/v3/api-docs` | |
| ProblemDetail (RFC 9457) | Mọi lỗi trả `application/problem+json` có `title/status/detail/instance` | `shared/GlobalExceptionHandler` |
| MapStruct | Entity → DTO cho catalog, đơn hàng (lỗi build nếu quên map field) | `catalog/CatalogMapper`, `order/OrderMapper` |
| MinIO (S3) + Thumbnailator | Upload ảnh → 3 cỡ 160/600/1200; lưu MinIO, MinIO tắt thì lưu ổ đĩa | `catalog/S3StorageService`, `STORAGE_TYPE=local\|s3` |
| Apache POI, OpenPDF | Xuất báo cáo doanh thu Excel/PDF (font tiếng Việt) trên dashboard | `reporting/RevenueReportExporter` |
| Actuator, Micrometer, Prometheus, Grafana | `/actuator/prometheus` (localhost, ADMIN hoặc Basic `prometheus`), dashboard Grafana dựng sẵn | `auth/MetricsAccess`, `infra/` |
| OpenTelemetry (Micrometer Tracing) | traceId/spanId trong log; gửi span OTLP khi `OTEL_TRACES_ENABLED=true` | `management.tracing.*` |
| Spring AI MCP server | Trợ lý AI hỏi số liệu shop, chỉ đọc, không kèm thông tin khách; mặc định tắt | `assistant/`, `MCP_ENABLED`, `MCP_API_KEY`, `docs/TRO-LY-AI-MCP.md` |
| Giả lập sự cố + k6 | Tạo lỗi trên hệ thống thật để kiểm tra giám sát (chỉ dev) | mục "Giả lập sự cố", `chaos/`, `loadtest/` |
| JUnit 5, Mockito, Testcontainers, Modulith test, RestAssured | Test tích hợp với Postgres 17/Redis/MinIO thật, kịch bản module, hợp đồng API | `backend/src/test` |

## Kafka (tùy chọn)

Tắt (mặc định): `đặt đơn → event_publication → n8n`. Bật: `đặt đơn → event_publication → Kafka → consumer → n8n`.
Đặt đơn không chờ Kafka trong cả hai trường hợp.

```powershell
docker compose -f docker-compose.infra.yml --profile kafka up -d kafka
```

Đặt `KAFKA_ENABLED=true` trong `.env` rồi chạy lại backend (IntelliJ). Xem bản tin:

```powershell
docker run --rm --network container:perfume-infra-kafka-1 apache/kafka:4.4.0 /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic perfume.shop-events --from-beginning
```

Hoặc xem trên web bằng Kafka UI, http://localhost:8085 (cụm `perfume-shop` → Topics → `perfume.shop-events` → Messages):

```powershell
docker compose -f docker-compose.infra.yml --profile kafka up -d kafka kafka-ui
docker compose -f docker-compose.infra.yml --profile kafka stop kafka-ui   # xem xong thì tắt, đỡ khoảng 300 MB RAM
```

Kafka UI chỉ cho xem (READONLY) và không có đăng nhập, nên chỉ mở trên 127.0.0.1.

**Consumer thứ hai, thống kê bán hàng** (`reporting/SalesStatsConsumer`, group `perfume-sales-stats`) đọc cùng topic và
dựng bảng `order_event_stats`. Xem tại `GET /api/v1/admin/reports/kafka-sales?days=7` (cần đăng nhập ADMIN/STAFF, có trong Swagger).

- Group riêng nên có vị trí đọc riêng: n8n lỗi không làm thống kê chậm theo.
- Mỗi đơn một dòng, sự kiện chỉ điền phần của nó, nên nhận trùng hoặc sai thứ tự không làm sai số.
- Ngày tính theo giờ bản tin vào Kafka. Đơn COD không phát `order.paid` nên cột `paid` chỉ gồm thanh toán online/chuyển khoản.
- Đây là bản dựng để học và đối chiếu, dashboard vẫn đọc bảng `orders`. Đơn đặt trước khi bật Kafka không có ở đây.
- Dựng lại từ đầu: tắt backend, chạy lệnh dưới, bật lại backend (chỉ lấy được bản tin trong 7 ngày gần nhất).

```powershell
docker run --rm --network container:perfume-infra-kafka-1 apache/kafka:4.4.0 /opt/kafka/bin/kafka-consumer-groups.sh --bootstrap-server localhost:9092 --group perfume-sales-stats --topic perfume.shop-events --reset-offsets --to-earliest --execute
```

**Giao hàng giả lập** (`delivery-service/`, ứng dụng riêng, database H2 riêng). Chỉ nhận **đơn thử**: đơn có `#giaothu` trong
"Lời nhắn cho shop" (đổi bằng `SIMULATION_ORDER_TAG`). Đơn thật vẫn giao bằng tay như cũ.

```
đơn thử được xác nhận → perfume.delivery-requests → delivery-service tạo vận đơn
đơn đổi trạng thái    ← perfume.delivery-updates  ← "đang giao" sau 30 giây, "đã giao" sau 1 phút nữa
```

```powershell
mvn -f delivery-service/pom.xml spring-boot:run
```

- "Đã giao" tới trước "đang giao": shop đi bù bước đang giao (bước này trừ kho) rồi mới đã giao; tin tới muộn và tin trùng bị bỏ qua.
- Đơn bị hủy: shop báo hủy vận đơn. Đơn vị giao hàng lỡ báo tiếp thì shop bỏ qua.
- Đơn thử vẫn trừ kho thật, và đơn COD giao xong vẫn tính vào doanh thu.

**Mời đánh giá sau khi giao**: `order.delivered` → lịch trong bảng `review_invites` → tới hạn phát `review.invite` → n8n gửi email cho khách.
Mặc định chỉ mời đơn thử (2 phút sau khi giao). `REVIEW_INVITE_ALL_ORDERS=true` để mời khách thật sau 3 ngày (`REVIEW_INVITE_DELAY`).
Đơn không có email hoặc khách đã đánh giá thì bỏ qua. Cần nạp workflow n8n một lần, xem `n8n/HUONG-DAN.md`.

**Cảnh báo đơn bất thường** (`risk-service/`, ứng dụng riêng, database H2 riêng): đọc `perfume.shop-events` bằng group `risk-service`.
Từ 3 đơn COD cùng số điện thoại trong 10 phút (`RISK_THRESHOLD`, `RISK_WINDOW`) thì gửi cảnh báo vào `perfume.order-alerts`;
shop đọc bằng group `perfume-order-alerts` và hiện ở đầu trang quản trị Đơn hàng.

```powershell
mvn -f risk-service/pom.xml spring-boot:run
```

- Chỉ cảnh báo, không tự hủy hay chặn đơn. Áp dụng cho mọi đơn COD, kể cả đơn thật, vì không đổi gì trên đơn.
- Tính theo giờ đặt đơn, nên tin tới muộn, tới dồn hoặc sai thứ tự không gây báo nhầm hay bỏ sót.
- Không lưu số điện thoại, chỉ lưu mã băm và tự xóa sau 1 ngày. Mã băm của số điện thoại vẫn dò ngược được, nên đừng coi là ẩn danh hoàn toàn.
- Đổi số điện thoại là lách được. Khách thật đặt nhiều đơn liền cũng bị báo, nên hãy gọi xác nhận trước khi hủy.

- Kafka ngừng: sự kiện ở lại `event_publication` (status `FAILED`), được gửi lại sau khoảng 1–2 phút khi Kafka chạy lại.
- n8n ngừng: consumer thử lại giãn dần tối đa khoảng 10 phút, sau đó bản tin vào `perfume.shop-events-dlt`. Chưa có nút gửi lại từ topic này.
- Giao "ít nhất một lần": hiếm khi thông báo bị trùng; khi phải gửi lại thì thứ tự sự kiện của một đơn có thể đảo.
- Bản tin có tên và SĐT khách, broker không mật khẩu: chỉ mở trên 127.0.0.1, giữ 7 ngày.
- Chưa nối được từ minikube. Container cùng mạng `perfume-infra_default` dùng `kafka:29092` (`docker-compose.app.yml` chưa thử). `scripts\k8s.cmd up` chép `.env` vào cụm, nên đặt lại `KAFKA_ENABLED=false` trước khi chạy lệnh đó, nếu không pod sẽ không gửi được thông báo.

## Hạ tầng Docker (Redis, MinIO, Prometheus, Grafana)

`docker-compose.infra.yml` dựng các dịch vụ phụ trợ dùng image chính thức, **mọi cổng chỉ mở trên 127.0.0.1**.
Postgres và backend vẫn chạy như cũ (cài trên Windows / IntelliJ).

```powershell
powershell -ExecutionPolicy Bypass -File scripts\gen-env.ps1   # tạo .env, mật khẩu ngẫu nhiên (không ghi đè .env có sẵn)
docker compose -f docker-compose.infra.yml up -d
```

| Dịch vụ | Địa chỉ | Ghi chú |
|---|---|---|
| Redis 7 | `localhost:6379` | mật khẩu `REDIS_PASSWORD` |
| MinIO | API `localhost:9000`, console http://localhost:9001 | `MINIO_ROOT_USER` / `MINIO_ROOT_PASSWORD`; bucket `perfume-images` do backend tự tạo (đọc công khai chỉ GetObject) |
| Prometheus | http://localhost:9090 | đọc `host.docker.internal:8080` và `:8081` `/actuator/prometheus` bằng Basic `prometheus:METRICS_PASSWORD` |
| Grafana | http://localhost:3002 | `GRAFANA_ADMIN_USER` / `GRAFANA_ADMIN_PASSWORD`; datasource Prometheus + dashboard **Perfume API** dựng sẵn |
| n8n | http://localhost:5678 | lần đầu tự tạo tài khoản owner; 3 workflow mẫu (thông báo đơn hàng/sắp hết hàng, tóm tắt doanh thu 21:00 qua Telegram + Gmail) trong `n8n/workflows/`, nạp bằng `scripts\n8n-import.ps1`, cài đặt xem `n8n/HUONG-DAN.md` |

Backend profile `dev` tự đọc `../.env` (biến môi trường của IntelliJ/terminal vẫn ưu tiên), nên khi `.env` có
`CACHE_TYPE=redis`, `RATE_LIMIT_BACKEND=redis`, `STORAGE_TYPE=s3` thì backend dùng Redis/MinIO.

**Tắt container thì app vẫn chạy:**
- Redis tắt: cache lỗi chỉ ghi log và đọc thẳng DB (timeout 500 ms); rate limit tạm dùng bucket trong bộ nhớ, thử lại Redis sau 30 giây.
  Health Redis không tính vào `/actuator/health` (`REDIS_HEALTH_ENABLED=true` để bật).
- MinIO tắt: ảnh upload được lưu tạm vào `uploads/` (URL `/uploads/...`).
- Ảnh cũ trên ổ đĩa (`/uploads/...`) vẫn đọc được bình thường; ảnh mới trên MinIO có URL `/media/...`,
  frontend (Vite dev / nginx) chuyển tiếp sang `MEDIA_URL` (mặc định `http://localhost:9000/perfume-images`).
- Không đặt các biến trên thì backend chạy y như trước (Caffeine, bộ nhớ, ổ đĩa), không cần Docker.

Lưu ý:
- **Image MinIO**: dùng `cgr.dev/chainguard/minio` vì MinIO đã ngừng phát hành image `minio/minio` công khai trên Docker Hub/Quay.
- **Rate limit sau proxy**: IP lấy từ `X-Forwarded-For` chỉ khi request đến từ proxy tin cậy (`app.rate-limit.trusted-proxies`,
  mặc định 127.0.0.1). Khi deploy sau Nginx/Cloudflare phải thêm IP proxy vào danh sách, nếu không mọi khách dùng chung 1 bucket.
- **Dung lượng Docker**: ổ đĩa ảo của Docker Desktop đặt ở `D:\DockerDesktopWSL` (Settings → Resources → Disk image location).
- Test: `InfraContainersIntegrationTest` tự dựng Redis + MinIO bằng Testcontainers (bỏ qua nếu máy không có Docker).

## Giả lập sự cố (chỉ môi trường dev)

Tạo lỗi **trên chính hệ thống đang chạy** (API thật, web 3000, DB `perfume`, Redis, MinIO) để xem dashboard Grafana
phản ứng thế nào. Không có app/endpoint demo riêng: lưu lượng là các lượt gọi API và mở trang web thật, lỗi được chèn
vào đúng các API thật hoặc gây ra bằng chức năng thật.

> **Không bao giờ bật ở production.** Mọi thứ chỉ tồn tại khi backend chạy profile `chaos`; backend từ chối khởi
> động nếu có cả `chaos` và `prod`. API điều khiển `/api/v1/admin/chaos/**` chỉ cho ADMIN gọi từ localhost.

**Chuẩn bị**
1. `docker compose -f docker-compose.infra.yml --profile chaos up -d` (thêm `payment-stub`: nginx giả máy chủ PayOS).
2. Chạy backend bằng cấu hình IntelliJ **PerfumeApi (dev, chaos)** (`.run/PerfumeApi_dev_chaos.run.xml`):
   `SPRING_PROFILES_ACTIVE=dev,chaos`, `PAYMENT_PROVIDER=payos`, `PAYOS_ENDPOINT=http://localhost:9099` và khóa PayOS giả
   (`loadtest-stub`, không phải khóa thật). Adapter PayOS và circuit breaker `payment` là code thật.
3. Web 3000 đang chạy (`npm run dev`).

**Chạy cả kịch bản (khoảng 13 phút):** `scripts\chaos-demo.cmd` (thêm `-Scale 0.5` để nhanh gấp đôi). Script chạy k6
(`grafana/k6` trong Docker, `loadtest/traffic.js`) rồi lần lượt bật từng sự cố, cuối cùng reset và dọn dữ liệu thử.
Hoặc bật/tắt từng sự cố trong trang admin **Hệ thống (dev) → Giả lập sự cố** (`/admin/gia-lap-su-co`, chỉ hiện khi bật profile chaos).

| # | Sự cố | Cách tạo (trên hệ thống thật) | Xem ô Grafana |
|---|---|---|---|
| — | Lưu lượng nền | k6: xem/tìm/chi tiết sản phẩm, mở trang web 3000, báo giá, đặt đơn COD + bấm thanh toán online | Request/giây theo endpoint |
| — | 4xx | k6: sản phẩm không tồn tại (404), đăng ký sai dữ liệu (400), không token / token hết hạn (401), đơn hết hàng (409) | Lỗi theo mã trạng thái, Tỉ lệ 4xx |
| — | 429 | k6 dò mật khẩu `/auth/login` từ 1 IP, Bucket4j trên Redis chặn sau 10 lần/phút | Tỉ lệ 4xx, 429, 5xx |
| 2 | Độ trễ | chèn 800–3000 ms vào `/api/v1/products/**`, `/api/v1/orders/quote` | Độ trễ p95 theo endpoint, p95 toàn API |
| 3 | Lỗi 5xx | 30% request `/api/v1/products`, `/api/v1/orders` trả 500 | Tỉ lệ lỗi 5xx |
| 4 | GC / heap | admin xuất báo cáo Excel/PDF khoảng ~1 năm, 6 lần/giây (POI, OpenPDF, `fn_revenue_by_day`) | GC: thời gian dọn rác, Bộ nhớ heap, Kết nối DB |
| 5 | Rò rỉ bộ nhớ | giữ thêm 60 MB mỗi 10 giây, trần 60% heap, rồi giải phóng | Bộ nhớ heap: đang dùng vs tối đa |
| 6 | Luồng | 300 luồng bị treo 60 giây | Luồng JVM |
| 7 | Hết kết nối DB | giữ toàn bộ pool Hikari của app bằng `pg_sleep` 45 giây; web và API thật treo, quá 30 giây thì lỗi | Kết nối DB: đang chờ / timeout |
| 8 | Cổng thanh toán | stub PayOS trả 500, rồi dừng hẳn, rồi hồi phục, trong khi khách vẫn bấm thanh toán | Circuit breaker: CLOSED → OPEN → HALF_OPEN → CLOSED |

**Dữ liệu thử:** đơn do k6 tạo có tên khách `LOADTEST k6 …` **và** ghi chú `LOADTEST`. Cuối kịch bản (hoặc nút
"Dọn đơn LOADTEST") các đơn này được hủy qua `OrderService` (trả kho đã giữ) rồi xóa hẳn; đơn thật không bị đụng.
Ô **Sự cố giả lập đang bật** trên Grafana cho biết sự cố nào đang chạy để đối chiếu với các biểu đồ.

Kết quả một lần chạy thật (05/12/2026, dữ liệu Prometheus mà Grafana hiển thị): `docs/chaos-1-luu-luong-loi.png`,
`docs/chaos-2-do-tre.png`, `docs/chaos-3-jvm.png`, `docs/chaos-4-database.png`, `docs/chaos-5-thanh-toan.png`.

**Phân tích sâu từng lỗi:** [docs/BAO-CAO-SU-CO.md](docs/BAO-CAO-SU-CO.md) — mỗi sự cố theo 4 bước Phát hiện → Khoanh
vùng → Nguyên nhân gốc → Khắc phục, kèm PromQL, thread dump, `pg_stat_activity`, histogram heap và đường giữ tham chiếu.

### Log, trace và cảnh báo trong Grafana (dev)

`docker-compose.infra.yml` có thêm **Loki** (log), **Alloy** (đọc `backend/logs/*.json` đẩy vào Loki) và **Tempo**
(trace, OTLP cổng 4318). Profile `dev` của backend tự ghi log JSON có `traceId`; trace cần `OTEL_TRACES_ENABLED=true`
(cấu hình IntelliJ dev đã có, lấy mẫu 100%). Grafana đã nối sẵn: dòng log → trace (Tempo) → log của span; chấm exemplar
trên biểu đồ p95 → trace. 6 cảnh báo (backend down, 5xx > 5%, p95 > 1 s, chờ kết nối DB, circuit breaker mở, heap > 85%)
ở **Alerting → Alert rules**, chỉ hiển thị trong Grafana, không gửi ra ngoài. Không chạy Loki/Tempo thì backend vẫn chạy
bình thường, chỉ các ô log/trace trống.

## Chạy song song trên cổng khác (8081 / 3001)

Cách này để chạy một bản thứ hai mà không đụng bản ở 8080/3000:
1. Trong IntelliJ, chạy cấu hình **"PerfumeApi (dev, 8081)"**. Cấu hình này giống "PerfumeApi (dev)" nhưng đặt `SERVER_PORT=8081` và `CORS_ORIGINS=http://localhost:3001`.
2. Chạy cấu hình **"PerfumeWeb (3001)"**, hoặc chạy trực tiếp `scripts\web-3001.cmd`. Script đặt `API_URL=http://localhost:8081` rồi chạy `vite --port 3001`.
3. Mở http://localhost:3001. Swagger ở http://localhost:8081/swagger-ui.html.

Hai bản dùng chung database `perfume`.

## Chạy bằng IntelliJ IDEA

1. File → Open → chọn **thư mục `perfume-shop`** (để IntelliJ đọc cấu hình chạy trong `.run/`), rồi chuột phải `backend/pom.xml` → **Add as Maven Project**.
2. File → Project Structure → SDK = **JDK 21**.
3. Cần PostgreSQL ở `localhost:5432` (user/pass/db = `shop`/`shop`/`perfume`): `docker compose -f docker-compose.db.yml up -d`, hoặc tự cài PostgreSQL.
4. Chọn cấu hình chạy **PerfumeApi (dev)** (trong thư mục `.run/`) → Run. Mở http://localhost:8080/swagger-ui.html, đăng nhập `admin@shop.local` / `admin-password-123`.
5. Frontend: mở Terminal trong IntelliJ → `cd frontend` → `npm install` → `npm run dev` → http://localhost:3000.

## Stored procedures / functions (PostgreSQL)

Migration `backend/src/main/resources/db/migration/V3__db_functions.sql` tạo các function/procedure/trigger dưới đây (plpgsql, `CREATE OR REPLACE`). Backend gọi bằng `JdbcClient`, API HTTP giữ nguyên.

> **Trước đây đã nguyên tử sẵn:** giữ/trả/xuất kho, suất flash sale và lượt coupon vốn đã là `UPDATE ... WHERE còn đủ` (khóa dòng của PostgreSQL), coupon có thêm `pg_advisory_xact_lock` theo (mã, SĐT). V3 chuyển nguyên các câu đó vào function, không thay đổi hành vi, và thêm mã lỗi rõ ràng.

Mã lỗi riêng (`RAISE EXCEPTION ... USING ERRCODE`), được `shared/DbErrors` chuyển thành lỗi HTTP:

| SQLSTATE | Ý nghĩa | HTTP |
|---|---|---|
| `PS001` | Không đủ hàng | 409 (`urn:problem:out-of-stock`, kèm `sku`) |
| `PS002` | Mã giảm giá không dùng được (thông điệp tiếng Việt từ DB) | 422 |
| `PS003` | Sai lệch dữ liệu kho (không được xảy ra) | 500 |

| Function / procedure | Tham số → kết quả | Gọi ở backend |
|---|---|---|
| `reserve_stock` | `(variant_id, qty)` → void; thiếu hàng ném `PS001` | `inventory/InventoryService.reserve` (khi đặt đơn) |
| `release_stock` | `(variant_id, qty)` → void | `InventoryService.release` (khi hủy đơn chưa giao) |
| `commit_sale` | `(variant_id, qty, ref, by)` → `(sku, stock_qty, low_stock_threshold)`; ghi `inventory_movements` SALE | `InventoryService.commitSale` (khi chuyển Đang giao) |
| `claim_flash_sale_quota` | `(item_id, qty)` → boolean (false = hết suất/hết giờ, bán giá thường) | `promotion/PromotionService.claimFlash` |
| `release_flash_sale_quota` | `(item_id, qty)` → void | `PromotionService.releaseFlash` |
| `check_coupon` | `(code, phone, subtotal)` → `(coupon_id, code, description, discount, error_message)`; **không** ném lỗi | `PromotionService.preview` (báo giá) |
| `claim_coupon` | `(code, phone, subtotal)` → `(coupon_id, code, description, discount)`; khóa + tăng `used_count`, lỗi `PS002` | `PromotionService.redeem` (đặt đơn) |
| `release_coupon` | `(order_id)` → số lượt trả lại | `PromotionService.releaseCoupon` (hủy đơn) |
| `normalize_phone` | `(text)` → SĐT dạng 0xxxxxxxxx | dùng trong các function coupon |
| `fn_revenue_by_day` | `(from date, to date)` → `(day, revenue, orders, gross_profit)`, bỏ đơn CANCELLED, ngày theo giờ VN | `reporting/DashboardService` — `GET /api/v1/admin/reports/revenue?from&to`, `/reports/daily`, `/dashboard/summary` |
| `fn_top_products` | `(from, to, limit)` → `(product_name, sku, qty, revenue)` | `GET /api/v1/admin/reports/top-products` |
| `fn_low_stock` | `(threshold int, NULL = ngưỡng riêng từng biến thể)` → `(sku, product_name, volume_ml, stock_qty, reserved_qty, threshold)` | `GET /api/v1/admin/reports/low-stock`, `GET /api/v1/admin/inventory/low-stock` |
| **PROCEDURE** `sp_cleanup_expired_carts` | `CALL sp_cleanup_expired_carts(days, batch, INOUT deleted)` — xóa giỏ khách vãng lai không đụng tới quá N ngày, **COMMIT sau mỗi lô** | `order/CartCleanupJob` (3h sáng mỗi ngày) và `POST /api/v1/admin/maintenance/cleanup-carts?days=30` (ADMIN). Gọi ngoài transaction vì procedure tự COMMIT |
| Trigger `set_updated_at` | `BEFORE UPDATE` trên mọi bảng có cột `updated_at` (brands, products, carts, orders) | tự động |

Trang `/admin` (Tổng quan) dùng các function báo cáo: biểu đồ + bảng doanh thu 7/14/30 ngày kèm lãi gộp, bảng bán chạy, bảng hàng sắp hết (ảnh: `docs/admin-dashboard-reports.png`).

Thử bằng psql (dùng role của ứng dụng, không cần tài khoản postgres):

```powershell
$env:PGPASSWORD = "shop"
psql -h localhost -U shop -d perfume -c "\df reserve_stock|release_*|claim_*|check_coupon|commit_sale|fn_*|sp_*"
psql -h localhost -U shop -d perfume -c "SELECT * FROM fn_revenue_by_day(current_date - 6, current_date)"
psql -h localhost -U shop -d perfume -c "SELECT * FROM fn_top_products(current_date - 29, current_date, 5)"
psql -h localhost -U shop -d perfume -c "SELECT * FROM fn_low_stock(NULL)"
psql -h localhost -U shop -d perfume -c "SELECT * FROM check_coupon('CHAO10', '0901234567', 600000)"
psql -h localhost -U shop -d perfume -c "CALL sp_cleanup_expired_carts(30, 500, 0)"
# Giữ/trả kho trong 1 transaction rồi ROLLBACK để không đổi dữ liệu:
psql -h localhost -U shop -d perfume -c "BEGIN; SELECT reserve_stock(1, 1); SELECT reserved_qty FROM product_variants WHERE id = 1; ROLLBACK;"
```

Kiểm thử: `backend/src/test/java/vn/shop/perfume/DbFunctionsIntegrationTest.java` — giữ kho đủ/thiếu hàng, 12 luồng đồng thời tranh 3 sản phẩm (đúng 3 thành công, không bán vượt), flash sale claim/release/hết giờ, coupon check/claim/hết lượt/release, báo cáo bỏ đơn hủy, procedure dọn giỏ theo lô, trigger `updated_at`.
