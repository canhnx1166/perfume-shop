import type { AnchorHTMLAttributes, Ref } from "react";
import { Link as RouterLink } from "react-router";

type Props = Omit<AnchorHTMLAttributes<HTMLAnchorElement>, "href"> & { href: string; replace?: boolean; ref?: Ref<HTMLAnchorElement> };

/** Giữ API `href` như next/link để các trang không phải đổi; bên dưới là Link của React Router (chuyển trang không tải lại). */
export default function Link({ href, ...rest }: Props) {
  return <RouterLink to={href} {...rest} />;
}
