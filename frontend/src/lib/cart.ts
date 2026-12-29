// Giỏ hàng: chỉ giữ cartId (UUID) trong localStorage, dữ liệu thật nằm ở API.
import { selectSku } from "./cartSelection";
import { track } from "./track";

const KEY = "perfume_cart_id";

export interface CartLine {
  sku: string; name: string; productSlug: string; brandSlug: string; imageUrl?: string;
  unitPrice: number; listPrice: number; flashSale: boolean; qty: number; available: number; sellable: boolean; lineTotal: number;
}
/** Một SKU có thể có 2 dòng: phần được giá deal (có dealName) và phần giá thường. */
export interface QuoteLine {
  sku: string; name: string; imageUrl?: string; unitPrice: number; listPrice: number; flashSale: boolean; dealName?: string;
  qty: number; available: number; lineTotal: number;
}
export interface Quote {
  items: QuoteLine[]; subtotal: number; discount: number; couponCode?: string; couponError?: string;
  shippingFee: number; total: number; freeShippingThreshold: number;
}
export interface Cart { cartId: string; items: CartLine[]; subtotal: number; totalQty: number }

async function json<T>(res: Response): Promise<T> {
  if (!res.ok) {
    const p = await res.json().catch(() => ({}));
    throw new Error(p.detail ?? `Lỗi ${res.status}`);
  }
  return res.json() as Promise<T>;
}

export async function getOrCreateCartId(): Promise<string> {
  const existing = localStorage.getItem(KEY);
  if (existing) {
    const res = await fetch(`/api/v1/cart/${existing}`);
    if (res.ok) return existing;
  }
  const cart = await json<Cart>(await fetch("/api/v1/cart", { method: "POST" }));
  localStorage.setItem(KEY, cart.cartId);
  return cart.cartId;
}

export async function loadCart(): Promise<Cart | null> {
  const id = localStorage.getItem(KEY);
  if (!id) return null;
  const res = await fetch(`/api/v1/cart/${id}`);
  return res.ok ? res.json() : null;
}

const changed = () => window.dispatchEvent(new Event("cart-changed"));

export async function addToCart(sku: string, qty: number): Promise<Cart> {
  const id = await getOrCreateCartId();
  const cart = await json<Cart>(await fetch(`/api/v1/cart/${id}/items`, {
    method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ sku, qty }),
  }));
  selectSku(sku);
  changed();
  track("ADD_TO_CART");
  return cart;
}

export async function setQty(sku: string, qty: number): Promise<Cart> {
  const id = localStorage.getItem(KEY)!;
  const cart = await json<Cart>(await fetch(`/api/v1/cart/${id}/items/${encodeURIComponent(sku)}`, {
    method: "PATCH", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ qty }),
  }));
  changed();
  return cart;
}

export async function removeItem(sku: string): Promise<Cart> {
  const id = localStorage.getItem(KEY)!;
  const cart = await json<Cart>(await fetch(`/api/v1/cart/${id}/items/${encodeURIComponent(sku)}`, { method: "DELETE" }));
  changed();
  return cart;
}

export function cartId(): string | null { return localStorage.getItem(KEY); }
export function cartChanged() { changed(); }
