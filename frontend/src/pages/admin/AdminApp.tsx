import { lazy, Suspense } from "react";
import { Outlet, Route, Routes } from "react-router";
import AdminShell from "@/components/AdminShell";
import { SeoDefaults } from "@/components/Seo";
import AdminLoginPage from "./AdminLoginPage";
import DashboardPage from "./DashboardPage";
import "@/styles/admin.css";

/**
 * Khu quản trị (/admin/*), tải thành chunk riêng kèm admin.css nên khách mua hàng không phải tải.
 * Tách hẳn khỏi cửa hàng: không dùng header/footer của cửa hàng.
 *  - /admin/dang-nhap: trang đăng nhập riêng cho ADMIN/STAFF
 *  - còn lại: bọc trong AdminShell (sidebar + topbar)
 */
const ProductsPage = lazy(() => import("./ProductsPage"));
const ProductNewPage = lazy(() => import("./ProductNewPage"));
const ProductEditPage = lazy(() => import("./ProductEditPage"));
const BrandsPage = lazy(() => import("./BrandsPage"));
const CategoriesPage = lazy(() => import("./CategoriesPage"));
const InventoryPage = lazy(() => import("./InventoryPage"));
const OrdersPage = lazy(() => import("./OrdersPage"));
const PromotionsPage = lazy(() => import("./PromotionsPage"));
const BannersPage = lazy(() => import("./BannersPage"));
const ReviewsPage = lazy(() => import("./ReviewsPage"));
const ChaosPage = lazy(() => import("./ChaosPage"));

function Panel() {
  return <AdminShell><Suspense fallback={<p className="muted">Đang tải…</p>}><Outlet /></Suspense></AdminShell>;
}

export default function AdminApp() {
  return (
    <>
      <SeoDefaults template="admin" />
      <Routes>
        <Route path="dang-nhap" element={<AdminLoginPage />} />
        <Route element={<Panel />}>
          <Route index element={<DashboardPage />} />
          <Route path="san-pham" element={<ProductsPage />} />
          <Route path="san-pham/moi" element={<ProductNewPage />} />
          <Route path="san-pham/:id" element={<ProductEditPage />} />
          <Route path="thuong-hieu" element={<BrandsPage />} />
          <Route path="danh-muc" element={<CategoriesPage />} />
          <Route path="kho" element={<InventoryPage />} />
          <Route path="don-hang" element={<OrdersPage />} />
          <Route path="khuyen-mai" element={<PromotionsPage />} />
          <Route path="banner" element={<BannersPage />} />
          <Route path="danh-gia" element={<ReviewsPage />} />
          <Route path="gia-lap-su-co" element={<ChaosPage />} />
          <Route path="*" element={<div className="panel"><h1>Không tìm thấy trang</h1></div>} />
        </Route>
      </Routes>
    </>
  );
}
