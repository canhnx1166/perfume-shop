import { defineConfig, loadEnv } from "vite";
import react from "@vitejs/plugin-react";
import { fileURLToPath, URL } from "node:url";

/**
 * Dev server thay cho next dev. Trình duyệt gọi /api/v1/* cùng domain, Vite chuyển tiếp sang Spring
 * nên không cần mở CORS. Khi chạy Docker, nginx (nginx.conf) làm đúng việc này.
 *   API_URL    backend Spring (mặc định http://localhost:8080)
 *   MEDIA_URL  ảnh trên MinIO khi STORAGE_TYPE=s3
 *   PORT       cổng dev (mặc định 3000)
 */
export default defineConfig(({ mode }) => {
  const env = { ...loadEnv(mode, process.cwd(), ""), ...process.env };
  const api = env.API_URL ?? "http://localhost:8080";
  const media = env.MEDIA_URL ?? "http://localhost:9000/perfume-images";
  const proxy = {
    "/api/v1": { target: api, changeOrigin: true },
    "/uploads": { target: api, changeOrigin: true },
    // sitemap.xml và robots.txt do backend sinh (cần dữ liệu sản phẩm + SITE_URL)
    "/sitemap.xml": { target: api, changeOrigin: true, rewrite: () => "/api/v1/seo/sitemap.xml" },
    "/robots.txt": { target: api, changeOrigin: true, rewrite: () => "/api/v1/seo/robots.txt" },
    "/media": { target: media, changeOrigin: true, rewrite: (p: string) => p.replace(/^\/media/, "") },
  };
  const port = Number(env.PORT ?? 3000);
  return {
    plugins: [react()],
    resolve: { alias: { "@": fileURLToPath(new URL("./src", import.meta.url)) } },
    server: { port, strictPort: true, proxy },
    preview: { port, strictPort: true, proxy },
    build: { outDir: "dist", sourcemap: false },
  };
});
