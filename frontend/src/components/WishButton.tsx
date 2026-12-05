"use client";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { api } from "@/lib/auth";
import { useAuth } from "@/lib/useAuth";

export default function WishButton({ slug }: { slug: string }) {
  const user = useAuth();
  const router = useRouter();
  const [on, setOn] = useState(false);
  useEffect(() => {
    if (!user) return;
    api<string[]>("/me/wishlist/slugs").then((s) => setOn(s.includes(slug))).catch(() => {});
  }, [user, slug]);
  async function toggle() {
    if (!user) { router.push(`/dang-nhap?next=${encodeURIComponent(location.pathname)}`); return; }
    const next = !on;
    setOn(next);
    try { await api(`/me/wishlist/${slug}`, { method: next ? "PUT" : "DELETE" }); } catch { setOn(!next); }
  }
  return (
    <button type="button" className={`wish ${on ? "on" : ""}`} onClick={toggle} aria-pressed={on}>
      {on ? "♥ Đã thích" : "♡ Yêu thích"}
    </button>
  );
}
