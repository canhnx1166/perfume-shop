import { useEffect, useState } from "react";
import { api, getAuth, setAuth } from "@/lib/auth";
import PasskeyPanel from "@/components/PasskeyPanel";

interface Me { email: string; fullName: string; phone?: string; marketingConsent: boolean }

export default function ProfilePage() {
  const [me, setMe] = useState<Me | null>(null);
  const [msg, setMsg] = useState<string | null>(null);
  const [pwMsg, setPwMsg] = useState<string | null>(null);
  useEffect(() => { api<Me>("/me").then(setMe).catch(() => {}); }, []);
  if (!me) return <p className="muted">Đang tải…</p>;

  async function save(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    try {
      const u = await api<Me & { id: number; role: "CUSTOMER" }>("/me", { method: "PUT", json: {
        fullName: f.get("fullName"), phone: f.get("phone") || null, marketingConsent: f.get("consent") === "on" } });
      const a = getAuth();
      if (a) setAuth({ ...a, user: { ...a.user, fullName: u.fullName, phone: u.phone } });
      setMe(u); setMsg("Đã lưu");
    } catch (e) { setMsg((e as Error).message); }
  }
  async function changePw(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const f = new FormData(form);
    try {
      await api("/me/password", { method: "POST", json: { currentPassword: f.get("current"), newPassword: f.get("next") } });
      setPwMsg("Đã đổi mật khẩu. Các thiết bị khác sẽ bị đăng xuất."); form.reset();
    } catch (e) { setPwMsg((e as Error).message); }
  }
  return (
    <>
      <form className="panel form" onSubmit={save}>
        <h1>Hồ sơ của tôi</h1>
        <label>Email<input value={me.email} disabled /></label>
        <label>Họ tên<input name="fullName" defaultValue={me.fullName} required maxLength={120} /></label>
        <label>Số điện thoại<input name="phone" defaultValue={me.phone ?? ""} pattern="^(0|\+84)[0-9]{9}$" /></label>
        <label className="check"><input type="checkbox" name="consent" defaultChecked={me.marketingConsent} /> Nhận email ưu đãi</label>
        {msg && <p className="small">{msg}</p>}
        <button className="primary">Lưu</button>
      </form>
      <form className="panel form" onSubmit={changePw}>
        <h2>Đổi mật khẩu</h2>
        <label>Mật khẩu hiện tại<input name="current" type="password" required autoComplete="current-password" /></label>
        <label>Mật khẩu mới<input name="next" type="password" required minLength={8} autoComplete="new-password" /></label>
        {pwMsg && <p className="small">{pwMsg}</p>}
        <button className="outline">Đổi mật khẩu</button>
      </form>
      <PasskeyPanel />
    </>
  );
}
