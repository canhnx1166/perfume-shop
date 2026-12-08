/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** Địa chỉ công khai của backend, dùng cho link Swagger trong trang quản trị. */
  readonly VITE_API_PUBLIC_URL?: string;
  /** Dashboard Grafana ở trang "Giả lập sự cố". */
  readonly VITE_GRAFANA_URL?: string;
  /** Domain chính thức của web (canonical, JSON-LD). Mặc định là domain đang mở. */
  readonly VITE_SITE_URL?: string;
}
interface ImportMeta { readonly env: ImportMetaEnv }
