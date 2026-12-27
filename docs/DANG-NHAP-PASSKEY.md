# Đăng nhập bằng vân tay/khuôn mặt (Passkey)

## Thử trên máy

1. Khởi động lại backend. Flyway chạy `V14__passkeys.sql`: thêm 3 bảng mới, không sửa bảng cũ.
2. Mở `http://localhost:3000` (không dùng `127.0.0.1`, Passkey không nhận địa chỉ IP), đăng nhập bằng mật khẩu.
3. Vào **Tài khoản → Hồ sơ**, kéo xuống khung Passkey, nhập mật khẩu, bấm **Thêm Passkey** và quét vân tay/khuôn mặt/PIN.
   Máy Windows cần bật Windows Hello (Settings → Accounts → Sign-in options).
4. Đăng xuất, ở trang đăng nhập bấm **Dùng vân tay/khuôn mặt**. Trang `/admin/dang-nhap` cũng có nút này.

Mật khẩu vẫn dùng được như cũ.

## Luồng code

| Bước | API | Code |
|---|---|---|
| Xin challenge để thêm Passkey (hỏi lại mật khẩu) | `POST /api/v1/me/passkeys/options` | `PasskeyService.startRegistration` |
| Gửi khóa công khai lên lưu | `POST /api/v1/me/passkeys` | `finishRegistration` |
| Xin challenge để đăng nhập (không cần email) | `POST /api/v1/auth/passkey/options` | `startLogin` |
| Gửi chữ ký, nhận JWT + refresh token như đăng nhập thường | `POST /api/v1/auth/passkey/login` | `finishLogin` → `TokenService.issue` |
| Xem, xóa | `GET`, `DELETE /api/v1/me/passkeys` | `list`, `delete` |

Trình duyệt: `frontend/src/lib/passkey.ts` (gọi `navigator.credentials`), `components/PasskeyPanel.tsx` (khung ở trang Hồ sơ).

- **Vì sao không dùng `http.webAuthn()` có sẵn:** nó giữ challenge và trạng thái đăng nhập trong session, còn API này stateless
  và trả JWT. Phần khó (kiểm chữ ký, origin, bộ đếm) vẫn là của Spring Security (`Webauthn4JRelyingPartyOperations`),
  shop chỉ tự lưu challenge vào bảng `passkey_challenges`, dùng một lần, hết hạn sau 5 phút.
- **Vì sao hỏi lại mật khẩu khi thêm:** token đang nằm ở `localStorage`. Nếu không hỏi, ai lấy được token có thể gắn Passkey
  của họ vào tài khoản và vẫn vào được sau khi chủ đổi mật khẩu.

## Khi đưa lên tên miền thật

- Bắt buộc HTTPS, và đặt `SITE_URL=https://ten-mien-cua-ban` (hoặc `PASSKEY_ORIGINS` nếu có nhiều địa chỉ, cách nhau dấu phẩy).
- Passkey gắn với tên miền: cái tạo ở `localhost` không dùng được ở đó. Nếu có thể chạy cả `www.shop.vn` lẫn `shop.vn`,
  đặt `PASSKEY_RP_ID=shop.vn` ngay từ đầu, vì đổi sau này là mọi khách phải tạo lại Passkey.

## Giới hạn hiện tại

- Đổi mật khẩu không xóa Passkey đã có. Nghi bị lộ tài khoản thì phải tự xóa ở khung Passkey.
- Chưa gửi email báo khi tài khoản được thêm Passkey mới.
- Xóa ở shop không xóa bản lưu trên thiết bị, thiết bị vẫn gợi ý nhưng server từ chối.
