# Trợ lý AI đọc số liệu shop (MCP server)

Backend mở thêm địa chỉ `http://localhost:8080/mcp` để một ứng dụng AI (Claude Code, Claude Desktop...) hỏi số liệu shop.
Bản này **chỉ đọc** và **mặc định tắt**. Dùng Spring AI 2.1.1, giao thức Streamable HTTP không giữ phiên (`STATELESS`).

## Công cụ

| Tên | Trả lời câu hỏi |
|---|---|
| `shop_summary` | Hôm nay bán bao nhiêu, lãi gộp, 30 ngày qua, số đơn từng trạng thái |
| `revenue_by_day` | Doanh thu từng ngày trong khoảng (tối đa 366 ngày) |
| `top_products` | Món nào bán chạy trong N ngày |
| `waiting_orders` | Đơn nào đang chờ xác nhận / thanh toán / giao, cũ nhất trước |
| `order_detail` | Một đơn gồm món gì, đang ở bước nào |
| `low_stock` | Món nào sắp hết |

## Bật lên

1. Tạo khóa ngẫu nhiên:

   ```powershell
   $b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); -join ($b | ForEach-Object { $_.ToString('x2') })
   ```

2. Thêm vào `.env` (không commit), rồi khởi động lại backend. Khóa trống hoặc ngắn hơn 32 ký tự thì backend không khởi động.

   ```
   MCP_ENABLED=true
   MCP_API_KEY=<khóa vừa tạo>
   ```

3. Nối Claude Code (thay `<khóa>`):

   ```powershell
   claude mcp add --transport http perfume-shop http://localhost:8080/mcp --header "Authorization: Bearer <khóa>"
   ```

   Rồi hỏi: "Hôm nay shop bán bao nhiêu, đơn nào chờ lâu nhất?"

Tắt: đặt `MCP_ENABLED=false` và khởi động lại. Nghi lộ khóa thì đổi `MCP_API_KEY`.

## Dữ liệu gửi đi đâu

Mọi thứ công cụ trả về được gửi tới nhà cung cấp AI đang dùng.

- **Có gửi:** doanh thu, lãi gộp, tồn kho, tên sản phẩm, mã đơn, món trong đơn, tổng tiền, giờ đặt.
- **Không gửi:** tên, số điện thoại, email, địa chỉ khách, lời nhắn, lý do hủy. Câu SQL không chọn các cột này (`order/OrderInsightService`).
  Lời nhắn còn bị loại vì khách có thể gõ vào đó câu lệnh nhằm điều khiển AI.

## Giới hạn cần biết

- **Doanh thu gồm cả đơn chưa thanh toán** (mọi đơn chưa hủy), giống trang Tổng quan. Đơn thử cũng được tính.
- Doanh thu theo ngày và bán chạy có thể trễ tối đa 2 phút do cache.
- Một khóa dùng chung, không phân biệt người dùng. Log chỉ ghi tên công cụ đã gọi, không ghi ai gọi.
- Cổng 8080 không có HTTPS. Chỉ dùng trên máy này; muốn gọi từ ngoài Internet thì cần HTTPS và nên đổi sang OAuth.
- Nginx của web (cổng 3000) không chuyển tiếp `/mcp`.
- `.env` cũng được nạp vào Docker và minikube, nên bật ở đây là bật ở cả hai nơi khi chúng chạy bản có tính năng này.

## Vì sao không ghi được

- Không có công cụ nào sửa giá, kho hay đơn.
- Mỗi lần gọi chạy trong transaction chỉ đọc, PostgreSQL từ chối lệnh ghi (có test).
- Khóa MCP không mở được API quản trị, và JWT admin không mở được `/mcp`.
- Tối đa 120 lần gọi mỗi phút cho mỗi IP.
