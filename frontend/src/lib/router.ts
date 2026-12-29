import { useMemo } from "react";
import { useLocation, useNavigate } from "react-router";

/** API giống next/navigation (push/replace/back) trên nền React Router. */
export function useRouter() {
  const navigate = useNavigate();
  return useMemo(() => ({
    push: (href: string) => navigate(href),
    replace: (href: string) => navigate(href, { replace: true }),
    back: () => navigate(-1),
  }), [navigate]);
}

export function usePathname(): string {
  return useLocation().pathname;
}
