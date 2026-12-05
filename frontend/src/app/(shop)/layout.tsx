import ShopChrome from "@/components/ShopChrome";

/** Layout riêng cho các trang cửa hàng (URL không đổi vì (shop) là route group). */
export default function ShopLayout({ children }: { children: React.ReactNode }) {
  return <ShopChrome>{children}</ShopChrome>;
}
