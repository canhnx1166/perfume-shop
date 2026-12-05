"use client";
import { useEffect, useState } from "react";
import ProductCard from "@/components/ProductCard";
import { api } from "@/lib/auth";
import type { ProductSummary } from "@/lib/api";

export default function WishlistPage() {
  const [items, setItems] = useState<ProductSummary[] | null>(null);
  useEffect(() => { api<ProductSummary[]>("/me/wishlist").then(setItems).catch(() => setItems([])); }, []);
  return (
    <div className="panel">
      <h1>Sản phẩm yêu thích</h1>
      {items === null && <p className="muted">Đang tải…</p>}
      {items?.length === 0 && <p className="muted">Chưa có sản phẩm nào. Bấm ♡ ở trang sản phẩm để lưu lại.</p>}
      <div className="grid five">{items?.map((p) => <ProductCard key={p.slug} p={p} />)}</div>
    </div>
  );
}
