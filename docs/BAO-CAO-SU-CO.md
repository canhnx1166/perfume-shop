# Báo cáo phân tích sự cố (dữ liệu giả lập)

> **Đây là sự cố giả lập** trên máy phát triển, tạo bằng `scripts\chaos-demo.cmd` (profile `chaos`) lúc
> **05/12/2026 21:57–22:10**, backend `api-8080`. Tải do k6 tạo trên API/web thật (≈20 request/giây), đơn thử có tên
> `LOADTEST` và đã được dọn (168 đơn hủy + xóa). Không có đơn/khách thật nào bị ảnh hưởng.

Mỗi sự cố được phân tích theo 4 bước **Phát hiện → Khoanh vùng → Nguyên nhân gốc → Khắc phục**. Bằng chứng gốc nằm trong
[`docs/diag/`](diag/): số liệu PromQL ([promql-so-lieu.txt](diag/promql-so-lieu.txt)), thread dump, `pg_stat_activity`,
histogram heap, đường giữ tham chiếu từ heap dump, và ảnh biểu đồ `su-co-*.png`.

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

---

## 1. Độ trễ cao (p95)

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

## 2. Lỗi 5xx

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

> **Phát hiện phụ (lỗi thật trong code):** khi hết kết nối DB (mục 7), API trả **500** chứ không phải **503**
> (`CannotCreateTransactionException` không được `GlobalExceptionHandler` ánh xạ). Nên trả 503 + `Retry-After` để
> client/proxy biết là quá tải tạm thời.

## 3. Lỗi 4xx và 429 (rate limit)

**Phát hiện.** Ô *Tỉ lệ 4xx, 429, 5xx*. Lúc bình thường (21:58:20):

| Mã | request/giây | Nguồn |
|---|---|---|
| 404 | 1,18 | sản phẩm không tồn tại |
| 401 | 0,91 | không token / token hết hạn trên `/api/v1/me`, `/admin/**` |
| 400 | 0,29 | đăng ký sai định dạng |
| 429 | 0,62 | dò mật khẩu `/auth/login` từ 1 IP (198.51.100.66) |

**Khoanh vùng.** 4xx là lỗi phía khách, không phải sự cố hệ thống; chỉ đáng lo khi tăng đột biến (vd 401 tăng sau khi
đổi `JWT_SECRET`). 429 cho thấy rate limit (Bucket4j trên Redis, 10 lần/phút/IP cho login) đang **chặn đúng**.

**Phát hiện phụ:** request bị chặn 429 có nhãn `uri="UNKNOWN"` vì `RateLimitFilter` trả lời trước khi Spring MVC
ghép route ⇒ Grafana không biết API nào bị chặn. Khắc phục: trong filter ghi thêm counter
`ratelimit.rejected{rule="login"}` (hoặc tag theo rule), và log IP bị chặn ở mức WARN để Loki thống kê.

**Cảnh báo đề xuất:** `sum(rate(http_server_requests_seconds_count{status="429"}[5m])) > 1` (dò mật khẩu quy mô lớn).

## 4. JVM: heap, GC, luồng

### 4a. Xuất báo cáo liên tục → GC dày

| PromQL | Bình thường | Xuất báo cáo (22:02:50) |
|---|---|---|
| `sum(increase(jvm_gc_pause_seconds_count[1m]))` | 1,3 lần/phút | **25,3 lần/phút** |
| `sum(increase(jvm_gc_pause_seconds_sum[1m]))` | 0,005 s/phút | 0,059 s/phút |
| p95 `/admin/reports/revenue.xlsx` / `.pdf` | – | 0,034 s / 0,029 s |

Nguyên nhân: mỗi file Excel (POI) / PDF (OpenPDF) tạo nhiều đối tượng tạm (young gen) → GC trẻ chạy dày nhưng ngắn,
heap trở về mức nền ⇒ **không phải rò rỉ**. Báo cáo nhanh vì khoảng ngày cũ ít dữ liệu và có cache `REPORTS`.
Khắc phục dài hạn: giới hạn số lần xuất đồng thời (bulkhead/semaphore, vd 2), stream thẳng ra response, `SXSSFWorkbook`
cho file lớn, timeout truy vấn báo cáo.

### 4b. Rò rỉ bộ nhớ — kiểm tra histogram mà bạn gửi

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

### 4c. Luồng treo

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

## 5. Database: hết kết nối pool Hikari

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
- Dài hạn: `spring.datasource.hikari.connection-timeout` ngắn hơn (5–10 s) để lỗi nhanh thay vì treo 30 s; timeout truy
  vấn (`jakarta.persistence.query.timeout`, `statement_timeout` của role `shop` cho báo cáo); tách pool/bulkhead cho báo
  cáo để chúng không ăn hết kết nối của khách mua hàng; không gọi HTTP bên trong `@Transactional`; trả **503** thay vì 500.

## 6. Cổng thanh toán: circuit breaker `payment`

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

**Khắc phục / cải tiến.** Hệ thống đã tự bảo vệ đúng (không treo luồng chờ cổng). Đề xuất: khi mạch mở trả **503 +
`Retry-After: 30`** thay vì 502 để phân biệt "cổng lỗi" và "đang tạm ngưng gọi"; web gợi ý khách chọn COD; cảnh báo
ngay khi mạch mở (đã thêm).

---

## Cách đào sâu trong Grafana (http://localhost:3002)

| Muốn xem | Ở đâu |
|---|---|
| Log lỗi kèm stack trace | Dashboard *Perfume API*, ô **Log WARN / ERROR của backend (Loki)**; hoặc Explore → Loki: `{job="perfume-api", level="ERROR"}` |
| Log của đúng một request | Mở dòng log → bấm **Tempo** cạnh `traceId` → xem trace; từ trace bấm **Logs for this span** để quay lại log |
| Request chậm ở đâu | Ô **Trace chậm hơn 1 giây (Tempo)**, hoặc bấm chấm **exemplar** trên ô *Độ trễ p95 theo endpoint* |
| Cảnh báo | Menu **Alerting → Alert rules**, thư mục *Perfume Shop* (6 rule). Không gửi ra ngoài: chỉ có contact point email mặc định, chưa cấu hình SMTP |

Bật log/trace: backend chạy profile `dev` tự ghi `backend/logs/perfume-api-<cổng>.json`; trace cần
`OTEL_TRACES_ENABLED=true` (đã thêm vào cấu hình IntelliJ `PerfumeApi (dev)`, `(dev, 8081)`, `(dev, chaos)`, lấy mẫu 100%).

## Cảnh báo đã cấu hình (`infra/grafana/provisioning/alerting/perfume-alerts.yml`)

| Rule | PromQL (rút gọn) | Ngưỡng |
|---|---|---|
| Backend không phản hồi | `up{job="perfume-api"}` | < 1 trong 1 phút |
| Tỉ lệ 5xx | `rate(5xx[5m]) / rate(all[5m])` theo instance | > 5%, giữ 1 phút |
| Độ trễ p95 | `histogram_quantile(0.95, ...[5m])` theo uri (trừ báo cáo) | > 1 s trong 2 phút |
| Chờ kết nối DB | `max_over_time(hikaricp_connections_pending[1m])` | > 0 trong 2 phút |
| Circuit breaker mở | `resilience4j_circuitbreaker_state{state="open"}` | > 0, báo ngay |
| Heap cao | heap used / max Old Gen | > 85% trong 2 phút |

Ghi chú: với kịch bản chaos mặc định (mỗi sự cố 1–1,5 phút), cảnh báo 5xx cửa sổ 5 phút và p95/DB giữ 2 phút có thể chỉ
lên *Pending* rồi hết; muốn thấy *Firing* thì bật sự cố lâu hơn ở trang `/admin/gia-lap-su-co`.
