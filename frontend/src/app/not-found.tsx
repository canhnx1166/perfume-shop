import Link from "next/link";
import ShopChrome from "@/components/ShopChrome";

export default function NotFound() {
  return <ShopChrome><div><h1>Không tìm thấy trang</h1><Link href="/">Về trang chủ</Link></div></ShopChrome>;
}
