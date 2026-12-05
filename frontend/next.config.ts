import type { NextConfig } from "next";

const API_URL = process.env.API_URL ?? "http://localhost:8080";

const nextConfig: NextConfig = {
  output: "standalone",
  // Cho phép chạy song song nhiều `next dev` (vd. cổng 3001) bằng thư mục build riêng
  distDir: process.env.NEXT_DIST_DIR || ".next",
  // Trình duyệt gọi /api/v1/* cùng domain -> Next chuyển tiếp sang Spring, không cần mở CORS
  async rewrites() {
    return [
      { source: "/api/v1/:path*", destination: `${API_URL}/api/v1/:path*` },
      { source: "/uploads/:path*", destination: `${API_URL}/uploads/:path*` },
    ];
  },
};

export default nextConfig;
