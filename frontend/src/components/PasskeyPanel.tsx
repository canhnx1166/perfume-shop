import { useEffect, useState } from "react";
import { api } from "@/lib/auth";
import { addPasskey, deviceName, passkeyError, passkeySupported, type Passkey } from "@/lib/passkey";

const day = (s: string) => new Date(s).toLocaleDateString("vi-VN");

/** Thêm/xóa Passkey của tài khoản đang đăng nhập. */
export default function PasskeyPanel() {
  const [list, setList] = useState<Passkey[] | null>(null);
  const [msg, setMsg] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  useEffect(() => { api<Passkey[]>("/me/passkeys").then(setList).catch((e) => setErr((e as Error).message)); }, []);

  async function run(action: () => Promise<Passkey[]>, done: string) {
    setBusy(true); setMsg(null); setErr(null);
    try { setList(await action()); setMsg(done); return true; }
    catch (e) { setErr(passkeyError(e)); return false; }
    finally { setBusy(false); }
  }
  async function add(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const f = new FormData(form);
    if (await run(() => addPasskey(String(f.get("password")), String(f.get("label"))),
      "Đã thêm Passkey. Lần sau bạn có thể đăng nhập bằng vân tay/khuôn mặt.")) form.reset();
  }
  function remove(p: Passkey) {
    if (!confirm(`Xóa Passkey "${p.label}"? Thiết bị đó sẽ phải đăng nhập bằng mật khẩu.`)) return;
    void run(() => api<Passkey[]>(`/me/passkeys/${encodeURIComponent(p.id)}`, { method: "DELETE" }),
      "Đã xóa khỏi shop. Bạn có thể xóa nốt mục đã lưu trong phần quản lý mật khẩu của thiết bị.");
  }

  return (
    <section className="panel form" aria-labelledby="passkey-title">
      <h2 id="passkey-title">Đăng nhập bằng vân tay/khuôn mặt (Passkey)</h2>
      <p className="muted small">Vân tay và khuôn mặt không rời khỏi thiết bị của bạn, shop chỉ lưu khóa công khai. Mật khẩu vẫn dùng được như cũ.</p>
      {list?.length === 0 && <p className="muted">Chưa có Passkey nào.</p>}
      {list?.map((p) => (
        <div key={p.id} className="addr-item">
          <div><b>{p.label}</b><br />
            <span className="muted small">Thêm ngày {day(p.createdAt)}, {p.lastUsedAt ? `dùng gần nhất ${day(p.lastUsedAt)}` : "chưa dùng lần nào"}</span></div>
          <button type="button" className="link danger" disabled={busy} onClick={() => remove(p)}>Xóa</button>
        </div>
      ))}
      {passkeySupported() ? (
        <form className="form" onSubmit={add}>
          <label>Tên thiết bị<input name="label" defaultValue={deviceName()} required maxLength={60} /></label>
          <label>Nhập mật khẩu để xác nhận<input name="password" type="password" required autoComplete="current-password" /></label>
          <button className="outline" disabled={busy}>{busy ? "Đang chờ thiết bị…" : "Thêm Passkey"}</button>
        </form>
      ) : <p className="small">Trình duyệt này không hỗ trợ Passkey, hoặc trang không chạy trên HTTPS/localhost.</p>}
      {msg && <p className="small" role="status">{msg}</p>}
      {err && <p className="error" role="alert">{err}</p>}
    </section>
  );
}
