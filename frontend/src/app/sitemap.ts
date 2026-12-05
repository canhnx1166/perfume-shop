import type { MetadataRoute } from "next";
import { SITE_URL, serverGet } from "@/lib/api";


export const dynamic = "force-dynamic";

export default async function sitemap(): Promise<MetadataRoute.Sitemap> {
  const r = await serverGet<{ type: string; path: string; updatedAt: string }[]>("/seo/sitemap-data", 3600);
  const entries = (r.data ?? []).filter((e) => e.type === "product");
  return [
    { url: SITE_URL, changeFrequency: "daily", priority: 1 },
    ...entries.map((e) => ({ url: `${SITE_URL}${e.path}`, lastModified: e.updatedAt, priority: 0.8 })),
  ];
}
