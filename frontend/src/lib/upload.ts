"use client";
import { api } from "@/lib/auth";

/** Tải 1 ảnh lên backend (JPG/PNG/WebP/GIF, tối đa 5 MB). Trả về URL dạng /uploads/products/<uuid>.<ext>. */
export async function uploadImage(file: File): Promise<string> {
  const fd = new FormData();
  fd.append("file", file);
  const r = await api<{ url: string }>("/admin/uploads/images", { method: "POST", body: fd });
  return r.url;
}
