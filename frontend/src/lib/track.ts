// Thống kê truy cập ẩn danh cho trang Tổng quan quản trị (bảng site_events).
// Không cookie, không IP: chỉ một UUID ngẫu nhiên trong localStorage + cờ phiên trong sessionStorage.
// Lỗi mạng bị bỏ qua, không bao giờ làm hỏng trang của khách.
const VID = "perfume_vid";
const SESSION = "perfume_session_started";

export type TrackType = "SESSION_START" | "PAGE_VIEW" | "PRODUCT_VIEW" | "ADD_TO_CART" | "BEGIN_CHECKOUT";

function visitorId(): string | null {
  try {
    let v = localStorage.getItem(VID);
    if (!v) { v = crypto.randomUUID(); localStorage.setItem(VID, v); }
    return v;
  } catch { return null; }
}

export function track(type: TrackType, extra: { productSlug?: string; referrer?: string; utmSource?: string; utmMedium?: string } = {}) {
  const v = visitorId();
  if (!v || location.pathname.startsWith("/admin")) return;
  const body = JSON.stringify({ visitorId: v, type, path: location.pathname.slice(0, 300), ...extra });
  fetch("/api/v1/track", { method: "POST", headers: { "Content-Type": "application/json" }, body, keepalive: true }).catch(() => {});
}

/** Gọi mỗi lần đổi trang. Lần đầu trong phiên gửi thêm SESSION_START kèm referrer ngoài site + utm để phân loại nguồn. */
export function trackPageView() {
  try {
    if (!sessionStorage.getItem(SESSION)) {
      sessionStorage.setItem(SESSION, "1");
      const u = new URLSearchParams(location.search);
      let referrer: string | undefined;
      try { if (document.referrer && new URL(document.referrer).host !== location.host) referrer = document.referrer.slice(0, 500); } catch { /* bỏ qua */ }
      track("SESSION_START", { referrer, utmSource: u.get("utm_source")?.slice(0, 80) ?? undefined, utmMedium: u.get("utm_medium")?.slice(0, 80) ?? undefined });
    }
  } catch { /* sessionStorage bị chặn */ }
  track("PAGE_VIEW");
}
