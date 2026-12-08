import { useEffect, useState } from "react";

export interface ApiResult<T> { loading: boolean; status: number; data?: T }

/** GET /api/v1{path} công khai (không cần đăng nhập). status 0 = đang tải, 503 = không kết nối được API. */
export async function getJson<T>(path: string, signal?: AbortSignal): Promise<{ status: number; data?: T; url?: string }> {
  let res: Response;
  try {
    res = await fetch(`/api/v1${path}`, { signal });
  } catch (e) {
    if ((e as Error).name === "AbortError") throw e;
    return { status: 503 };
  }
  if (!res.ok || res.status === 204) return { status: res.status };
  return { status: res.status, data: (await res.json()) as T, url: res.url };
}

/** Tải dữ liệu khi path đổi; bỏ kết quả cũ nếu path đổi giữa chừng. path = null để bỏ qua. */
export function useApi<T>(path: string | null): ApiResult<T> {
  const [state, setState] = useState<ApiResult<T> & { path: string | null }>({ loading: true, status: 0, path });
  useEffect(() => {
    if (path == null) return;
    const ctrl = new AbortController();
    setState((s) => ({ ...s, loading: true, path }));
    getJson<T>(path, ctrl.signal)
      .then((r) => setState({ loading: false, status: r.status, data: r.data, path }))
      .catch(() => {});
    return () => ctrl.abort();
  }, [path]);
  // Khi path vừa đổi mà effect chưa chạy, không trả dữ liệu của path cũ
  return state.path === path ? state : { loading: true, status: 0 };
}
