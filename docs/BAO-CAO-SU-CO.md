# Báo cáo phân tích sự cố (dữ liệu giả lập)

> **Đây là sự cố giả lập** trên máy phát triển, tạo bằng `scripts\chaos-demo.cmd` (profile `chaos`) lúc
> **05/12/2026 21:57–22:10**, backend `api-8080`. Tải do k6 tạo trên API/web thật (≈20 request/giây), đơn thử có tên
> `LOADTEST` và đã được dọn (168 đơn hủy + xóa). Không có đơn/khách thật nào bị ảnh hưởng. Mục 6 là lượt chạy lại sau
> khi sửa 4 lỗi thật mà giả lập phát hiện.

## Mục lục

1. [Tổng quan](#1-tổng-quan)
2. [Kiến trúc giám sát](#2-kiến-trúc-giám-sát)
3. [Môi trường và cách tái hiện](#3-môi-trường-và-cách-tái-hiện)
4. [Dòng thời gian lượt chạy](#4-dòng-thời-gian-lượt-chạy)
5. [Phân tích từng sự cố](#5-phân-tích-từng-sự-cố)
   5.1 Độ trễ · 5.2 Lỗi 5xx · 5.3 4xx và 429 · 5.4 JVM (GC, rò rỉ bộ nhớ, luồng) · 5.5 Hết kết nối DB · 5.6 Cổng thanh toán
6. [Sau khi sửa: so sánh trước/sau](#6-sau-khi-sửa-so-sánh-trướcsau)
7. [Cảnh báo](#7-cảnh-báo)
8. [Runbook: xử lý khi nhận cảnh báo](#8-runbook-xử-lý-khi-nhận-cảnh-báo)
9. [Cách đào sâu trong Grafana](#9-cách-đào-sâu-trong-grafana-httplocalhost3002)
10. [Giới hạn và lưu ý](#10-giới-hạn-và-lưu-ý)
- [Phụ lục A: lệnh chẩn đoán](#phụ-lục-a-lệnh-chẩn-đoán)
- [Phụ lục B: tệp bằng chứng](#phụ-lục-b-tệp-bằng-chứng)

## 1. Tổng quan

Mục đích: tập phát hiện và xử lý sự cố trên **chính hệ thống shop** (API Spring Boot, web Next.js, PostgreSQL `perfume`,
Redis, MinIO, adapter PayOS), không phải ứng dụng demo riêng. Sáu nhóm tín hiệu được theo dõi:

| Nhóm | Câu hỏi trả lời | Tín hiệu chính |
|---|---|---|
| Lưu lượng | API nào nhận bao nhiêu request/giây | `http_server_requests_seconds_count` theo `uri` |
| Độ trễ | API nào chậm (p95: 95% request nhanh hơn mức này) | `http_server_requests_seconds_bucket` |
| Lỗi | Tỉ lệ 5xx, 4xx, 429 rate limit | nhãn `status` |
| JVM | Heap, GC, số luồng (phát hiện rò rỉ) | `jvm_memory_*`, `jvm_gc_pause_*`, `jvm_threads_*` |
| Database | Kết nối đang dùng / phải chờ | `hikaricp_connections_*` |
| Cổng thanh toán | Circuit breaker đóng hay mở | `resilience4j_circuitbreaker_*` |

Mỗi sự cố được phân tích theo 4 bước **Phát hiện → Khoanh vùng → Nguyên nhân gốc → Khắc phục**.

## 2. Kiến trúc giám sát

```mermaid
flowchart LR
  subgraph May["Máy dev"]
    K6["k6 (Docker)<br/>tải trên API + web"] --> WEB["Web Next.js :3000"]
    K6 --> API["Backend Spring Boot :8080<br/>(profile dev, chaos)"]
    WEB --> API
    API --> PG[("PostgreSQL perfume<br/>pool Hikari 10")]
    API --> REDIS[("Redis<br/>cache, rate limit")]
    API -- "PayOS adapter<br/>+ circuit breaker" --> STUB["payment-stub (nginx)<br/>ok / 500 / dừng"]
    API -- "/actuator/prometheus<br/>(metric + exemplar)" --> PROM["Prometheus :9090"]
    API -- "log JSON<br/>backend/logs/*.json" --> ALLOY["Alloy"] --> LOKI["Loki :3100"]
    API -- "trace OTLP :4318" --> TEMPO["Tempo :3200"]
    PROM --> GRAF["Grafana :3002<br/>dashboard + 6 cảnh báo"]
    LOKI --> GRAF
    TEMPO --> GRAF
  end
```

(Bản ảnh của sơ đồ: [diag/kien-truc-giam-sat.svg](diag/kien-truc-giam-sat.svg).)

- **Metric** (Micrometer → Prometheus, 15 giây/lần): số liệu để *phát hiện* (biểu đồ, cảnh báo).
- **Log** (Logback JSON có `traceId` → Alloy → Loki): *khoanh vùng*, đọc stack trace.
- **Trace** (Micrometer Tracing + OpenTelemetry → Tempo): *nguyên nhân*, request chậm ở bước nào. Grafana nối ba nguồn:
  chấm exemplar trên biểu đồ p95 → trace; dòng log → trace (qua `traceId`); span → log của span đó.

## 3. Môi trường và cách tái hiện

| Thành phần | Giá trị |
|---|---|
| Backend | Spring Boot 4.2, Java 21 (G1, `-XX:MaxHeapSize` ≈ 4 GB, region 2 MB), virtual threads bật |
| DB | PostgreSQL 17 cài trên máy, DB `perfume`, pool Hikari tối đa 10 |
| Rate limit | Bucket4j trên Redis: login 10/phút/IP, đặt đơn 10/phút, thanh toán 10/phút |
| Circuit breaker `payment` | cửa sổ 10 lần gọi, tối thiểu 5, ngưỡng lỗi 50%, mở 30 giây |
| Giám sát | Prometheus, Grafana, Loki, Alloy, Tempo trong `docker-compose.infra.yml` (chỉ 127.0.0.1) |

Tái hiện:

```powershell
docker compose -f docker-compose.infra.yml --profile chaos up -d   # hạ tầng + payment-stub
# IntelliJ: chạy cấu hình "PerfumeApi (dev, chaos)" (SPRING_PROFILES_ACTIVE=dev,chaos, PAYOS_ENDPOINT=http://localhost:9099)
# web: npm run dev trong frontend (cổng 3000)
scripts\chaos-demo.cmd            # ~13 phút; -Scale 0.5 để ~7 phút
```

Script tự reset sự cố, trả stub thanh toán về bình thường và dọn đơn `LOADTEST` ở cuối (kể cả khi bấm Ctrl+C). Nếu máy
ngủ giữa chừng hoặc đóng cửa sổ script, gọi `POST /api/v1/admin/chaos/reset` và `POST /api/v1/admin/chaos/cleanup-loadtest`
(hoặc nút trên trang `/admin/gia-lap-su-co`).

## 4. Dòng thời gian lượt chạy

| Giai đoạn | Giờ | Sự cố | Ảnh |
|---|---|---|---|
| 1 | 21:57:28 | Bình thường (mốc so sánh), 4xx và 429 nền | [su-co-1-luu-luong-loi.png](diag/su-co-1-luu-luong-loi.png) |
| 2 | 21:58:58 | Độ trễ 800–3000 ms | [su-co-2-do-tre.png](diag/su-co-2-do-tre.png) |
| 3 | 22:00:29 | 30% lỗi 500 | [su-co-1-luu-luong-loi.png](diag/su-co-1-luu-luong-loi.png) |
| 4 | 22:01:44 | Xuất báo cáo Excel/PDF 6 lần/giây | [su-co-3-jvm.png](diag/su-co-3-jvm.png) |
| 5 | 22:02:59 | Rò rỉ bộ nhớ 60 MB / 10 giây | [su-co-3-jvm.png](diag/su-co-3-jvm.png) |
| 6 | 22:04:39 | 300 luồng treo | [su-co-3-jvm.png](diag/su-co-3-jvm.png) |
| 7 | 22:05:49 | Hết kết nối DB (pool Hikari) 45 giây | [su-co-4-database.png](diag/su-co-4-database.png) |
| 8 | 22:06:49 | Cổng PayOS lỗi 500 → mất kết nối → hồi phục | [su-co-5-thanh-toan.png](diag/su-co-5-thanh-toan.png) |

## 5. Phân tích từng sự cố

### 5.1. Độ trễ cao (p95)

**Phát hiện.** Ô *Độ trễ p95 theo endpoint* và *p95 toàn API*. Cảnh báo `Độ trễ p95 > 1 giây` (2 phút).

| PromQL | Trước (21:58:20) | Trong (22:00:20) | Sau (22:01:40) |
|---|---|---|---|
| `histogram_quantile(0.95, sum by (le) (rate(http_server_requests_seconds_bucket{uri="/api/v1/products/{slug}"}[1m])))` | 0,014 s | **3,05 s** | 0,008 s |
| cùng biểu thức, `uri="/api/v1/orders/quote"` | 0,035 s | **2,95 s** | – |

**Khoanh vùng.** Chỉ `/api/v1/products/**` và `/api/v1/orders/quote` chậm; `/brands`, `/categories` vẫn nhanh → không
phải DB/JVM chung mà là đường xử lý riêng của 2 nhóm API. Bước tiếp theo (từ nay đã có trace): bấm một điểm
**exemplar** (chấm nhỏ trên ô p95) → mở trace trong Tempo; nếu span controller dài 0,8–3 giây mà span SQL bên trong chỉ
vài ms thì thời gian mất ở code/khóa/dịch vụ ngoài chứ không phải DB. (Lượt chạy này trace chưa bật nên chưa có ảnh trace.)

**Nguyên nhân gốc (giả lập).** `ChaosConfig` chèn `Thread.sleep` 800–3000 ms vào interceptor của các URI đó. Ngoài
đời, mẫu "controller chậm, SQL nhanh" thường do gọi dịch vụ ngoài đồng bộ, khóa (`synchronized`), hoặc chờ pool.

**Khắc phục.** Ngắn hạn: tìm span chậm trong trace, tắt nguồn chậm. Dài hạn: timeout cho mọi lời gọi ra ngoài (đã có
cho cổng thanh toán), cache dữ liệu đọc nhiều (catalog đã dùng Spring Cache), theo dõi p95 theo từng endpoint.

![Độ trễ p95 theo API](diag/su-co-2-do-tre.png)

### 5.2. Lỗi 5xx

**Phát hiện.** Ô *Tỉ lệ 4xx, 429, 5xx* và *Lỗi theo mã trạng thái*. Cảnh báo `Tỉ lệ lỗi 5xx > 5% (5 phút)`.

| PromQL | Trước | Trong (22:01:30) | Sau (22:02:50) |
|---|---|---|---|
| `sum(rate(..._count{status=~"5.."}[1m])) / sum(rate(..._count[1m]))` | 0% | **15,1%** | 0% |
| `sum by (uri,status) (rate(..._count{status=~"5.."}[1m]))` | – | `/products` 500: 2,8/s; `/orders` 500: 0,13/s | – |

**Khoanh vùng.** Lỗi chỉ ở 2 URI, đều mã 500, các API khác 200. Trong Loki (ô *Log WARN / ERROR*), lọc
`{job="perfume-api", level="ERROR"}` để xem stack trace kèm `traceId`.

**Nguyên nhân gốc (giả lập).** Interceptor ném `ResponseStatusException(500, "Lỗi giả lập (chaos)")` cho 30% request.

**Khắc phục.** Ngắn hạn: rollback/tắt tính năng gây lỗi. Dài hạn: cảnh báo theo tỉ lệ (không theo số lượng), SLO
(vd 99,5% request không 5xx), phân biệt 502/503 (phụ thuộc bên ngoài) với 500 (lỗi code).

> **Phát hiện phụ (lỗi thật trong code, đã sửa — xem mục 6):** khi hết kết nối DB (mục 5.5), API trả **500** chứ không phải **503**
> (`CannotCreateTransactionException` không được `GlobalExceptionHandler` ánh xạ). Nên trả 503 + `Retry-After` để
> client/proxy biết là quá tải tạm thời.

![Lưu lượng và lỗi theo mã trạng thái](diag/su-co-1-luu-luong-loi.png)

### 5.3. Lỗi 4xx và 429 (rate limit)

**Phát hiện.** Ô *Tỉ lệ 4xx, 429, 5xx*. Lúc bình thường (21:58:20):

| Mã | request/giây | Nguồn |
|---|---|---|
| 404 | 1,18 | sản phẩm không tồn tại |
| 401 | 0,91 | không token / token hết hạn trên `/api/v1/me`, `/admin/**` |
| 400 | 0,29 | đăng ký sai định dạng |
| 429 | 0,62 | dò mật khẩu `/auth/login` từ 1 IP (198.51.100.66) |

**Khoanh vùng.** 4xx là lỗi phía khách, không phải sự cố hệ thống; chỉ đáng lo khi tăng đột biến (vd 401 tăng sau khi
đổi `JWT_SECRET`). 429 cho thấy rate limit (Bucket4j trên Redis, 10 lần/phút/IP cho login) đang **chặn đúng**.

**Phát hiện phụ (đã sửa — xem mục 6):** request bị chặn 429 có nhãn `uri="UNKNOWN"` vì `RateLimitFilter` trả lời trước khi Spring MVC
ghép route ⇒ Grafana không biết API nào bị chặn. Đã sửa: filter gắn route của luật (vd `/api/v1/auth/login`) vào
observation trước khi trả 429, nên metric có đúng `uri`.

**Cảnh báo đề xuất:** `sum(rate(http_server_requests_seconds_count{status="429"}[5m])) > 1` (dò mật khẩu quy mô lớn).

### 5.4. JVM: heap, GC, luồng

#### 5.4a. Xuất báo cáo liên tục → GC dày

| PromQL | Bình thường | Xuất báo cáo (22:02:50) |
|---|---|---|
| `sum(increase(jvm_gc_pause_seconds_count[1m]))` | 1,3 lần/phút | **25,3 lần/phút** |
| `sum(increase(jvm_gc_pause_seconds_sum[1m]))` | 0,005 s/phút | 0,059 s/phút |
| p95 `/admin/reports/revenue.xlsx` / `.pdf` | – | 0,034 s / 0,029 s |

Nguyên nhân: mỗi file Excel (POI) / PDF (OpenPDF) tạo nhiều đối tượng tạm (young gen) → GC trẻ chạy dày nhưng ngắn,
heap trở về mức nền ⇒ **không phải rò rỉ**. Báo cáo nhanh vì khoảng ngày cũ ít dữ liệu và có cache `REPORTS`.
Khắc phục dài hạn: giới hạn số lần xuất đồng thời (bulkhead/semaphore, vd 2 — đã làm, mục 6), stream thẳng ra response, `SXSSFWorkbook`
cho file lớn, timeout truy vấn báo cáo.

#### 5.4b. Rò rỉ bộ nhớ — kiểm tra histogram mà bạn gửi

**Phát hiện.** Ô *Bộ nhớ heap: đang dùng vs tối đa* tăng bậc thang, không giảm sau GC: 210 MB (21:58) → **1373 MB**
(22:04:15) → 125 MB sau khi giải phóng. Cảnh báo `Heap dùng > 85% (2 phút)`.

**Khoanh vùng — thí nghiệm lặp lại lúc 22:10** (PID 21260, `-XX:MaxHeapSize=4208984064` ≈ 4 GB,
`-XX:G1HeapRegionSize=2097152` = 2 MB):

| | `[B` (byte[]) live | `FillerElement[]` live | Heap used (`GC.heap_info`) |
|---|---|---|---|
| Trước (`heap-0-truoc-*.txt`) | 205 776 cái / **36 MB** | không có | **93 MB** |
| Đang giữ 480 MB (`heap-1-dang-ro-ri-*.txt`) | 206 213 cái / **539 MB** (+503 MB) | 2 269 cái / **504 MB** | **1053 MB** |
| Sau `DELETE /chaos/memory/leak` (`heap-2-sau-giai-phong-*.txt`) | 205 702 cái / **36 MB** | không có | **93 MB** |

- `[B` tăng đúng **503 316 480 byte = 480 × 1 048 576** (480 khối 1 MB của chaos) và trở về 36 MB sau khi giải phóng
  ⇒ phần byte[] lớn **đúng là do chaos giữ**; 36 MB còn lại là byte[] bình thường (String Latin-1, buffer Tomcat/Lettuce, cache).
- **`jdk.internal.vm.FillerElement[]` không phải dữ liệu của app.** Mỗi khối `byte[1 MB]` (1 048 592 byte kèm header)
  lớn hơn nửa region G1 (1 MB) nên là **đối tượng humongous**, chiếm trọn 1 region 2 MB; ~1 MB đuôi region còn trống
  được G1 lấp bằng một "filler array" để heap duyệt được tuần tự. 480 khối → ~480 MB filler (+ vài filler nhỏ của PLAB).
  Filler **vẫn hiện ở histogram chỉ-đối-tượng-sống** (`GC.class_histogram` mặc định) và biến mất khi humongous được thu hồi.
  Hệ quả: giữ 480 MB dữ liệu tốn **~960 MB heap** — đó là lý do heap used ≈ 1053 MB.
- `org.antlr.v4.runtime.atn.ATNConfig` (84 185 cái / 2,7 MB, **không đổi** giữa các lần chụp) là bộ nhớ đệm DFA của
  parser ANTLR mà Spring Data JPA (`antlr4-runtime 4.13.2`, qua `spring-data-jpa`) và Hibernate dùng để phân tích
  JPQL/HQL — bình thường, không phải rò rỉ.

**Đường giữ tham chiếu (path to GC root)** — heap dump `docs/diag/leak.hprof` (1,1 GB, không commit) phân tích bằng
[`docs/diag/HprofPath.java`](diag/HprofPath.java), kết quả [`heap-path-to-gc-root.txt`](diag/heap-path-to-gc-root.txt):

```
480 × byte[1048576]  (480 MB)
  ← Object[]                                   (ArrayList.elementData)
  ← java.util.ArrayList                        (SynchronizedRandomAccessList.list)
  ← Collections$SynchronizedRandomAccessList   (ChaosService.leak)
  ← vn.shop.perfume.chaos.ChaosService         ← ChaosController.chaos, ChaosConfig.chaos, bean singleton của Spring
```

**Nguyên nhân gốc (giả lập).** `ChaosService.leak` (List sống suốt vòng đời bean singleton) giữ các mảng 1 MB. Mẫu rò rỉ
ngoài đời giống hệt: collection `static`/singleton chỉ thêm không xóa (cache tự viết không giới hạn, listener không gỡ).

**Khắc phục.** Ngắn hạn: chụp `jcmd <pid> GC.class_histogram` 2 lần cách nhau vài phút, lớp nào tăng là nghi phạm; heap
dump + path to GC root để ra đúng field. Dài hạn: cache dùng Caffeine/Redis có giới hạn và TTL (dự án đã dùng), tránh
mảng ≥ nửa region trong đường nóng (chia khối nhỏ hơn hoặc tăng `-XX:G1HeapRegionSize`), đặt
`-XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=...` ở production.

#### 5.4c. Luồng treo

| PromQL | Trước (22:04:30) | Trong (22:05:20) | Sau (22:05:50) |
|---|---|---|---|
| `jvm_threads_live_threads` | 48 | **346** | 46 |

Thread dump lúc 22:04:55 ([6-threads-dump.txt](diag/6-threads-dump.txt)): 367 luồng, **300 luồng `chaos-sleeper-*`**,
tất cả `TIMED_WAITING (sleeping)` tại `ChaosService.lambda$spawnThreads$5(ChaosService.java:142)`. Cách đọc: nhóm luồng
theo tên + stack giống nhau, nhóm lớn bất thường là nghi phạm. Lưu ý app bật **virtual threads**
(`spring.threads.virtual.enabled=true`): request đang chờ là virtual thread, **không** hiện trong `Thread.print`; dùng
`jcmd <pid> Thread.dump_to_file -format=json <file>` để thấy cả virtual thread.

Khắc phục dài hạn: không tự tạo `new Thread` trong code nghiệp vụ, dùng executor có giới hạn; cảnh báo
`jvm_threads_live_threads > 200` (mức nền ≈ 50).

![JVM: heap, GC, luồng](diag/su-co-3-jvm.png)

### 5.5. Database: hết kết nối pool Hikari

**Phát hiện.** Ô *Kết nối DB* (đang chờ > 0), *Timeout lấy kết nối*. Cảnh báo `Request phải chờ kết nối DB (> 2 phút)`.

| PromQL | Bình thường | Sự cố (22:06:20–22:07:00) |
|---|---|---|
| `hikaricp_connections_active` | 0 | **10 / 10** |
| `max_over_time(hikaricp_connections_pending[1m])` | 0 | **281** |
| `hikaricp_connections_acquire_seconds_max` | 0,002 s | **30,0 s** |
| `increase(hikaricp_connections_timeout_total[2m])` | 0 | **139** |

**Khoanh vùng.**
- `pg_stat_activity` lúc 22:06:20 ([7-pg-stat-activity.txt](diag/7-pg-stat-activity.txt)): **10 phiên `active`,
  `wait_event = PgSleep`, đã chạy 30,6 giây, cùng câu `SELECT pg_sleep(45)`** — đúng 10 = pool max của app. Các phiên
  `idle / ClientRead` còn lại là pool của backend 8081 và công cụ khác.
- Thread dump ([7-db-threads-dump.txt](diag/7-db-threads-dump.txt)): 10 luồng `chaos-db-*` đang `RUNNABLE` trong
  `org.postgresql.core.v3.QueryExecutorImpl.processResults` ← đọc socket ⇒ đang chờ kết quả truy vấn.
- Log backend (trích):
  ```
  WARN  org.hibernate.orm.jdbc.error : HikariPool-1 - Connection is not available, request timed out after 30009ms
        (total=10, active=10, idle=0, waiting=262)
  java.sql.SQLTransientConnectionException: HikariPool-1 - Connection is not available, request timed out after 30009ms
        at vn.shop.perfume.catalog.CatalogQueryService.search(...)
        at vn.shop.perfume.catalog.CatalogController.search(CatalogController.java:40)
  ```
  340 lần trong 1 phút. Người dùng thấy web treo 30 giây rồi lỗi 500.

**Nguyên nhân gốc (giả lập).** 10 truy vấn dài (`pg_sleep 45`) chiếm cả pool; mọi request khác xếp hàng, quá
`connectionTimeout` 30 giây (mặc định Hikari) thì lỗi. Ngoài đời: truy vấn báo cáo chậm, thiếu index, transaction giữ
kết nối trong lúc gọi HTTP ra ngoài, khóa bảng.

**Khắc phục.**
- Ngắn hạn: tìm phiên giữ kết nối lâu bằng `pg_stat_activity` (cột `duration`, `wait_event`), hủy bằng
  `SELECT pg_cancel_backend(pid)`.
- Dài hạn (đã làm phần lớn — mục 6): `spring.datasource.hikari.connection-timeout` ngắn hơn (5–10 s) để lỗi nhanh thay vì treo 30 s; timeout truy
  vấn (`jakarta.persistence.query.timeout`, `statement_timeout` của role `shop` cho báo cáo); tách pool/bulkhead cho báo
  cáo để chúng không ăn hết kết nối của khách mua hàng; không gọi HTTP bên trong `@Transactional`; trả **503** thay vì 500.

![Database: pool Hikari](diag/su-co-4-database.png)

### 5.6. Cổng thanh toán: circuit breaker `payment`

**Phát hiện.** Ô *Circuit breaker*, *Cổng thanh toán (PayOS): kết quả gọi*. Cảnh báo `Circuit breaker cổng thanh toán đang MỞ`.

| Thời điểm | `resilience4j_circuitbreaker_state` | `failure_rate` | Sự kiện |
|---|---|---|---|
| 22:06:40 | closed | 0% | stub trả 500 từ 22:06:49 |
| 22:07:30 | **open** | **50%** (= ngưỡng) | 5/10 lần gọi gần nhất lỗi → mở mạch |
| 22:08:05 | open | – | stub dừng hẳn (mất kết nối) |
| 22:08:20 | half_open | – | sau 30 giây cho gọi thử |
| 22:08:36 → 22:09:30 | half_open ↔ open | 100% rồi 0% | stub hồi phục, lần thử thành công |
| 22:10:07 | **closed** | 0% | bình thường |

`increase(http_server_requests_seconds_count{uri="/api/v1/payments/{code}/checkout"}[3m])` lúc 22:10: **200: 8,7 / 502: 15,3**;
`resilience4j_circuitbreaker_not_permitted_calls_total` tăng 7,6 ⇒ những lần đó **không gọi cổng**, trả lỗi ngay.

Log backend:
```
WARN PaymentController : Tạo thanh toán payos cho đơn PS2612057VLVEH lỗi: Không kết nối được cổng thanh toán
WARN PaymentController : Tạo thanh toán payos cho đơn PS261205PXZ46R lỗi: Cổng thanh toán đang tạm ngưng do lỗi liên tiếp, vui lòng thử lại sau ít phút
```

**Nguyên nhân gốc (giả lập).** Máy chủ PayOS giả (`payment-stub`) trả 500 rồi tắt hẳn. Adapter PayOS và circuit breaker
là code thật: mạch mở đúng cấu hình (`sliding-window-size 10`, `minimum-number-of-calls 5`, `failure-rate-threshold 50`,
`wait-duration-in-open-state 30s`), tự đóng lại khi cổng hồi phục.

**Khắc phục / cải tiến.** Hệ thống đã tự bảo vệ đúng (không treo luồng chờ cổng). Đã sửa thêm (mục 6): khi mạch mở
trả **503 + `Retry-After: 30`** thay vì 502 để phân biệt "cổng vừa lỗi" với "đang tạm ngưng gọi". Đề xuất tiếp: web gợi ý
khách chọn COD khi nhận 503 từ cổng thanh toán.

![Cổng thanh toán và circuit breaker](diag/su-co-5-thanh-toan.png)

## 6. Sau khi sửa: so sánh trước/sau

Bốn lỗi thật lộ ra khi giả lập đã được sửa trên nhánh **`fix/resilience`** (chưa merge), mỗi lỗi một commit kèm test
(toàn bộ 64 test đạt). Lượt chạy lại: `scripts\chaos-demo.cmd -Scale 0.5`, **05/12/2026 23:10–23:18**, cùng tải k6
(lượt 22:36 trước đó bị dừng do máy vào chế độ ngủ, đã dọn và bỏ).

| # | Lỗi | Commit | Thay đổi | Test |
|---|---|---|---|---|
| 1 | Hết kết nối DB trả 500 sau 30 giây | `38b58e7` | `GlobalExceptionHandler`: `SQLTransientConnectionException` (qua `CannotCreateTransactionException` / `DataAccessException`) → **503 + `Retry-After: 5`**, log WARN một dòng | `DbPoolExhaustedTest` |
| 2 | Circuit breaker mở trả 502 như cổng lỗi | `a123174` | `CallNotPermittedException` → `GatewayUnavailableException` → **503 + `Retry-After: 30`** (theo `wait-duration-in-open-state`); cổng lỗi thật vẫn 502 | `PaymentCircuitOpenIntegrationTest` |
| 3 | Request bị 429 có `uri="UNKNOWN"` | `115e125` | `RateLimitFilter` gắn route của luật vào observation trước khi trả 429; luật có thể khai báo `uri` dạng route (checkout: `/api/v1/payments/{code}/checkout`) | `RateLimitIntegrationTest` |
| 4 | Pool chờ 30 giây, báo cáo không giới hạn | `70ad316` | Hikari `connection-timeout` **5 s** (`DB_CONNECTION_TIMEOUT_MS`); timeout mỗi truy vấn báo cáo **15 s** (`REPORT_QUERY_TIMEOUT_SECONDS`); tối đa **2** lần xuất Excel/PDF đồng thời, vượt thì 503 + `Retry-After: 5` (`REPORT_MAX_CONCURRENT_EXPORTS`) | `RevenueExportIntegrationTest` |

**So sánh trước/sau** (PromQL trong [promql-sau-khi-sua.txt](diag/promql-sau-khi-sua.txt)):

| Chỉ số | Trước (22:05–22:07) | Sau (23:14–23:16) |
|---|---|---|
| Thời gian chờ kết nối lâu nhất (`hikaricp_connections_acquire_seconds_max`) | **30,0 s** | **5,2 s** |
| Request phải chờ kết nối cùng lúc (`hikaricp_connections_pending`, đỉnh) | 281 | 79 |
| p95 toàn API trong lúc pool hết kết nối | 30,0 s | 5,5 s |
| Mã trả về khi pool hết kết nối (75 giây) | **500**: 92 request | **503 + `Retry-After: 5`**: 517 request, 500: 0 |
| Gọi thử bằng tay `GET /api/v1/orders/…` lúc nghẽn ([sau-sua-7-probe.txt](diag/sau-sua-7-probe.txt)) | treo 30 s rồi 500 | 503 sau 5,0 s, có `Retry-After: 5`; hết nghẽn trả lại 404 bình thường sau 11 ms |
| Bấm thanh toán khi mạch mở | 502 (giống cổng lỗi) | **503 + `Retry-After: 30`**; 502 chỉ khi cổng thật sự lỗi |
| Nhãn của request 429 | `uri="UNKNOWN"` | `uri="/api/v1/auth/login"` |
| Xuất Excel/PDF 6 lần/giây | tất cả chạy cùng lúc | 358 thành công, 88 bị từ chối 503 (vượt 2 lần đồng thời) |

Ghi chú: số lần timeout lấy kết nối mỗi phút **tăng** (88 → 392 trong 90 giây) vì mỗi request giờ bỏ cuộc sau 5 giây
thay vì 30 giây, nên trong cùng khoảng thời gian có nhiều request thử rồi thất bại nhanh hơn — đó là chủ đích: luồng
và kết nối HTTP không bị giữ lâu, client biết thử lại sau 5 giây. Biểu đồ thời gian chờ lâu nhất giữ mức 5 s thêm
khoảng 2 phút sau sự cố vì `_max` của Micrometer là cực đại trượt, không phải lỗi.

![Database sau khi sửa](diag/sau-sua-4-database.png)

![Cổng thanh toán sau khi sửa](diag/sau-sua-5-thanh-toan.png)

![Lưu lượng và lỗi sau khi sửa](diag/sau-sua-1-luu-luong-loi.png)

## 7. Cảnh báo

Tệp `infra/grafana/provisioning/alerting/perfume-alerts.yml`, Grafana nạp khi khởi động (thư mục *Perfume Shop*,
đánh giá 30 giây/lần). Không gửi ra ngoài: chỉ có contact point email mặc định, chưa cấu hình SMTP.

| Rule | PromQL | Ngưỡng | Ý nghĩa | Hành động đầu tiên |
|---|---|---|---|---|
| Backend không phản hồi | `up{job="perfume-api"}` | < 1 trong 1 phút | Prometheus không lấy được metric: backend tắt, treo, sai mật khẩu metric | Runbook 8.1 |
| Tỉ lệ lỗi 5xx | `sum by (instance_name)(rate(…_count{status=~"5.."}[5m])) / sum by (instance_name)(rate(…_count[5m]))` | > 5%, giữ 1 phút | Khách đang gặp lỗi hệ thống | Runbook 8.2 |
| Độ trễ p95 | `histogram_quantile(0.95, sum by (le, instance_name, uri)(rate(…_bucket{uri!~"/actuator.*\|/api/v1/admin/reports.*"}[5m])))` | > 1 s trong 2 phút | 5% request chậm hơn 1 giây ở một API | Runbook 8.3 |
| Chờ kết nối DB | `max by (instance_name)(max_over_time(hikaricp_connections_pending[1m]))` | > 0 trong 2 phút | Pool DB hết, request xếp hàng (sau 5 s trả 503) | Runbook 8.4 |
| Circuit breaker mở | `max by (instance_name, name)(resilience4j_circuitbreaker_state{state="open"})` | > 0, báo ngay | Cổng thanh toán lỗi liên tiếp, đang tạm ngưng gọi | Runbook 8.5 |
| Heap cao | `sum(jvm_memory_used_bytes{area="heap"}) / sum(jvm_memory_max_bytes{id="G1 Old Gen"})` | > 85% trong 2 phút | Nghi rò rỉ bộ nhớ, sắp OutOfMemoryError | Runbook 8.6 |

Đề xuất thêm khi cần: `sum(rate(http_server_requests_seconds_count{status="429"}[5m])) > 1` (dò mật khẩu quy mô lớn),
`jvm_threads_live_threads > 200` (mức nền ≈ 50).

Với kịch bản chaos mặc định (mỗi sự cố 1–1,5 phút), cảnh báo cửa sổ 5 phút hoặc giữ 2 phút có thể chỉ lên *Pending* rồi
hết; muốn thấy *Firing* thì bật sự cố lâu hơn ở trang `/admin/gia-lap-su-co`.

## 8. Runbook: xử lý khi nhận cảnh báo

### 8.1 Backend không phản hồi
1. `curl http://localhost:8080/actuator/health` — không trả lời: tiến trình chết hay treo? (`jcmd` liệt kê PID Java).
2. Treo: `jcmd <pid> Thread.print` hai lần cách 10 giây, tìm luồng `BLOCKED` / deadlock (cuối file có mục *Found deadlock*).
3. Chết: xem 200 dòng cuối log trong Loki `{job="perfume-api"}` hoặc `backend/logs/perfume-api-8080.json`; tìm `OutOfMemoryError`, lỗi Flyway, cổng bị chiếm.
4. Khởi động lại sau khi đã lưu bằng chứng (thread dump, log).

### 8.2 Tỉ lệ 5xx cao
1. Ô *Lỗi theo mã trạng thái*: lỗi tập trung ở URI nào, mã gì (500 = lỗi code; 502/503 = phụ thuộc ngoài hoặc quá tải).
2. Loki: `{job="perfume-api", level="ERROR"}` → stack trace đầu tiên; bấm `traceId` → Tempo xem bước hỏng.
3. 503 kèm *Chờ kết nối DB* → 8.4; 503 ở `/payments/*/checkout` → 8.5; 500 mới xuất hiện sau lần deploy → rollback.

### 8.3 Độ trễ p95 cao
1. Ô *Độ trễ p95 theo endpoint*: một URI hay tất cả? Tất cả cùng chậm → thường là DB/GC/CPU chung (xem 8.4, 8.6).
2. Bấm chấm exemplar trên đường chậm → trace: span SQL dài → truy vấn/thiếu index (`EXPLAIN ANALYZE`); span HTTP ra ngoài dài → dịch vụ ngoài; span controller dài mà con ngắn → code/khóa.
3. `pg_stat_activity` (Phụ lục A) xem truy vấn đang chạy lâu.

### 8.4 Chờ kết nối DB
1. `pg_stat_activity` lọc `datname='perfume'`, sắp theo `query_start`: phiên `active` lâu, `wait_event` là gì (`Lock`, `IO`, `PgSleep`…).
2. Hủy truy vấn gây nghẽn: `SELECT pg_cancel_backend(<pid>)` (nặng hơn: `pg_terminate_backend`).
3. Nguồn thường gặp: báo cáo khoảng dài (đã có timeout 15 s và tối đa 2 lần xuất cùng lúc), transaction giữ kết nối trong lúc gọi HTTP, khóa bảng do migration.
4. Trong lúc nghẽn, API trả 503 + `Retry-After: 5` sau 5 giây chờ (không treo 30 giây).

### 8.5 Circuit breaker thanh toán mở
1. Ô *Circuit breaker*, *Cổng thanh toán: kết quả gọi*: `failed` (cổng trả lỗi) hay `not_permitted` (mạch đang mở).
2. Log: `PaymentController … lỗi: Không kết nối được cổng thanh toán` (mạng/DNS/cổng sập) hay mã lỗi nghiệp vụ.
3. Kiểm tra trang trạng thái của cổng; khách vẫn đặt được đơn COD. Mạch tự thử lại sau 30 giây (HALF_OPEN) và tự đóng khi cổng ổn.

### 8.6 Heap cao
1. Ô *Bộ nhớ heap*: sau mỗi GC có về mức nền không? Có → chỉ là tải cao (GC dày). Không, tăng bậc thang → nghi rò rỉ.
2. `jcmd <pid> GC.class_histogram` hai lần cách vài phút; lớp nào tăng là nghi phạm (bỏ qua `FillerElement`, xem 5.4b).
3. `jcmd <pid> GC.heap_dump <file>.hprof` rồi tìm đường giữ tham chiếu (`java docs/diag/HprofPath.java <file> <độ dài mảng>`, hoặc VisualVM/Eclipse MAT).
4. Production nên bật `-XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=...`.

## 9. Cách đào sâu trong Grafana (http://localhost:3002)

| Muốn xem | Ở đâu |
|---|---|
| Log lỗi kèm stack trace | Dashboard *Perfume API*, ô **Log WARN / ERROR của backend (Loki)**; hoặc Explore → Loki: `{job="perfume-api", level="ERROR"}` |
| Log của đúng một request | Mở dòng log → bấm **Tempo** cạnh `traceId` → xem trace; từ trace bấm **Logs for this span** để quay lại log |
| Request chậm ở đâu | Ô **Trace chậm hơn 1 giây (Tempo)**, hoặc bấm chấm **exemplar** trên ô *Độ trễ p95 theo endpoint* |
| Cảnh báo | Menu **Alerting → Alert rules**, thư mục *Perfume Shop* (6 rule). Không gửi ra ngoài: chỉ có contact point email mặc định, chưa cấu hình SMTP |

Bật log/trace: backend chạy profile `dev` tự ghi `backend/logs/perfume-api-<cổng>.json`; trace cần
`OTEL_TRACES_ENABLED=true` (đã thêm vào cấu hình IntelliJ `PerfumeApi (dev)`, `(dev, 8081)`, `(dev, chaos)`, lấy mẫu 100%).

## 10. Giới hạn và lưu ý

- **Dữ liệu giả lập.** Sự cố do module `chaos` cố ý tạo; con số phản ánh máy dev (một backend, DB cùng máy, tải ≈20 r/s), không phải năng lực production.
- **Chỉ môi trường dev.** Module `chaos` chỉ có khi bật profile `chaos`; backend từ chối khởi động nếu có cả `chaos` và `prod`. API điều khiển chỉ cho ADMIN gọi từ localhost.
- **Không dùng khóa thật.** Thanh toán đi tới `payment-stub` (nginx) với khóa giả `loadtest-stub`.
- **Dữ liệu thử** (`LOADTEST`) luôn được hủy (trả kho) rồi xóa; kiểm tra: `SELECT count(*) FROM orders WHERE note='LOADTEST'` phải bằng 0.
- **Trace** chưa bật ở lượt chạy 21:57–22:10 nên mục 5 chưa có ảnh trace; từ nay profile dev có trace (lấy mẫu 100%).
- **Máy ngủ** làm lượt chạy dừng giữa chừng (đã gặp lúc 22:43); nên cắm sạc và không gập máy khi chạy.
- **Heap dump** chứa toàn bộ dữ liệu trong bộ nhớ (có thể có thông tin khách hàng); `*.hprof` không đưa vào git, xóa khi xong.

## Phụ lục A: lệnh chẩn đoán

```powershell
# Tìm PID backend 8080
(Get-NetTCPConnection -LocalPort 8080 -State Listen).OwningProcess

# JVM
jcmd <pid> VM.flags                              # MaxHeapSize, G1HeapRegionSize
jcmd <pid> GC.heap_info                          # heap đang dùng, kích thước region
jcmd <pid> GC.class_histogram                    # đối tượng sống theo lớp (có full GC)
jcmd <pid> GC.class_histogram -all               # cả đối tượng chưa thu hồi
jcmd <pid> Thread.print > threads.txt            # luồng nền tảng (platform thread)
jcmd <pid> Thread.dump_to_file -format=json t.json   # gồm cả virtual thread
jcmd <pid> GC.heap_dump D:\tmp\heap.hprof        # heap dump (lớn, chứa dữ liệu nhạy cảm)
java -Xmx3g docs/diag/HprofPath.java D:\tmp\heap.hprof 1048576   # đường giữ tham chiếu của byte[1 MB]

# PostgreSQL: phiên đang chạy lâu
& "C:\Program Files\PostgreSQL\17\bin\psql.exe" -h localhost -U shop -d perfume -c `
  "SELECT pid, state, wait_event_type, wait_event, now()-query_start AS duration, left(query,80)
   FROM pg_stat_activity WHERE datname='perfume' ORDER BY query_start"
# hủy một truy vấn: SELECT pg_cancel_backend(<pid>);

# Docker / hạ tầng
docker compose -f docker-compose.infra.yml --profile chaos up -d
docker compose -f docker-compose.infra.yml ps
docker logs perfume-infra-alloy-1 --since 5m

# k6: chỉ tải nền (không bật sự cố), 10 phút
docker run --rm -i -e SCENARIOS=browse,web,bad,loginSpam -e DURATION=10m grafana/k6 run - < loadtest\traffic.js

# Prometheus: một giá trị tại thời điểm
curl "http://localhost:9090/api/v1/query?query=hikaricp_connections_pending"
```

## Phụ lục B: tệp bằng chứng

| Tệp (`docs/diag/`) | Nội dung |
|---|---|
| `promql-so-lieu.txt` | Giá trị PromQL trước/trong/sau từng sự cố (lượt 21:57) |
| `promql-sau-khi-sua.txt` | Giá trị PromQL lượt chạy lại sau khi sửa |
| `su-co-1…5-*.png` | Biểu đồ lượt 21:57 vẽ từ Prometheus |
| `sau-sua-*.png` | Biểu đồ lượt chạy lại sau khi sửa |
| `5-leak-class-histogram.txt` | Histogram lúc rò rỉ (giống bản người dùng gửi) |
| `heap-0/1/2-*.txt` | Histogram (live, -all) và `GC.heap_info` trước / đang giữ / sau giải phóng |
| `heap-path-to-gc-root.txt`, `HprofPath.java` | Đường giữ tham chiếu từ heap dump và công cụ đọc |
| `6-threads-dump.txt` | Thread dump lúc 300 luồng treo |
| `7-db-threads-dump.txt`, `7-pg-stat-activity.txt` | Thread dump và phiên DB lúc pool hết kết nối |
| `8-cb-state.json` | Trạng thái circuit breaker lúc cổng lỗi |
