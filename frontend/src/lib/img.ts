/**
 * Ảnh upload được backend tạo 3 kích thước: <uuid>-160 / -600 / -1200 (.jpg|.png).
 * Đổi URL sang kích thước phù hợp chỗ hiển thị; ảnh cũ hoặc ảnh ngoài (không theo mẫu) giữ nguyên.
 */
export type ImgSize = 160 | 600 | 1200;

const VARIANT = /-(160|600|1200)\.(jpg|png)$/;

export function imgSize(url: string | null | undefined, size: ImgSize): string | undefined {
  if (!url) return undefined;
  return VARIANT.test(url) ? url.replace(VARIANT, `-${size}.$2`) : url;
}
