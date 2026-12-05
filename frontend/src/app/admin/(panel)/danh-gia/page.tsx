"use client";
import { useEffect, useState } from "react";
import { api } from "@/lib/auth";
import { Alerts, Card, EmptyState, PageHeader } from "@/components/admin/ui";
import Stars from "@/components/Stars";

interface R { id: number; productName: string; author: string; rating: number; content?: string; approved: boolean; createdAt: string }

export default function AdminReviews() {
  const [list, setList] = useState<R[]>([]);
  const [err, setErr] = useState<string | null>(null);
  const load = () => api<R[]>("/admin/reviews").then(setList).catch((e) => setErr(e.message));
  useEffect(() => { load(); }, []);
  async function toggle(r: R) {
    try { await api(`/admin/reviews/${r.id}`, { method: "PATCH", json: { approved: !r.approved } }); load(); }
    catch (e) { setErr((e as Error).message); }
  }
  return (
    <div>
      <PageHeader title="Đánh giá sản phẩm" description="Chỉ khách đã nhận hàng mới đánh giá được. Ẩn đánh giá vi phạm (spam, xúc phạm); không nên ẩn chỉ vì điểm thấp." />
      <Alerts err={err} />
      <Card title={`Tất cả đánh giá (${list.length})`} flush>
        {list.length === 0 ? <EmptyState title="Chưa có đánh giá" /> : (
          <div className="table-wrap"><table className="table">
            <thead><tr><th>Sản phẩm</th><th>Khách</th><th>Điểm</th><th>Nội dung</th><th>Ngày</th><th>Trạng thái</th><th className="col-actions">Thao tác</th></tr></thead>
            <tbody>{list.map((r) => (
              <tr key={r.id} className={r.approved ? "" : "row-muted"}>
                <td>{r.productName}</td><td>{r.author}</td><td><Stars value={r.rating} /></td>
                <td className="small" style={{ maxWidth: 380 }}>{r.content}</td><td className="small">{new Date(r.createdAt).toLocaleDateString("vi-VN")}</td>
                <td><span className={`badge ${r.approved ? "badge-ok" : "badge-off"}`}>{r.approved ? "Đang hiện" : "Đã ẩn"}</span></td>
                <td className="col-actions"><div><button className="outline btn-sm" onClick={() => toggle(r)}>{r.approved ? "Ẩn" : "Hiện lại"}</button></div></td>
              </tr>
            ))}</tbody>
          </table></div>
        )}
      </Card>
    </div>
  );
}
