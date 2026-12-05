"use client";
import { useCallback, useEffect, useState } from "react";
import { api, ApiError } from "@/lib/auth";
import { Alerts, Card, EmptyState, Loading, PageHeader } from "@/components/admin/ui";

interface Status {
  latency: { patterns: string[]; minMs: number; maxMs: number } | null;
  error: { patterns: string[]; percent: number; status: number } | null;
  leakedMb: number; leakCapMb: number; sleepingThreads: number; dbHolders: number; dbPoolMax: number; paymentCircuit: string;
}

const GRAFANA = process.env.NEXT_PUBLIC_GRAFANA_URL ?? "http://localhost:3002/d/perfume-api";
const lines = (s: string) => s.split(/[\n,]/).map((x) => x.trim()).filter(Boolean);
const CIRCUIT: Record<string, { label: string; cls: string }> = {
  CLOSED: { label: "Đóng – cổng hoạt động", cls: "badge badge-ok" },
  OPEN: { label: "Mở – đang chặn gọi cổng", cls: "badge chaos-bad" },
  HALF_OPEN: { label: "Nửa mở – đang gọi thử", cls: "badge chaos-warn" },
};

function Slider({ label, value, min, max, step = 1, unit, onChange }: {
  label: string; value: number; min: number; max: number; step?: number; unit: string; onChange: (v: number) => void;
}) {
  return (
    <label className="chaos-slider">
      <span>{label}: <b>{value.toLocaleString("vi-VN")} {unit}</b></span>
      <input type="range" min={min} max={max} step={step} value={value} onChange={(e) => onChange(Number(e.target.value))} />
    </label>
  );
}

export default function ChaosPage() {
  const [st, setSt] = useState<Status | null>(null);
  const [disabled, setDisabled] = useState(false);
  const [msg, setMsg] = useState<string | null>(null);
  const [err, setErr] = useState<string | null>(null);
  const [lat, setLat] = useState({ patterns: "/api/v1/products/**\n/api/v1/orders/quote", minMs: 800, maxMs: 3000 });
  const [errRule, setErrRule] = useState({ patterns: "/api/v1/products\n/api/v1/orders", percent: 30, status: 500 });
  const [leakMb, setLeakMb] = useState(100);
  const [threads, setThreads] = useState({ count: 300, seconds: 60 });
  const [db, setDb] = useState({ connections: 10, seconds: 45 });

  const load = useCallback(() => api<Status>("/admin/chaos/status").then((s) => { setSt(s); setDisabled(false); })
    .catch((e) => { if (e instanceof ApiError && e.status === 404) setDisabled(true); }), []);
  useEffect(() => { load(); const t = setInterval(load, 3000); return () => clearInterval(t); }, [load]);
  useEffect(() => { if (st?.dbPoolMax) setDb((d) => ({ ...d, connections: d.connections === 10 ? st.dbPoolMax : d.connections })); }, [st?.dbPoolMax]);

  async function run(label: string, path: string, init: RequestInit & { json?: unknown } = { method: "POST" }) {
    setErr(null); setMsg(null);
    try { const s = await api<Status>(`/admin/chaos${path}`, init); if (s && "leakedMb" in s) setSt(s); setMsg(label); }
    catch (e) { setErr((e as Error).message); }
  }

  if (disabled) {
    return (
      <div>
        <PageHeader title="Giả lập sự cố" />
        <EmptyState title="Backend không chạy chế độ giả lập sự cố">
          Chỉ dùng trên máy phát triển: chạy cấu hình <b>PerfumeApi (dev, chaos)</b> (profile <code>dev,chaos</code>). Không bao giờ bật ở production.
        </EmptyState>
      </div>
    );
  }
  if (!st) return <Loading />;
  const circuit = CIRCUIT[st.paymentCircuit] ?? { label: st.paymentCircuit, cls: "badge" };

  return (
    <div>
      <PageHeader title="Giả lập sự cố"
        description="Tạo lỗi trên chính hệ thống đang chạy (API thật, DB, bộ nhớ) để xem Grafana phản ứng. Chỉ có ở môi trường dev, chỉ ADMIN từ localhost."
        actions={<>
          <a className="button outline" href={GRAFANA} target="_blank" rel="noreferrer">Mở Grafana</a>
          <button className="primary" onClick={() => run("Đã tắt mọi sự cố", "/reset")}>Reset tất cả</button>
        </>} />
      <Alerts err={err} msg={msg} />

      <div className="stat-tiles">
        <div className="tile"><span>Độ trễ</span><b>{st.latency ? `${st.latency.minMs}–${st.latency.maxMs} ms` : "Tắt"}</b><small>{st.latency?.patterns.join(", ") ?? "—"}</small></div>
        <div className="tile"><span>Lỗi server</span><b>{st.error ? `${st.error.percent}% → ${st.error.status}` : "Tắt"}</b><small>{st.error?.patterns.join(", ") ?? "—"}</small></div>
        <div className="tile"><span>Bộ nhớ giữ lại</span><b>{st.leakedMb} MB</b><small>trần {st.leakCapMb} MB (60% heap)</small></div>
        <div className="tile"><span>Luồng treo / kết nối DB bị giữ</span><b>{st.sleepingThreads} / {st.dbHolders}</b><small>pool tối đa {st.dbPoolMax}</small></div>
        <div className="tile"><span>Circuit breaker thanh toán</span><b><span className={circuit.cls}>{circuit.label}</span></b><small>adapter PayOS thật</small></div>
      </div>

      <div className="split-even">
        <Card title="Độ trễ trên API thật">
          <label>Đường dẫn (mỗi dòng một mẫu, hỗ trợ **)<textarea rows={3} value={lat.patterns} onChange={(e) => setLat({ ...lat, patterns: e.target.value })} /></label>
          <Slider label="Tối thiểu" value={lat.minMs} min={0} max={10000} step={100} unit="ms" onChange={(v) => setLat({ ...lat, minMs: v, maxMs: Math.max(v, lat.maxMs) })} />
          <Slider label="Tối đa" value={lat.maxMs} min={0} max={10000} step={100} unit="ms" onChange={(v) => setLat({ ...lat, maxMs: v, minMs: Math.min(v, lat.minMs) })} />
          <p className="hint">Biểu đồ: “Độ trễ p95 theo endpoint”, “p95 toàn API”.</p>
          <div className="form-actions">
            <button className="outline" onClick={() => run("Đã tắt độ trễ", "/latency", { method: "DELETE" })}>Tắt</button>
            <button className="primary" onClick={() => run("Đã bật độ trễ", "/latency", { method: "PUT", json: { ...lat, patterns: lines(lat.patterns) } })}>Bật</button>
          </div>
        </Card>

        <Card title="Lỗi server trên API thật">
          <label>Đường dẫn<textarea rows={3} value={errRule.patterns} onChange={(e) => setErrRule({ ...errRule, patterns: e.target.value })} /></label>
          <Slider label="Tỉ lệ lỗi" value={errRule.percent} min={1} max={100} unit="%" onChange={(v) => setErrRule({ ...errRule, percent: v })} />
          <label>Mã lỗi
            <select value={errRule.status} onChange={(e) => setErrRule({ ...errRule, status: Number(e.target.value) })}>
              {[500, 502, 503, 504].map((s) => <option key={s} value={s}>{s}</option>)}
            </select>
          </label>
          <p className="hint">Biểu đồ: “Tỉ lệ 4xx, 429, 5xx”, “Lỗi theo mã trạng thái”.</p>
          <div className="form-actions">
            <button className="outline" onClick={() => run("Đã tắt lỗi", "/error", { method: "DELETE" })}>Tắt</button>
            <button className="primary" onClick={() => run("Đã bật lỗi", "/error", { method: "PUT", json: { ...errRule, patterns: lines(errRule.patterns) } })}>Bật</button>
          </div>
        </Card>

        <Card title="Bộ nhớ (giả rò rỉ)">
          <Slider label="Giữ thêm" value={leakMb} min={10} max={500} step={10} unit="MB" onChange={setLeakMb} />
          <p className="hint">Bộ nhớ bị giữ lại không được GC thu hồi, có trần 60% heap để không làm sập app. Kết hợp xuất báo cáo Excel/PDF liên tục (k6 kịch bản reports) để thấy GC dày lên.
            Biểu đồ: “Bộ nhớ heap”, “GC”.</p>
          <div className="form-actions">
            <button className="outline" onClick={() => run("Đã giải phóng bộ nhớ", "/memory/leak", { method: "DELETE" })}>Giải phóng</button>
            <button className="primary" onClick={() => run(`Đã giữ thêm ${leakMb} MB`, `/memory/leak?mb=${leakMb}`)}>Giữ thêm</button>
          </div>
        </Card>

        <Card title="Luồng bị treo">
          <Slider label="Số luồng" value={threads.count} min={10} max={1000} step={10} unit="luồng" onChange={(v) => setThreads({ ...threads, count: v })} />
          <Slider label="Thời gian" value={threads.seconds} min={10} max={600} step={10} unit="giây" onChange={(v) => setThreads({ ...threads, seconds: v })} />
          <p className="hint">Biểu đồ: “Luồng JVM”. Reset sẽ đánh thức và dừng các luồng.</p>
          <div className="form-actions">
            <button className="primary" onClick={() => run(`Đã tạo ${threads.count} luồng`, `/threads?count=${threads.count}&seconds=${threads.seconds}`)}>Tạo luồng</button>
          </div>
        </Card>

        <Card title="Database: chiếm kết nối pool">
          <Slider label="Số kết nối" value={db.connections} min={1} max={50} unit="kết nối" onChange={(v) => setDb({ ...db, connections: v })} />
          <Slider label="Thời gian" value={db.seconds} min={5} max={120} step={5} unit="giây" onChange={(v) => setDb({ ...db, seconds: v })} />
          <p className="hint">Giữ kết nối trong chính pool Hikari của app bằng <code>pg_sleep</code>. Bằng hoặc hơn pool ({st.dbPoolMax}) thì request khác phải chờ:
            web thật chậm/treo, quá 30 giây báo lỗi. Biểu đồ: “Kết nối DB” (đang chờ).</p>
          <div className="form-actions">
            <button className="primary" onClick={() => run(`Đang giữ ${db.connections} kết nối`, `/db/hold?connections=${db.connections}&seconds=${db.seconds}`)}>Chiếm kết nối</button>
          </div>
        </Card>

        <Card title="Cổng thanh toán & dữ liệu thử">
          <p>Circuit breaker <code>payment</code>: <span className={circuit.cls}>{circuit.label}</span></p>
          <p className="hint">Backend dùng adapter PayOS thật trỏ tới stub <code>payment-stub</code> (Docker). Làm cổng lỗi bằng <code>scripts\chaos-demo.cmd</code>
            (tự chuyển stub: bình thường → lỗi 500 → mất kết nối → hồi phục) trong khi k6 đặt đơn LOADTEST và bấm thanh toán.
            Biểu đồ: “Circuit breaker”.</p>
          <div className="form-actions">
            <button className="outline" onClick={() => run("Đã dọn đơn LOADTEST", "/cleanup-loadtest")}>Dọn đơn LOADTEST</button>
          </div>
        </Card>
      </div>
    </div>
  );
}
