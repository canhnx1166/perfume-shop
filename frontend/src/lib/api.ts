// Kiểu dữ liệu khớp với DTO của Spring Boot API
export type Gender = "MALE" | "FEMALE" | "UNISEX";
export type Concentration = "PARFUM" | "EDP" | "EDT" | "EDC";
export type VariantType = "FULL" | "DECANT" | "TESTER";
export type OrderStatus = "NEW" | "PENDING_PAYMENT" | "CONFIRMED" | "SHIPPING" | "DELIVERED" | "CANCELLED";

export interface ProductSummary {
  id: number; slug: string; name: string; brandName: string; brandSlug: string;
  concentration: Concentration; gender: Gender;
  minPrice?: number; maxPrice?: number; listMinPrice?: number; onFlashSale: boolean; inStock: boolean;
  imageUrl?: string; imageAlt?: string; soldCount: number; ratingAvg?: number; ratingCount: number;
}
export interface Page<T> { content: T[]; page: number; size: number; totalElements: number; totalPages: number }
export interface Brand { id: number; name: string; slug: string; country?: string; logoUrl?: string }
export interface Category { id: number; parentId?: number; name: string; slug: string }
export interface Note { id: number; name: string; slug: string }
export interface Variant {
  sku: string; volumeMl: number; type: VariantType; price: number; compareAtPrice?: number; available: number;
  flashPrice?: number; flashEndsAt?: string; flashRemaining?: number;
}
export interface ProductDetail {
  slug: string; name: string; brand: Brand; concentration: Concentration; gender: Gender;
  launchYear?: number; perfumer?: string; description?: string; seoTitle?: string; seoDescription?: string;
  updatedAt?: string; soldCount: number; ratingAvg?: number; ratingCount: number; categoryName?: string; categorySlug?: string;
  variants: Variant[]; notes: { name: string; slug: string; layer: "TOP" | "MIDDLE" | "BASE" }[];
  images: { url: string; altText: string; width?: number; height?: number }[];
}
export interface Banner { id: number; title: string; subtitle?: string; imageUrl?: string; linkUrl?: string; bgColor?: string }
export interface FlashItem {
  sku: string; productName: string; productSlug: string; brandName: string; brandSlug: string; volumeMl: number;
  variantType: VariantType; imageUrl?: string; price: number; salePrice: number; quota: number; soldQty: number;
}
export interface FlashSale { id: number; name: string; startsAt: string; endsAt: string; items: FlashItem[] }
export interface PublicCoupon { code: string; description?: string; type: "PERCENT" | "FIXED"; value: number; minSubtotal: number; maxDiscount?: number; endsAt?: string }

/** Gọi API từ server component (SSR). */
const SERVER_API = process.env.API_URL ?? "http://localhost:8080";

export async function serverGet<T>(path: string, revalidate = 60): Promise<{ status: number; data?: T; location?: string }> {
  let res: Response;
  try {
    res = await fetch(`${SERVER_API}/api/v1${path}`, { next: { revalidate }, redirect: "manual" });
  } catch {
    return { status: 503 }; // API chưa chạy (vd. lúc build image) -> trang vẫn render, không làm hỏng build
  }
  if (res.status === 301) {
    const body = (await res.json()) as { redirectSlug: string };
    return { status: 301, location: body.redirectSlug };
  }
  if (!res.ok || res.status === 204) return { status: res.status };
  return { status: res.status, data: (await res.json()) as T };
}

export const formatVnd = (n?: number | null) =>
  n == null ? "" : new Intl.NumberFormat("vi-VN", { maximumFractionDigits: 0 }).format(n) + "₫";

export const compactNumber = (n: number) =>
  n >= 1000 ? `${(n / 1000).toFixed(n >= 10000 ? 0 : 1).replace(".", ",")}k` : String(n);

export const discountPercent = (price?: number, list?: number) =>
  price != null && list != null && list > price ? Math.round((1 - price / list) * 100) : 0;

export const GENDER_LABEL: Record<Gender, string> = { MALE: "Nam", FEMALE: "Nữ", UNISEX: "Unisex" };
export const TYPE_LABEL: Record<VariantType, string> = { FULL: "Chai full", DECANT: "Chiết", TESTER: "Tester" };
export const STATUS_LABEL: Record<OrderStatus, string> = {
  NEW: "Chờ xác nhận", PENDING_PAYMENT: "Chờ thanh toán", CONFIRMED: "Chờ lấy hàng",
  SHIPPING: "Đang giao", DELIVERED: "Đã giao", CANCELLED: "Đã hủy",
};
export const SITE_URL = process.env.NEXT_PUBLIC_SITE_URL ?? "http://localhost:3000";
