import Link from "@/components/Link";
import Seo from "@/components/Seo";

export default function NotFoundPage() {
  return <div><Seo title="Không tìm thấy trang" noindex /><h1>Không tìm thấy trang</h1><Link href="/">Về trang chủ</Link></div>;
}
