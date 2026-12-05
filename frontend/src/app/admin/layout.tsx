import "./admin.css";

export const metadata = { title: { default: "Quản trị", template: "%s · Quản trị Hương Lưu" }, robots: { index: false, follow: false } };

/**
 * Khu quản trị tách hẳn khỏi cửa hàng: không dùng header/footer/trang đăng nhập của cửa hàng.
 * - /admin/dang-nhap: trang đăng nhập riêng cho ADMIN/STAFF
 * - (panel)/: các trang quản trị, bọc trong AdminShell (sidebar + topbar)
 */
export default function AdminRootLayout({ children }: { children: React.ReactNode }) {
  return children;
}
