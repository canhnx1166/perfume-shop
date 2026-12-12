import { useEffect, useState } from "react";
import { api } from "@/lib/auth";
import { Alerts, Card, EmptyState, PageHeader } from "@/components/admin/ui";
import Stars from "@/components/Stars";

interface C { id: number; author: string; fromShop: boolean; content: string; approved: boolean; createdAt: string }
interface R {
  id: number; productName: string; productPath: string; author: string; rating: number; content?: string;
  approved: boolean; createdAt: string; comments: C[];
}

export default function AdminReviews() {
  const [list, setList] = useState<R[]>([]);
  const [err, setErr] = useState<string | null>(null);
  const [ok, setOk] = useState<string | null>(null);
  const [replyFor, setReplyFor] = useState<number | null>(null);
  const [reply, setReply] = useState("");
  const load = () => api<R[]>("/admin/reviews").then(setList).catch((e) => setErr(e.message));
  useEffect(() => { load(); }, []);

  async function run(fn: () => Promise<unknown>, msg?: string) {
    setErr(null); setOk(null);
    try { await fn(); if (msg) setOk(msg); load(); } catch (e) { setErr((e as Error).message); }
  }
  const toggle = (r: R) => run(() => api(`/admin/reviews/${r.id}`, { method: "PATCH", json: { approved: !r.approved } }));
  const toggleComment = (c: C) => run(() => api(`/admin/review-comments/${c.id}`, { method: "PATCH", json: { approved: !c.approved } }));
  const removeComment = (c: C) => confirm("Xóa hẳn bình luận này?") && run(() => api(`/reviews/comments/${c.id}`, { method: "DELETE" }), "Đã xóa bình luận");
  const sendReply = (r: R) => run(async () => {
    await api(`/reviews/${r.id}/comments`, { method: "POST", json: { content: reply } });
    setReply(""); setReplyFor(null);
  }, "Đã gửi phản hồi của shop");

  return (
    <div>
      <PageHeader title="Đánh giá sản phẩm" description="Chỉ khách đã nhận hàng mới đánh giá được; khách có tài khoản bình luận thêm dưới đánh giá. Trả lời với tư cách shop, ẩn đánh giá/bình luận vi phạm (spam, xúc phạm); không nên ẩn chỉ vì điểm thấp." />
      <Alerts err={err} msg={ok} />
      <Card title={`Tất cả đánh giá (${list.length})`} flush>
        {list.length === 0 ? <EmptyState title="Chưa có đánh giá" /> : (
          <div className="table-wrap"><table className="table">
            <thead><tr><th>Sản phẩm</th><th>Khách</th><th>Điểm</th><th>Nội dung và bình luận</th><th>Ngày</th><th>Trạng thái</th><th className="col-actions">Thao tác</th></tr></thead>
            <tbody>{list.map((r) => (
              <tr key={r.id} className={r.approved ? "" : "row-muted"}>
                <td><a href={`${r.productPath}#danh-gia`} target="_blank" rel="noreferrer">{r.productName}</a></td>
                <td>{r.author}</td><td><Stars value={r.rating} /></td>
                <td className="small" style={{ maxWidth: 420 }}>
                  {r.content || <span className="muted">(không có nội dung)</span>}
                  {r.comments.length > 0 && (
                    <ul className="admin-comments">
                      {r.comments.map((c) => (
                        <li key={c.id} className={c.approved ? "" : "row-muted"}>
                          <b>{c.author}</b>{!c.approved && <span className="badge badge-off">Đã ẩn</span>}: {c.content}
                          <span className="admin-comment-actions">
                            <button className="link" onClick={() => toggleComment(c)}>{c.approved ? "Ẩn" : "Hiện"}</button>
                            <button className="link danger" onClick={() => removeComment(c)}>Xóa</button>
                          </span>
                        </li>
                      ))}
                    </ul>
                  )}
                  {replyFor === r.id && (
                    <div className="admin-reply">
                      <textarea value={reply} onChange={(e) => setReply(e.target.value)} maxLength={1000} rows={2} autoFocus
                        placeholder="Phản hồi của shop (hiện công khai dưới đánh giá)" />
                      <div>
                        <button className="btn-sm" disabled={!reply.trim()} onClick={() => sendReply(r)}>Gửi</button>{" "}
                        <button className="outline btn-sm" onClick={() => setReplyFor(null)}>Hủy</button>
                      </div>
                    </div>
                  )}
                </td>
                <td className="small">{new Date(r.createdAt).toLocaleDateString("vi-VN")}</td>
                <td><span className={`badge ${r.approved ? "badge-ok" : "badge-off"}`}>{r.approved ? "Đang hiện" : "Đã ẩn"}</span></td>
                <td className="col-actions"><div>
                  {r.approved && <button className="outline btn-sm" onClick={() => { setReplyFor(r.id); setReply(""); }}>Trả lời</button>}
                  <button className="outline btn-sm" onClick={() => toggle(r)}>{r.approved ? "Ẩn" : "Hiện lại"}</button>
                </div></td>
              </tr>
            ))}</tbody>
          </table></div>
        )}
      </Card>
    </div>
  );
}
