# Workflow n8n của shop

n8n chạy ở http://localhost:5678 (service `n8n` trong `docker-compose.infra.yml`).
Ba workflow mẫu nằm trong `n8n/workflows/`, nạp bằng `scripts\n8n-import.ps1`.

| Workflow | Chạy khi nào | Làm gì |
|---|---|---|
| Shop - gửi thông báo (Telegram + Gmail) | Khi workflow khác gọi | Gửi `message` qua Telegram và email |
| Shop - sự kiện đơn hàng và kho | Backend gọi webhook | Đơn mới, đã thanh toán, đã hủy, sắp hết hàng |
| Shop - tóm tắt doanh thu 21:00 | 21:00 mỗi ngày | Lấy báo cáo từ backend, gửi tóm tắt |

## Cài đặt lần đầu (khoảng 10 phút)

### 1. Tạo bot Telegram
1. Trong Telegram, nhắn `@BotFather`, gõ `/newbot`, đặt tên. BotFather trả về **token** dạng `123456:ABC...`.
2. Nhắn một tin bất kỳ cho bot vừa tạo (bắt buộc, bot không tự nhắn trước được).
3. Mở `https://api.telegram.org/bot<TOKEN>/getUpdates` trên trình duyệt, tìm `"chat":{"id":123456789` . Số đó là **chat ID**.

### 2. Tạo mật khẩu ứng dụng Gmail
n8n gửi mail qua SMTP của Gmail, cách này không cần tạo dự án Google Cloud.
1. Tài khoản Google phải bật xác minh 2 bước.
2. Vào https://myaccount.google.com/apppasswords, tạo mật khẩu ứng dụng tên `n8n`. Google hiện 16 ký tự, chép lại.

### 3. Điền `.env` rồi khởi động lại n8n
```
TELEGRAM_CHAT_ID=123456789
SHOP_NOTIFY_EMAIL=ban@gmail.com
```
```powershell
docker compose -f docker-compose.infra.yml up -d n8n
```

### 4. Tạo credential trong n8n và bật workflow
1. Mở workflow **Shop - gửi thông báo**.
   - Node **Telegram**: Credential → Create new → dán token bot.
   - Node **Gmail (SMTP)**: Credential → Create new → Host `smtp.gmail.com`, Port `465`, SSL/TLS bật,
     User = địa chỉ Gmail, Password = mật khẩu ứng dụng 16 ký tự.
   - Bấm **Publish**.
2. Mở **Shop - sự kiện đơn hàng và kho**, bấm **Publish**.
3. Mở **Shop - tóm tắt doanh thu 21:00**, bấm **Publish**.

Thứ tự quan trọng: n8n không cho bật workflow gọi tới workflow con chưa bật.
Khi workflow đơn hàng chưa bật, backend vẫn giữ sự kiện và gửi lại khi khởi động lại, nên không mất đơn.

Thử ngay: mở workflow tóm tắt doanh thu, bấm **Execute workflow** (backend phải đang chạy ở cổng 8080).

## Giải thích từng node

### Shop - gửi thông báo
- **Khi workflow khác gọi** (Execute Workflow Trigger): điểm vào của workflow con. Nhận `subject` và `message`.
  Gom việc gửi vào một chỗ nên token Telegram và mật khẩu Gmail chỉ phải cài một lần.
- **Telegram**: gửi `message` tới chat ID trong `TELEGRAM_CHAT_ID`.
- **Gmail (SMTP)**: gửi email tiêu đề `subject`, nội dung `message`, tới `SHOP_NOTIFY_EMAIL`.
- Cả hai node đặt *On Error: Continue*, nên Telegram lỗi thì email vẫn đi và ngược lại.

### Shop - sự kiện đơn hàng và kho
- **Webhook từ backend**: URL `POST /webhook/perfume-orders`. Backend gửi `{event, data}` mỗi khi có đơn mới,
  đơn đã thanh toán, đơn bị hủy, hoặc tồn kho xuống dưới ngưỡng.
- **Đúng secret?** (IF): so header `X-Webhook-Secret` với `N8N_WEBHOOK_SECRET`. Sai thì đi nhánh dưới.
- **Trả 401 / Trả 200** (Respond to Webhook): trả lời backend ngay để backend không phải chờ gửi tin.
- **Theo loại sự kiện** (Switch): rẽ nhánh theo `event`.
- **Tin đơn mới / đã thanh toán / đã hủy / sắp hết hàng** (Edit Fields): soạn `subject` và `message`.
  Biểu thức trong `{{ }}` là JavaScript, ví dụ `Number(total).toLocaleString('vi-VN')` để ra `1.250.000`.
- **Gửi thông báo** (Execute Workflow): gọi workflow con ở trên.

### Shop - tóm tắt doanh thu 21:00
- **Mỗi ngày 21:00** (Schedule Trigger): cron `0 21 * * *`, múi giờ Asia/Ho_Chi_Minh. Đổi giờ ở đây.
- **Lấy báo cáo từ backend** (HTTP Request): `GET {SHOP_API_URL}/api/v1/integration/n8n/daily-report`,
  kèm header `X-Webhook-Secret`. Thử lại 3 lần nếu lỗi. Trả về doanh thu hôm nay, top 5 sản phẩm, hàng sắp hết.
- **Soạn tóm tắt** (Edit Fields): biến JSON báo cáo thành tin nhắn.
- **Gửi thông báo**: gọi workflow con.

### Shop - gửi thư mời đánh giá
Gửi email cho KHÁCH khi nhận sự kiện `review.invite` (cần `KAFKA_ENABLED=true`). Thêm vào n8n đang chạy, không ảnh hưởng credential của các workflow khác:

1. Nạp workflow con: `docker compose -f docker-compose.infra.yml exec n8n n8n import:workflow --input=/workflows/shop-review-invite.json`
2. Mở http://localhost:5678, vào "Shop - gửi thư mời đánh giá", node **Gmail tới khách (SMTP)**: chọn credential SMTP có sẵn, rồi bấm Publish.
3. Nạp lại workflow nhận sự kiện (có thêm nhánh "Mời đánh giá"). Trong khoảng 15 giây n8n không nhận sự kiện, đơn đặt đúng lúc đó sẽ mất thông báo:
   `docker compose -f docker-compose.infra.yml exec n8n sh -c "n8n import:workflow --input=/workflows/perfume-orders.json && n8n publish:workflow --id=perfumeOrders001"`

## Ghi chú
- Nạp lại bằng `scripts\n8n-import.ps1` sẽ ghi đè workflow cùng id, kể cả credential đã chọn trong node
  (credential vẫn còn, chỉ phải chọn lại). Sửa trong giao diện thì nên Export ra `n8n/workflows/` để giữ.
- Mỗi đơn đều gửi cả Telegram và email. Thấy email nhiều quá thì tắt node Gmail (phím `D`) trong workflow con,
  hoặc thêm IF trước node Gmail để chỉ gửi mail cho tóm tắt ngày.
