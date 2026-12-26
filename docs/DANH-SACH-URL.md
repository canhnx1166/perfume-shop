# Danh sách URL, cổng và công cụ của perfume-shop

Cập nhật: 06/12/2026. Lấy từ `docker-compose*.yml`, `backend/src/main/resources/application.yml`, `.env.example`, `.run/*.xml`, `frontend/next.config.ts`, `infra/prometheus/prometheus.yml`.

Không ghi mật khẩu thật ở đây. Mật khẩu nằm trong `.env` (sinh bằng `scripts/gen-env.ps1`, không commit).

## 1. Ứng dụng

| Thành phần | URL | Cổng | Tài khoản / cấu hình | Mục đích |
|---|---|---|---|---|
| Web cửa hàng (React + Vite) | http://localhost:3000 | 3000 | — | Trang bán hàng: `/nuoc-hoa`, `/tim-kiem`, `/gio-hang`, `/thanh-toan`, `/don-hang`, `/tai-khoan`, `/dang-nhap`, `/dang-ky` |
| Trang quản trị | http://localhost:3000/admin | 3000 | `ADMIN_EMAIL` (mặc định `admin@shop.local`) / `ADMIN_PASSWORD` trong `.env` hoặc run config IntelliJ | Quản lý sản phẩm, đơn hàng, kho, danh mục, thương hiệu, khuyến mãi, banner, đánh giá, giả lập sự cố |
| Web bản thứ hai | http://localhost:3001 | 3001 | `scripts/web-3001.cmd` (run config "PerfumeWeb (3001)") | Chạy song song, gọi backend 8081 |
| Backend API (Spring Boot) | http://localhost:8080/api/v1 | 8080 | JWT: `JWT_SECRET` | REST API. Trình duyệt gọi qua web (`/api/v1/*` được Vite dev / nginx chuyển tiếp), không cần CORS |
| Swagger UI | http://localhost:8080/swagger-ui.html | 8080 | — | Tài liệu và thử API (springdoc) |
| OpenAPI JSON | http://localhost:8080/v3/api-docs | 8080 | — | Đặc tả API dạng máy đọc |
| Health check | http://localhost:8080/actuator/health | 8080 | — | Liveness/readiness (`/actuator/health/liveness`, `/readiness`) |
| Metrics Prometheus | http://localhost:8080/actuator/prometheus | 8080 | Basic `prometheus` / `METRICS_PASSWORD` (localhost được miễn) | Prometheus thu số đo |
| Backend bản thứ hai | http://localhost:8081 (Swagger: `/swagger-ui.html`) | 8081 | Run config "PerfumeApi (dev, 8081)" | Thử tải / cân bằng tải, CORS cho 3001 |
| Ảnh upload (ổ đĩa) | http://localhost:3000/uploads/... | — | `STORAGE_TYPE=local`, `UPLOAD_DIR` | Ảnh sản phẩm khi không dùng MinIO |
| Ảnh qua MinIO | http://localhost:3000/media/... → http://localhost:9000/perfume-images | — | `STORAGE_TYPE=s3`, `MEDIA_URL` | Vite dev / nginx chuyển tiếp sang bucket |

## 2. Dữ liệu và hạ tầng (`docker-compose.infra.yml`, chỉ mở trên 127.0.0.1)

| Công cụ | URL / địa chỉ | Cổng | Tài khoản / cấu hình | Mục đích |
|---|---|---|---|---|
| PostgreSQL 17 | `jdbc:postgresql://localhost:5432/perfume` | 5432 | user `shop`; mật khẩu `DB_PASSWORD` (run config dev và `docker-compose.db.yml` dùng `shop`) | CSDL chính, migration Flyway |
| Redis 7 | `localhost:6379` | 6379 | không có user; `REDIS_PASSWORD` | Cache (`CACHE_TYPE=redis`), rate limit (`RATE_LIMIT_BACKEND=redis`) |
| MinIO API (S3) | http://localhost:9000 | 9000 | `MINIO_ROOT_USER` (mặc định `perfume-admin`) / `MINIO_ROOT_PASSWORD` | Lưu ảnh sản phẩm, bucket `perfume-images` (backend tự tạo) |
| MinIO Console | http://localhost:9001 | 9001 | như trên | Giao diện xem bucket, file |
| n8n | http://localhost:5678 | 5678 | Tài khoản owner tạo lần đầu mở; `N8N_WEBHOOK_SECRET` | Tự động hóa: nhận sự kiện đơn hàng, gửi Telegram/Gmail |
| Kafka UI (tùy chọn) | http://localhost:8085 | 8085 | Không đăng nhập, chỉ xem | Xem topic, sự kiện đơn hàng, consumer group |
| Webhook n8n | http://localhost:5678/webhook/perfume-orders | 5678 | header `X-Webhook-Secret` = `N8N_WEBHOOK_SECRET` | Backend gửi `order.placed/paid/cancelled` |
| Payment stub (chaos) | http://localhost:9099 | 9099 | profile `chaos`, `scripts/chaos-demo.ps1` | Giả lập cổng PayOS lỗi để thử circuit breaker |

## 3. Giám sát (observability)

| Công cụ | URL | Cổng | Tài khoản / cấu hình | Mục đích |
|---|---|---|---|---|
| Grafana | http://localhost:3002 | 3002 | `GRAFANA_ADMIN_USER` (mặc định `admin`) / `GRAFANA_ADMIN_PASSWORD` | Dashboard tổng hợp metrics, log, trace |
| Dashboard perfume-api | http://localhost:3002/d/perfume-api | 3002 | như trên | Dashboard dựng sẵn cho backend |
| Prometheus | http://localhost:9090 | 9090 | — | Thu và truy vấn metrics (giữ 15 ngày), có exemplar để mở trace |
| Loki | http://localhost:3100 | 3100 | — (dùng qua Grafana) | Lưu log JSON của backend |
| Grafana Alloy | không mở cổng | — | `infra/alloy/config.alloy` | Đọc `backend/logs/*.json` đẩy vào Loki |
| Tempo | http://localhost:3200 | 3200 | — (dùng qua Grafana) | Lưu trace phân tán |
| OTLP (Tempo) | http://localhost:4318/v1/traces | 4318 | backend bật `OTEL_TRACES_ENABLED=true` | Backend gửi span |

## 4. Dịch vụ bên ngoài (sandbox, mặc định tắt)

| Dịch vụ | URL mặc định | Bật bằng |
|---|---|---|
| VNPay sandbox | https://sandbox.vnpayment.vn/paymentv2/vpcpay.html | `PAYMENT_PROVIDER=vnpay`, `VNPAY_*` |
| MoMo test | https://test-payment.momo.vn (IPN: http://localhost:8080/api/v1/payments/momo/ipn) | `PAYMENT_PROVIDER=momo`, `MOMO_*` |
| PayOS | https://api-merchant.payos.vn | `PAYMENT_PROVIDER=payos`, `PAYOS_*` |
| Trang kết quả thanh toán | http://localhost:3000/thanh-toan/ket-qua | `PAYMENT_RETURN_URL` |

## 5. Cách chạy

```powershell
docker compose -f docker-compose.infra.yml up -d          # Redis, MinIO, Prometheus, Grafana, Loki, Alloy, Tempo, n8n
docker compose -f docker-compose.db.yml up -d             # chỉ Postgres (nếu không có Postgres cài trên máy)
docker compose up -d --build                              # cả bộ postgres + api + web trong Docker
```

Backend chạy trong IntelliJ bằng run config "PerfumeApi (dev)"; frontend bằng `npm run dev` trong `frontend/`.
