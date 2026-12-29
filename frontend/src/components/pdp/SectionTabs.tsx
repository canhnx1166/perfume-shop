import { useEffect, useState } from "react";

/** Thanh tab dính dưới header: bấm để cuộn tới phần tương ứng, tab sáng theo phần đang xem. */
export default function SectionTabs({ tabs }: { tabs: { id: string; label: string }[] }) {
  const [cur, setCur] = useState(tabs[0]?.id);
  const ids = tabs.map((t) => t.id).join(",");
  useEffect(() => {
    const els = ids.split(",").map((id) => document.getElementById(id)).filter((e): e is HTMLElement => !!e);
    const io = new IntersectionObserver((entries) => {
      const vis = entries.filter((e) => e.isIntersecting).sort((a, b) => a.boundingClientRect.top - b.boundingClientRect.top);
      if (vis[0]) setCur(vis[0].target.id);
    }, { rootMargin: "-190px 0px -55% 0px" });
    els.forEach((e) => io.observe(e));
    return () => io.disconnect();
  }, [ids]);
  return (
    <nav className="pdp-tabs" aria-label="Các phần của trang sản phẩm">
      {tabs.map((t) => (
        <a key={t.id} href={`#${t.id}`} className={cur === t.id ? "active" : ""} aria-current={cur === t.id ? "true" : undefined}
          onClick={(e) => { e.preventDefault(); document.getElementById(t.id)?.scrollIntoView({ behavior: "smooth", block: "start" }); setCur(t.id); }}>
          {t.label}
        </a>
      ))}
    </nav>
  );
}
