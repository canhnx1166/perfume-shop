import { lazy, Suspense, useEffect } from "react";
import { Outlet, Route, Routes, useLocation } from "react-router";
import { SeoDefaults } from "@/components/Seo";
import { trackPageView } from "@/lib/track";
import ShopChrome from "@/components/ShopChrome";
import AccountLayout from "@/pages/shop/account/AccountLayout";
import HomePage from "@/pages/shop/HomePage";
import NotFoundPage from "@/pages/shop/NotFoundPage";
import ProductPage from "@/pages/shop/ProductPage";
import SearchPage from "@/pages/shop/SearchPage";

// Trang ít vào hơn tách thành chunk riêng, tải khi cần
const CartPage = lazy(() => import("@/pages/shop/CartPage"));
const CheckoutPage = lazy(() => import("@/pages/shop/CheckoutPage"));
const PaymentResultPage = lazy(() => import("@/pages/shop/PaymentResultPage"));
const LoginPage = lazy(() => import("@/pages/shop/LoginPage"));
const RegisterPage = lazy(() => import("@/pages/shop/RegisterPage"));
const OrderLookupPage = lazy(() => import("@/pages/shop/OrderLookupPage"));
const ProfilePage = lazy(() => import("@/pages/shop/account/ProfilePage"));
const AddressesPage = lazy(() => import("@/pages/shop/account/AddressesPage"));
const AccountOrdersPage = lazy(() => import("@/pages/shop/account/OrdersPage"));
const WishlistPage = lazy(() => import("@/pages/shop/account/WishlistPage"));

// Khu quản trị: chunk riêng (kèm admin.css), khách mua hàng không phải tải
const AdminApp = lazy(() => import("@/pages/admin/AdminApp"));

const loading = <p className="muted">Đang tải…</p>;

/** Cuộn lên đầu khi đổi trang (Next làm sẵn, React Router thì không). Giữ vị trí khi chỉ đổi #hash. */
function ScrollToTop() {
  const { pathname, search } = useLocation();
  useEffect(() => { window.scrollTo(0, 0); }, [pathname, search]);
  // Thống kê truy cập ẩn danh (trang quản trị không tính)
  useEffect(() => { trackPageView(); }, [pathname]);
  return null;
}

function ShopLayout() {
  return <ShopChrome><SeoDefaults /><Suspense fallback={loading}><Outlet /></Suspense></ShopChrome>;
}

export default function App() {
  return (
    <>
      <ScrollToTop />
      <Routes>
        <Route element={<ShopLayout />}>
          <Route index element={<HomePage />} />
          <Route path="nuoc-hoa/:brand/:slug" element={<ProductPage />} />
          <Route path="tim-kiem" element={<SearchPage />} />
          <Route path="gio-hang" element={<CartPage />} />
          <Route path="thanh-toan" element={<CheckoutPage />} />
          <Route path="thanh-toan/ket-qua" element={<PaymentResultPage />} />
          <Route path="dang-nhap" element={<LoginPage />} />
          <Route path="dang-ky" element={<RegisterPage />} />
          <Route path="don-hang" element={<OrderLookupPage />} />
          <Route path="tai-khoan" element={<AccountLayout />}>
            <Route index element={<ProfilePage />} />
            <Route path="dia-chi" element={<AddressesPage />} />
            <Route path="don-hang" element={<AccountOrdersPage />} />
            <Route path="yeu-thich" element={<WishlistPage />} />
          </Route>
          <Route path="*" element={<NotFoundPage />} />
        </Route>
        <Route path="admin/*" element={<Suspense fallback={loading}><AdminApp /></Suspense>} />
      </Routes>
    </>
  );
}
