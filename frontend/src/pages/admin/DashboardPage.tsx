import Link from "@/components/Link";
import { useEffect, useState } from "react";
import { api, download } from "@/lib/auth";
import { formatVnd } from "@/lib/api";
import { useAuth } from "@/lib/useAuth";
import Icon, { type IconName } from "@/components/Icon";
import { EmptyState } from "@/components/admin/ui";
import { DONUT_COLORS, Donut, Gauge, RevenueLineChart } from "@/components/admin/DashCharts";

interface Summary { revenueToday: number; ordersToday: number; grossProfitToday: number; pendingOrders: number; lowStockVariants: number; revenue30d: number; orders30d: number; customers: number }
interface Day { day: string; revenue: number; orders: number; grossProfit: number }
interface Top { name: string; sku: string; qty: number; revenue: number }
interface Low { sku: string; productName: string; volumeMl: number; stockQty: number; reservedQty: number; threshold: number }
interface Compare { current: number; previous: number }
interface NamedValue { name: string; value: number }
interface Funnel { productViews: number; addToCart: number; checkout: number; purchases: number; abandonedCarts: number }
interface Monthly { month: string; target: number | null; revenue: number; lastMonthSamePeriod: number; lastMonthTotal: number }
interface Overview {
  from: string; to: string; days: number;
  sales: Compare; orders: Compare; visitors: Compare; trackingSince: string | null;
  monthly: Monthly; categories: NamedValue[];
  activeCustomers: Compare; provinces: NamedValue[];
  funnel: Funnel; previousFunnel: Funnel; sources: NamedValue[];
}

const RANGES = [7, 14, 30, 90] as const;
const SOURCE_LABEL: Record<string, string> = {
  DIRECT: "Truy cập trực tiếp", SEARCH: "Tìm kiếm (Google, Cốc Cốc…)", SOCIAL: "Mạng xã hội",
  REFERRAL: "Trang web khác giới thiệu", EMAIL: "Email", ADS: "Quảng cáo trả phí",
};

/** yyyy-mm-dd theo giờ máy người dùng (VN). */
function ymd(d: Date) { return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`; }
function fmtDay(s: string) { const [y, m, d] = s.split("-"); return `${d}/${m}/${y}`; }
const num = (n: number) => new Intl.NumberFormat("vi-VN").format(n);
/** 1.250.000 -> "1,3tr"; dùng cho trục và số lớn. */
function shortVnd(n: number) {
  if (n >= 1e9) return `${(n / 1e9).toLocaleString("vi-VN", { maximumFractionDigits: 1 })} tỷ`;
  if (n >= 1e6) return `${(n / 1e6).toLocaleString("vi-VN", { maximumFractionDigits: 1 })}tr`;
  if (n >= 1e3) return `${Math.round(n / 1e3)}k`;
  return String(Math.round(n));
}
const pct = (part: number, whole: number) => (whole > 0 ? (part / whole) * 100 : 0);
const pctText = (v: number) => `${v.toLocaleString("vi-VN", { maximumFractionDigits: 1 })}%`;

/** Thay đổi so với kỳ trước. inverse: tăng là xấu (vd. giỏ bỏ dở). */
function Delta({ c, inverse, suffix }: { c: Compare; inverse?: boolean; suffix?: string }) {
  if (c.previous === 0) {
    return <span className="delta flat">{c.current > 0 ? "mới" : "0%"}{suffix && <small>{suffix}</small>}</span>;
  }
  const d = ((c.current - c.previous) / c.previous) * 100;
  const good = inverse ? d < 0 : d > 0;
  const cls = Math.abs(d) < 0.05 ? "flat" : good ? "up" : "down";
  return <span className={`delta ${cls}`}>{d > 0 ? "+" : ""}{d.toLocaleString("vi-VN", { maximumFractionDigits: 1 })}%{suffix && <small>{suffix}</small>}</span>;
}

function Kpi({ title, icon, value, c, note, highlight, href }: { title: string; icon: IconName; value: string; c?: Compare; note?: string; highlight?: boolean; href?: string }) {
  const body = (
    <>
      <div className="kpi-head"><span>{title}</span><span className="kpi-icon"><Icon name={icon} /></span></div>
      <div className="kpi-foot"><b>{value}</b>{c ? <Delta c={c} suffix={note} /> : note && <small className="muted">{note}</small>}</div>
    </>
  );
  return href ? <Link href={href} className={`dash-card kpi${highlight ? " hl" : ""}`}>{body}</Link> : <div className={`dash-card kpi${highlight ? " hl" : ""}`}>{body}</div>;
}

export default function Dashboard() {
  const user = useAuth();
  const [s, setS] = useState<Summary | null>(null);
  const [range, setRange] = useState<number>(7);
  const [ov, setOv] = useState<Overview | null>(null);
  const [ovErr, setOvErr] = useState<string | null>(null);
  const [days, setDays] = useState<Day[] | null>(null);
  const [top, setTop] = useState<Top[] | null>(null);
  const [low, setLow] = useState<Low[] | null>(null);
  const [exporting, setExporting] = useState<"xlsx" | "pdf" | null>(null);
  const [exportError, setExportError] = useState<string | null>(null);
  const [editTarget, setEditTarget] = useState(false);
  const [targetInput, setTargetInput] = useState("");
  const [targetErr, setTargetErr] = useState<string | null>(null);

  // Xuất báo cáo cùng khoảng ngày đang xem (Excel: Apache POI, PDF: OpenPDF ở backend)
  async function exportReport(kind: "xlsx" | "pdf") {
    const to = new Date(); const from = new Date(); from.setDate(to.getDate() - (range - 1));
    setExporting(kind); setExportError(null);
    try {
      await download(`/admin/reports/revenue.${kind}?from=${ymd(from)}&to=${ymd(to)}`, `doanh-thu_${ymd(from)}_${ymd(to)}.${kind}`);
    } catch (e) {
      setExportError(e instanceof Error ? e.message : "Không xuất được báo cáo");
    } finally {
      setExporting(null);
    }
  }

  useEffect(() => {
    api<Summary>("/admin/dashboard/summary").then(setS).catch(() => {});
    api<Low[]>("/admin/reports/low-stock").then(setLow).catch(() => setLow([]));
  }, []);
  useEffect(() => {
    const to = new Date(); const from = new Date(); from.setDate(to.getDate() - (range - 1));
    setDays(null); setTop(null); setOv(null); setOvErr(null);
    // fn_revenue_by_day / fn_top_products trong PostgreSQL
    api<Day[]>(`/admin/reports/revenue?from=${ymd(from)}&to=${ymd(to)}`).then(setDays).catch(() => setDays([]));
    api<Top[]>(`/admin/reports/top-products?days=${range}&limit=8`).then(setTop).catch(() => setTop([]));
    api<Overview>(`/admin/dashboard/overview?days=${range}`).then(setOv).catch((e) => setOvErr(e instanceof Error ? e.message : "Không tải được số liệu"));
  }, [range]);

  async function saveTarget(e: React.FormEvent) {
    e.preventDefault();
    const amount = Number(targetInput.replace(/\D/g, ""));
    if (!ov || !amount) { setTargetErr("Nhập số tiền mục tiêu"); return; }
    setTargetErr(null);
    try {
      const m = await api<Monthly>("/admin/dashboard/target", { method: "PUT", json: { month: ov.monthly.month, amount } });
      setOv({ ...ov, monthly: m }); setEditTarget(false);
    } catch (err) { setTargetErr(err instanceof Error ? err.message : "Không lưu được"); }
  }

  const sum = (k: "revenue" | "orders" | "grossProfit") => (days ?? []).reduce((a, d) => a + d[k], 0);
  const vsLabel = `so với ${range} ngày trước`;
  const trackingStart = ov?.trackingSince ? new Date(ov.trackingSince) : null;
  const trackingPartial = trackingStart && ov ? trackingStart > new Date(`${ov.from}T00:00:00+07:00`) : false;
  const trackingNote = !ov ? null : !trackingStart
    ? "Chưa có lượt truy cập nào được ghi nhận. Số liệu sẽ có khi khách bắt đầu vào cửa hàng."
    : trackingPartial ? `Bắt đầu ghi nhận từ ${trackingStart.toLocaleDateString("vi-VN")}, trước đó chưa có số liệu.` : null;

  const m = ov?.monthly;
  const monthPct = m?.target ? pct(m.revenue, m.target) : 0;
  const catTotal = (ov?.categories ?? []).reduce((a, c) => a + c.value, 0);
  const srcTotal = (ov?.sources ?? []).reduce((a, c) => a + c.value, 0);
  const funnelSteps: { key: keyof Funnel; label: string; tracked: boolean; inverse?: boolean }[] = [
    { key: "productViews", label: "Khách xem sản phẩm", tracked: true },
    { key: "addToCart", label: "Thêm vào giỏ", tracked: true },
    { key: "checkout", label: "Vào trang thanh toán", tracked: true },
    { key: "purchases", label: "Đơn đặt thành công", tracked: false },
    { key: "abandonedCarts", label: "Giỏ bỏ dở", tracked: false, inverse: true },
  ];
  const funnelMax = ov ? Math.max(1, ...funnelSteps.map((f) => ov.funnel[f.key])) : 1;

  return (
    <div className="dash">
      <div className="dash-head">
        <div>
          <h1>Tổng quan</h1>
          <p className="muted small">Không tính đơn đã hủy. {ov && <>Kỳ đang xem: {fmtDay(ov.from)} – {fmtDay(ov.to)}.</>}</p>
        </div>
        <label className="range-select">
          <span className="sr-only">Khoảng thời gian</span>
          <select value={range} onChange={(e) => setRange(Number(e.target.value))}>
            {RANGES.map((r) => <option key={r} value={r}>{r} ngày qua</option>)}
          </select>
          <Icon name="chevronDown" />
        </label>
      </div>

      <div className="quick-actions">
        <Link href="/admin/san-pham" className="quick-card primary"><Icon name="box" /><span><b>Quản lý sản phẩm</b><small>Xem, tìm, sửa, ẩn, xóa</small></span></Link>
        <Link href="/admin/san-pham/moi" className="quick-card"><Icon name="plus" /><span><b>Thêm sản phẩm</b><small>Tạo mới, tải ảnh từ máy</small></span></Link>
        <Link href="/admin/don-hang?status=NEW" className="quick-card"><Icon name="receipt" /><span><b>Đơn cần xử lý</b><small>{s?.pendingOrders ?? 0} đơn chờ xác nhận / lấy hàng</small></span></Link>
        <Link href="/admin/kho" className="quick-card"><Icon name="warehouse" /><span><b>Nhập kho</b><small>{s?.lowStockVariants ?? 0} biến thể sắp hết</small></span></Link>
      </div>

      {ovErr && <p className="error" role="alert">{ovErr}</p>}

      <div className="dash-grid">
        <div className="a-k1"><Kpi highlight title={`Doanh thu ${range} ngày`} icon="money" value={ov ? formatVnd(ov.sales.current) : "…"} c={ov?.sales} note={vsLabel} /></div>
        <div className="a-k2"><Kpi title={`Đơn hàng ${range} ngày`} icon="cart" value={ov ? num(ov.orders.current) : "…"} c={ov?.orders} note={vsLabel} href="/admin/don-hang" /></div>
        <div className="a-k3">
          {ov && !ov.trackingSince
            ? <Kpi title="Khách truy cập" icon="users" value="—" note="Chưa có dữ liệu truy cập" />
            : <Kpi title={`Khách truy cập ${range} ngày`} icon="users" value={ov ? num(ov.visitors.current) : "…"} c={ov?.visitors} note={vsLabel} />}
        </div>

        {/* Doanh thu theo danh mục */}
        <section className="dash-card a-cat">
          <div className="dash-title"><h2>Doanh thu theo danh mục</h2><Link href="/admin/danh-muc" className="see-all">Danh mục</Link></div>
          {!ov ? <div className="loading" role="status">Đang tải…</div> : ov.categories.length === 0 ? <EmptyState title="Chưa có đơn trong khoảng này" /> : (
            <>
              <Donut values={ov.categories.map((c) => c.value)} center={shortVnd(catTotal)} caption="Tổng bán" label="Tỉ trọng doanh thu theo danh mục" />
              <ul className="legend">
                {ov.categories.map((c, i) => (
                  <li key={c.name}><i style={{ background: DONUT_COLORS[i % DONUT_COLORS.length] }} /><span>{c.name}</span><b>{formatVnd(c.value)}</b></li>
                ))}
              </ul>
              <p className="hint">Theo giá bán × số lượng, trước mã giảm giá của đơn.</p>
            </>
          )}
        </section>

        {/* Doanh thu & đơn theo ngày */}
        <section className="dash-card a-rev">
          <div className="dash-title">
            <h2>Phân tích doanh thu</h2>
            <span className="report-actions">
              <button type="button" className="btn-sm outline" disabled={exporting !== null} onClick={() => exportReport("xlsx")}>
                <Icon name="download" /> {exporting === "xlsx" ? "Đang xuất…" : "Excel"}
              </button>
              <button type="button" className="btn-sm outline" disabled={exporting !== null} onClick={() => exportReport("pdf")}>
                <Icon name="download" /> {exporting === "pdf" ? "Đang xuất…" : "PDF"}
              </button>
            </span>
          </div>
          {exportError && <p className="error" role="alert">{exportError}</p>}
          <div className="chart-legend"><span className="lg-a">Doanh thu</span><span className="lg-b">Số đơn</span>
            {days && <span className="muted small">Tổng {formatVnd(sum("revenue"))} · {sum("orders")} đơn · lãi gộp {formatVnd(sum("grossProfit"))}</span>}
          </div>
          {days === null ? <div className="loading" role="status">Đang tải…</div> : (
            <>
              <RevenueLineChart
                points={days.map((d) => ({ label: `${d.day.slice(8)}/${d.day.slice(5, 7)}`, title: fmtDay(d.day), a: d.revenue, b: d.orders }))}
                formatA={formatVnd} formatAxis={shortVnd} labelA="Doanh thu" labelB="Số đơn" />
              <details className="small"><summary>Xem dạng bảng</summary>
                <div className="table-wrap"><table className="table">
                  <thead><tr><th>Ngày</th><th className="num">Số đơn</th><th className="num">Doanh thu</th><th className="num">Lãi gộp</th></tr></thead>
                  <tbody>{days.map((d) => <tr key={d.day}><td>{fmtDay(d.day)}</td><td className="num">{d.orders}</td><td className="num">{formatVnd(d.revenue)}</td><td className="num">{formatVnd(d.grossProfit)}</td></tr>)}</tbody>
                </table></div>
              </details>
            </>
          )}
        </section>

        {/* Mục tiêu tháng */}
        <section className="dash-card a-tgt">
          <div className="dash-title">
            <h2>Mục tiêu tháng {m ? `${m.month.slice(5)}/${m.month.slice(0, 4)}` : ""}</h2>
            {user?.role === "ADMIN" && m && !editTarget && (
              <button type="button" className="icon-btn" title="Đặt mục tiêu" aria-label="Đặt mục tiêu doanh thu tháng"
                onClick={() => { setTargetInput(m.target ? String(m.target) : ""); setEditTarget(true); }}><Icon name="pencil" /></button>
            )}
          </div>
          {!m ? <div className="loading" role="status">Đang tải…</div> : (
            <>
              {editTarget ? (
                <form className="target-form" onSubmit={saveTarget}>
                  <label>Mục tiêu doanh thu (₫)
                    <input inputMode="numeric" autoFocus value={targetInput ? num(Number(targetInput.replace(/\D/g, ""))) : ""}
                      onChange={(e) => setTargetInput(e.target.value.replace(/\D/g, ""))} placeholder="vd. 200.000.000" />
                  </label>
                  {targetErr && <p className="error" role="alert">{targetErr}</p>}
                  <div className="row gap"><button className="primary btn-sm" type="submit">Lưu</button><button type="button" className="btn-sm" onClick={() => setEditTarget(false)}>Hủy</button></div>
                </form>
              ) : m.target ? (
                <>
                  <Gauge percent={monthPct} label={`Đã đạt ${Math.round(monthPct)}% mục tiêu tháng`} />
                  <p className="center small"><Delta c={{ current: m.revenue, previous: m.lastMonthSamePeriod }} suffix=" so với cùng kỳ tháng trước" /></p>
                  <p className="center target-msg">
                    {monthPct >= 100 ? <><b>Đã vượt mục tiêu!</b><br />Vượt {formatVnd(m.revenue - m.target)}.</>
                      : <><b>Còn {formatVnd(m.target - m.revenue)}</b><br />để đạt 100% trong tháng này.</>}
                  </p>
                </>
              ) : (
                <div className="target-empty">
                  <Icon name="target" />
                  <p>Chưa đặt mục tiêu cho tháng này.</p>
                  {user?.role === "ADMIN" ? <button type="button" className="primary btn-sm" onClick={() => { setTargetInput(""); setEditTarget(true); }}>Đặt mục tiêu</button>
                    : <p className="muted small">Quản trị viên có thể đặt mục tiêu.</p>}
                </div>
              )}
              <div className="target-split">
                <div><small>Mục tiêu</small><b>{m.target ? formatVnd(m.target) : "—"}</b></div>
                <div><small>Doanh thu tháng</small><b>{formatVnd(m.revenue)}</b></div>
              </div>
            </>
          )}
        </section>

        {/* Khách mua theo tỉnh/thành */}
        <section className="dash-card a-usr">
          <div className="dash-title"><h2>Khách mua hàng</h2></div>
          {!ov ? <div className="loading" role="status">Đang tải…</div> : (
            <>
              <div className="big-stat"><div><b>{num(ov.activeCustomers.current)}</b><small>khách có đơn trong {range} ngày</small></div><Delta c={ov.activeCustomers} suffix={vsLabel} /></div>
              {ov.provinces.length === 0 ? <p className="muted small">Chưa có đơn trong khoảng này.</p> : (
                <ul className="prog-list">
                  {ov.provinces.map((p) => {
                    const v = pct(p.value, ov.activeCustomers.current);
                    return <li key={p.name}><div><span>{p.name}</span><b>{pctText(v)}</b></div><div className="prog"><i style={{ width: `${v}%` }} /></div></li>;
                  })}
                </ul>
              )}
              <p className="hint">Theo tỉnh/thành giao hàng, nhận diện khách bằng số điện thoại.</p>
            </>
          )}
        </section>

        {/* Phễu chuyển đổi */}
        <section className="dash-card a-fun">
          <div className="dash-title"><h2>Tỉ lệ chuyển đổi</h2>
            {ov && ov.funnel.productViews > 0 && <span className="pill">{pctText(pct(ov.funnel.purchases, ov.funnel.productViews))} xem → mua</span>}
          </div>
          {!ov ? <div className="loading" role="status">Đang tải…</div> : (
            <>
              <div className="funnel">
                {funnelSteps.map((f, i) => {
                  const v = ov.funnel[f.key];
                  const noData = f.tracked && !ov.trackingSince;
                  return (
                    <div key={f.key} className={`funnel-col f${i}`}>
                      <span className="funnel-label">{f.label}</span>
                      <b>{noData ? "—" : num(v)}</b>
                      {!noData && <Delta c={{ current: v, previous: ov.previousFunnel[f.key] }} inverse={f.inverse} />}
                      <div className="funnel-bar"><i style={{ height: `${noData ? 0 : Math.max(4, (v / funnelMax) * 100)}%` }} /></div>
                    </div>
                  );
                })}
              </div>
              {trackingNote && <p className="hint">{trackingNote}</p>}
              <p className="hint">3 bước đầu đếm số khách (trình duyệt) khác nhau; đơn thành công lấy từ đơn thật; giỏ bỏ dở = giỏ còn hàng, quá 1 giờ không đặt.</p>
            </>
          )}
        </section>

        {/* Nguồn truy cập */}
        <section className="dash-card a-src">
          <div className="dash-title"><h2>Nguồn truy cập</h2></div>
          {!ov ? <div className="loading" role="status">Đang tải…</div> : srcTotal === 0 ? (
            <EmptyState title="Chưa có dữ liệu">{trackingNote ?? "Chưa có lượt truy cập nào trong khoảng này."}</EmptyState>
          ) : (
            <>
              <div className="stack-bar" role="img" aria-label="Tỉ lệ nguồn truy cập">
                {ov.sources.map((x, i) => <i key={x.name} style={{ flexGrow: x.value, background: DONUT_COLORS[i % DONUT_COLORS.length] }} />)}
              </div>
              <ul className="legend">
                {ov.sources.map((x, i) => (
                  <li key={x.name}><i style={{ background: DONUT_COLORS[i % DONUT_COLORS.length] }} /><span>{SOURCE_LABEL[x.name] ?? x.name}</span><b>{pctText(pct(x.value, srcTotal))}</b></li>
                ))}
              </ul>
              <p className="hint">{num(srcTotal)} phiên truy cập. {trackingNote}</p>
            </>
          )}
        </section>
      </div>

      <div className="split-even">
        <section className="dash-card flush">
          <div className="dash-title pad"><h2>Bán chạy {range} ngày</h2></div>
          {top === null ? <div className="loading" role="status">Đang tải…</div> : top.length === 0 ? <EmptyState title="Chưa có đơn trong khoảng này" /> : (
            <div className="table-wrap"><table className="table">
              <thead><tr><th>Sản phẩm</th><th className="num">SL</th><th className="num">Doanh thu</th></tr></thead>
              <tbody>{top.map((t) => <tr key={t.sku}><td>{t.name}<div className="sub mono">{t.sku}</div></td><td className="num">{t.qty}</td><td className="num">{formatVnd(t.revenue)}</td></tr>)}</tbody>
            </table></div>
          )}
        </section>
        <section className="dash-card flush">
          <div className="dash-title pad"><h2>Hàng sắp hết{low ? ` (${low.length})` : ""}</h2><Link className="button outline btn-sm" href="/admin/kho">Nhập kho</Link></div>
          {low === null ? <div className="loading" role="status">Đang tải…</div> : low.length === 0 ? <EmptyState title="Không có biến thể nào dưới ngưỡng" /> : (
            <div className="table-wrap"><table className="table">
              <thead><tr><th>Biến thể</th><th className="num">Tồn</th><th className="num">Giữ</th><th className="num">Ngưỡng</th></tr></thead>
              <tbody>{low.slice(0, 8).map((l) => <tr key={l.sku}><td>{l.productName} {l.volumeMl}ml<div className="sub mono">{l.sku}</div></td>
                <td className={`num${l.stockQty === 0 ? " low" : ""}`}>{l.stockQty}</td><td className="num">{l.reservedQty}</td><td className="num">{l.threshold}</td></tr>)}</tbody>
            </table></div>
          )}
        </section>
      </div>

      <div className="stat-tiles today-tiles">
        <div className="tile"><span>Doanh thu hôm nay</span><b>{formatVnd(s?.revenueToday)}</b><small>{s?.ordersToday ?? 0} đơn</small></div>
        <div className="tile"><span>Lãi gộp hôm nay</span><b>{formatVnd(s?.grossProfitToday)}</b><small>theo giá vốn lúc bán</small></div>
        <Link href="/admin/don-hang?status=NEW" className="tile"><span>Đơn cần xử lý</span><b>{s?.pendingOrders ?? 0}</b><small>chờ xác nhận / lấy hàng</small></Link>
        <Link href="/admin/kho" className="tile"><span>Biến thể sắp hết</span><b>{s?.lowStockVariants ?? 0}</b><small>≤ ngưỡng cảnh báo</small></Link>
        <div className="tile"><span>Doanh thu 30 ngày</span><b>{formatVnd(s?.revenue30d)}</b><small>{s?.orders30d ?? 0} đơn · {s?.customers ?? 0} tài khoản khách</small></div>
      </div>
    </div>
  );
}
