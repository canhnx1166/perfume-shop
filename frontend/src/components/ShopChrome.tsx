import Link from "@/components/Link";
import Header from "@/components/Header";

/** Khung giao diện cửa hàng: header (tìm kiếm, giỏ hàng) + footer. Trang quản trị KHÔNG dùng khung này. */
export default function ShopChrome({ children }: { children: React.ReactNode }) {
  return (
    <>
      <Header />
      <main className="container">{children}</main>
      <footer className="site-footer">
        <div className="container footer-grid">
          <div><h4>Hương Lưu</h4><p className="muted small">Nước hoa chính hãng, có hóa đơn nhập. Bản chiết 10ml đóng tại shop.</p></div>
          <div><h4>Mua sắm</h4><Link href="/tim-kiem?type=DECANT">Bản chiết</Link><Link href="/tim-kiem?flashSale=true">Flash sale</Link><Link href="/don-hang">Tra cứu đơn</Link></div>
          <div><h4>Hỗ trợ</h4><span className="muted small">Thanh toán khi nhận hàng (COD)</span><span className="muted small">Miễn phí giao từ 1.000.000₫</span><a className="muted small" href="/images/CREDITS.md" target="_blank" rel="noreferrer">Nguồn ảnh minh họa</a></div>
        </div>
        <p className="container muted small">© {new Date().getFullYear()} Hương Lưu</p>
      </footer>
    </>
  );
}
