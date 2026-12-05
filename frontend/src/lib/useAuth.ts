"use client";
import { useEffect, useState } from "react";
import { getAuth, type AuthUser } from "./auth";

/** user = undefined khi chưa đọc xong localStorage (tránh nháy giao diện), null khi chưa đăng nhập. */
export function useAuth(): AuthUser | null | undefined {
  const [user, setUser] = useState<AuthUser | null | undefined>(undefined);
  useEffect(() => {
    const read = () => setUser(getAuth()?.user ?? null);
    read();
    window.addEventListener("auth-changed", read);
    window.addEventListener("storage", read);
    return () => { window.removeEventListener("auth-changed", read); window.removeEventListener("storage", read); };
  }, []);
  return user;
}
