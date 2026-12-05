import type { Metadata } from "next";
import { SITE_URL } from "@/lib/api";
import "./globals.css";

export const metadata: Metadata = {
  metadataBase: new URL(SITE_URL),
  title: { default: "Hương Lưu – Nước hoa chính hãng, có bản chiết", template: "%s | Hương Lưu" },
  description: "Nước hoa chính hãng, có bản chiết 10ml để thử trước khi mua chai full. Flash sale mỗi tuần, thanh toán khi nhận hàng.",
};

const orgJsonLd = { "@context": "https://schema.org", "@type": "Organization", name: "Hương Lưu", url: SITE_URL };

/** Layout gốc chỉ có html/body. Cửa hàng dùng app/(shop)/layout.tsx, quản trị dùng app/admin/layout.tsx. */
export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="vi">
      <body>
        {children}
        <script type="application/ld+json" dangerouslySetInnerHTML={{ __html: JSON.stringify(orgJsonLd) }} />
      </body>
    </html>
  );
}
