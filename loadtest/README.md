# Tải giả lập (k6)

`traffic.js` tạo lưu lượng hỗn hợp: xem hàng (200), request sai (404/400/401), dò mật khẩu (401 → 429),
tính tiền giỏ hàng và đơn thiếu dữ liệu (400). Không tạo đơn thật nên không cần dọn dữ liệu.

```powershell
# chạy riêng (5 phút, 20 lượt xem/giây)
docker run --rm -i -v "${PWD}\loadtest:/scripts" -e BASE_URL=http://host.docker.internal:8080 -e DURATION=5m -e RATE=20 grafana/k6 run /scripts/traffic.js
```

Kịch bản sự cố đầy đủ (tải + lần lượt bật từng sự cố): `scripts\chaos-demo.cmd` — xem README gốc, mục "Giả lập sự cố".
