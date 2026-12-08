import { Outlet } from "react-router";
import Link from "@/components/Link";
import RequireAuth from "@/components/RequireAuth";

export default function AccountLayout() {
  return (
    <RequireAuth>
      <div className="account-layout">
        <nav className="panel side-nav">
          <Link href="/tai-khoan">Hồ sơ</Link>
          <Link href="/tai-khoan/dia-chi">Địa chỉ</Link>
          <Link href="/tai-khoan/don-hang">Đơn mua</Link>
          <Link href="/tai-khoan/yeu-thich">Yêu thích</Link>
        </nav>
        <div><Outlet /></div>
      </div>
    </RequireAuth>
  );
}
