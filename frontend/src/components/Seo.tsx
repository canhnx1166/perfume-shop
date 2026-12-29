import { useEffect, useLayoutEffect } from "react";
import { useLocation } from "react-router";

const SITE_NAME = "Hương Lưu";
export const DEFAULT_TITLE = "Hương Lưu – Nước hoa chính hãng, có bản chiết";
export const DEFAULT_DESCRIPTION = "Nước hoa chính hãng, có bản chiết 10ml để thử trước khi mua chai full. Flash sale mỗi tuần, thanh toán khi nhận hàng.";

interface Props {
  title?: string;
  /** "shop" -> "%s | Hương Lưu", "admin" -> "%s · Quản trị Hương Lưu" */
  template?: "shop" | "admin";
  description?: string;
  canonical?: string;
  noindex?: boolean;
  image?: string;
}

function setMeta(attr: "name" | "property", key: string, value?: string) {
  let el = document.head.querySelector<HTMLMetaElement>(`meta[${attr}="${key}"]`);
  if (!value) { el?.remove(); return; }
  if (!el) { el = document.createElement("meta"); el.setAttribute(attr, key); document.head.appendChild(el); }
  el.content = value;
}

function setCanonical(href?: string) {
  let el = document.head.querySelector<HTMLLinkElement>('link[rel="canonical"]');
  if (!href) { el?.remove(); return; }
  if (!el) { el = document.createElement("link"); el.rel = "canonical"; document.head.appendChild(el); }
  el.href = new URL(href, location.origin).toString();
}

/**
 * Thay cho `metadata`/`generateMetadata` của Next. Chạy ở trình duyệt nên chỉ bot chạy JavaScript
 * (Googlebot) mới thấy; bot xem HTML thô (Facebook, Zalo khi chia sẻ link) chỉ thấy thẻ mặc định trong index.html.
 */
function apply({ title, template = "shop", description, canonical, noindex, image }: Props) {
  const full = !title ? (template === "admin" ? "Quản trị" : DEFAULT_TITLE)
    : template === "admin" ? `${title} · Quản trị ${SITE_NAME}` : `${title} | ${SITE_NAME}`;
  document.title = full;
  const desc = description ?? (template === "shop" ? DEFAULT_DESCRIPTION : undefined);
  setMeta("name", "description", desc);
  setMeta("name", "robots", template === "admin" ? "noindex, nofollow" : noindex ? "noindex, follow" : undefined);
  setMeta("property", "og:title", full);
  setMeta("property", "og:description", desc);
  setMeta("property", "og:image", image ? new URL(image, location.origin).toString() : undefined);
  setCanonical(canonical);
}

export default function Seo(props: Props) {
  const { title, template, description, canonical, noindex, image } = props;
  const { pathname, search } = useLocation(); // chạy lại sau SeoDefaults mỗi lần đổi URL
  // eslint-disable-next-line react-hooks/exhaustive-deps
  useEffect(() => apply(props), [title, template, description, canonical, noindex, image, pathname, search]);
  return null;
}

/**
 * Đặt lại thẻ mặc định mỗi lần đổi trang (đặt trong layout). Dùng useLayoutEffect để chạy TRƯỚC
 * useEffect của <Seo> trong trang con, nên trang nào có <Seo> riêng sẽ ghi đè mặc định.
 */
export function SeoDefaults({ template = "shop" }: { template?: "shop" | "admin" }) {
  const { pathname, search } = useLocation();
  useLayoutEffect(() => apply({ template }), [template, pathname, search]);
  return null;
}
