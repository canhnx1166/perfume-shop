import Link from "next/link";
import RequireAuth from "@/components/RequireAuth";

export default function AccountLayout({ children }: { children: React.ReactNode }) {
  return (
    <RequireAuth>
      <div className="account-layout">
        <nav className="panel side-nav">
          <Link href="/tai-khoan">Hồ sơ</Link>
          <Link href="/tai-khoan/dia-chi">Địa chỉ</Link>
          <Link href="/tai-khoan/don-hang">Đơn mua</Link>
          <Link href="/tai-khoan/yeu-thich">Yêu thích</Link>
        </nav>
        <div>{children}</div>
      </div>
    </RequireAuth>
  );
}
