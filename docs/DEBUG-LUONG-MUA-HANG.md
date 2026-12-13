# Debug luồng mua hàng bằng IntelliJ

Luồng: trang chủ → trang chi tiết → thêm giỏ / Mua ngay → thanh toán (đặt hàng).

## Chuẩn bị

1. Cổng 8080 phải trống: `scripts\app.cmd ide` (tắt container api). Nếu Docker Desktop tắt thì 8080 đã trống sẵn.
2. Web ở http://localhost:3000: khi Docker tắt thì chạy `npm run dev` trong `frontend` (Vite chuyển `/api/v1` sang 8080).
3. Trong IntelliJ chọn cấu hình **PerfumeApi (dev)** rồi bấm **Debug** (con bọ). Chờ dòng `Started PerfumeApplication`.
   Docker tắt thì log có lỗi đỏ về MinIO / Redis / Tempo / n8n: bỏ qua, không ảnh hưởng luồng này.
4. Đặt breakpoint theo bảng dưới (bấm vào lề trái số dòng). Mở web, F12 → tab Network, lọc `api/v1` để thấy request khớp với breakpoint.

## Breakpoint theo từng bước

| Bước trên web | Request | Breakpoint (file:dòng) | Xem biến |
|---|---|---|---|
| 1. Mở trang chủ | `GET /api/v1/products?...`, `/banners`, `/flash-sales/current` | `catalog/CatalogController.java:40` | các tham số lọc `q, sort, page` |
| | | `catalog/CatalogQueryService.java:47` (`search`) | `c` (ProductSearchCriteria) |
| 2. Bấm 1 sản phẩm | `GET /api/v1/products/{slug}` | `catalog/CatalogController.java:56` | `slug`, kết quả `Found` / `Moved` |
| | | `catalog/CatalogQueryService.java:172` (`findBySlug`) | `slug` |
| 3. Thêm vào giỏ / Mua ngay | `POST /api/v1/cart` (lần đầu), `POST /api/v1/cart/{cartId}/items` | `order/OrderController.java:31` | `cartId`, `r.sku()`, `r.qty()` |
| | | `order/CartService.java:56` (`addItem`) | `v` (giá, tồn `available`), `lines` |
| 4. Trang thanh toán | `POST /api/v1/orders/quote` (mỗi lần đổi mã giảm giá), `GET /api/v1/payments/methods` | `order/OrderService.java:74` (`quote`) | `qtyBySku`, `snaps`, `lines` (giá flash sale, giảm giá, phí ship) |
| 5. Bấm "Đặt hàng" | `POST /api/v1/orders` (header `Idempotency-Key`) | `order/OrderController.java:46` | `key`, `r` (tên, SĐT, địa chỉ, phương thức) |
| | | `order/OrderService.java:107` (`place`) | `idempotencyKey`, `hash`, `replay` (bấm 2 lần không tạo 2 đơn) |
| | | `order/OrderService.java:147` (giữ kho) | `sorted` (khóa theo SKU để không bán vượt tồn) |
| | | `order/OrderService.java:153` (suất flash sale) | `flash`, `qty` |
| | | `order/OrderService.java:158` (mã giảm giá) | `code`, `order.getDiscount()` |
| | | `order/OrderService.java:162` (lưu đơn) | `order` sau khi lưu có `code` (PS…) |
| | | `order/OrderService.java:167` (bắn sự kiện) | sự kiện `OrderPlaced` → n8n, dashboard |
| 6. Thanh toán online (nếu không chọn COD) | `POST /api/v1/payments/{code}/checkout` | `payment/PaymentController.java:89` | `body.method()`, `checkoutUrl` trả về |
| | `GET /api/v1/payments/{code}/status` (trang kết quả) | `payment/PaymentController.java:120` | `t.status()`, `t.paymentStatus()` |

## Lưu ý

- Trang chi tiết được cache: lần mở thứ 2 cùng sản phẩm có thể không dừng ở `findBySlug` (dừng ở controller vẫn được).
- Hiện chỉ có COD và chuyển khoản VietQR demo (chưa có khóa MoMo/ZaloPay/VNPay), nên bước 6 chỉ thấy khi chọn "Chuyển khoản".
- Dừng ở breakpoint quá lâu thì trình duyệt có thể báo lỗi mạng: bấm F9 (Resume) rồi thử lại.
- Đơn tạo khi debug là đơn thật trong DB local: hủy ở /admin/don-hang nếu không cần.
- Debug xong: dừng IntelliJ, bật lại Docker rồi `scripts\app.cmd up` để quay về chế độ chạy hằng ngày.
