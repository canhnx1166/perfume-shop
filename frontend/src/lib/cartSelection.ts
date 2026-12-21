// Món nào trong giỏ được chọn để thanh toán. Lưu các món BỎ chọn: món mới thêm mặc định được chọn.
import type { Cart } from "./cart";

const KEY = "perfume_cart_unselected";

export function unselectedSkus(): string[] {
  try {
    const v: unknown = JSON.parse(localStorage.getItem(KEY) ?? "[]");
    return Array.isArray(v) ? v.filter((x): x is string => typeof x === "string") : [];
  } catch { return []; }
}

export function saveUnselected(skus: string[]) { localStorage.setItem(KEY, JSON.stringify(skus)); }

export function selectSku(sku: string) { saveUnselected(unselectedSkus().filter((s) => s !== sku)); }

/** "Mua ngay": chỉ chọn các món này, món khác vẫn nằm trong giỏ. */
export function selectOnly(cart: Cart, skus: string[]) {
  saveUnselected(cart.items.map((i) => i.sku).filter((s) => !skus.includes(s)));
}

/** Món ngừng bán không bao giờ được chọn. */
export function selectedSkus(cart: Cart, unselected = unselectedSkus()): string[] {
  return cart.items.filter((i) => i.sellable && !unselected.includes(i.sku)).map((i) => i.sku);
}
