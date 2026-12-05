"use client";
import { useEffect, useState } from "react";
import OrderCard, { type OrderView } from "@/components/OrderCard";

export default function OrderLookup() {
  const [code, setCode] = useState("");
  const [order, setOrder] = useState<OrderView | null>(null);
  const [err, setErr] = useState<string | null>(null);
  useEffect(() => { setCode(new URLSearchParams(location.search).get("code") ?? ""); }, []);

  async function submit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    setErr(null); setOrder(null);
    const res = await fetch(`/api/v1/orders/${encodeURIComponent(String(f.get("code")).trim())}?phone=${encodeURIComponent(String(f.get("phone")))}`);
    if (res.ok) setOrder(await res.json()); else setErr("Không tìm thấy đơn với mã và số điện thoại này.");
  }
  return (
    <div>
      <form onSubmit={submit} className="panel row gap wrap">
        <h1 className="grow">Tra cứu đơn hàng</h1>
        <input name="code" placeholder="Mã đơn (PS…)" required value={code} onChange={(e) => setCode(e.target.value.toUpperCase())} />
        <input name="phone" placeholder="Số điện thoại đặt hàng" required />
        <button className="primary">Tra cứu</button>
      </form>
      {err && <p className="error">{err}</p>}
      {order && <OrderCard o={order} />}
    </div>
  );
}
