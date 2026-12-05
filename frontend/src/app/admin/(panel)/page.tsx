"use client";
import Link from "next/link";
import { useEffect, useState } from "react";
import { api, download } from "@/lib/auth";
import { formatVnd } from "@/lib/api";
import Icon from "@/components/Icon";
import { Card, EmptyState, PageHeader } from "@/components/admin/ui";

interface Summary { revenueToday: number; ordersToday: number; grossProfitToday: number; pendingOrders: number; lowStockVariants: number; revenue30d: number; orders30d: number; customers: number }
interface Day { day: string; revenue: number; orders: number; grossProfit: number }
interface Top { name: string; sku: string; qty: number; revenue: number }
interface Low { sku: string; productName: string; volumeMl: number; stockQty: number; reservedQty: number; threshold: number }

const RANGES = [7, 14, 30] as const;

/** yyyy-mm-dd theo giờ máy người dùng (VN). */
function ymd(d: Date) { return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`; }
function fmtDay(s: string) { const [y, m, d] = s.split("-"); return `${d}/${m}/${y}`; }

export default function Dashboard() {
  const [s, setS] = useState<Summary | null>(null);
  const [range, setRange] = useState<number>(14);
  const [days, setDays] = useState<Day[] | null>(null);
  const [top, setTop] = useState<Top[] | null>(null);
  const [low, setLow] = useState<Low[] | null>(null);
  const [hover, setHover] = useState<number | null>(null);
  const [exporting, setExporting] = useState<"xlsx" | "pdf" | null>(null);
  const [exportError, setExportError] = useState<string | null>(null);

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
    setDays(null); setTop(null);
    // fn_revenue_by_day / fn_top_products trong PostgreSQL
    api<Day[]>(`/admin/reports/revenue?from=${ymd(from)}&to=${ymd(to)}`).then(setDays).catch(() => setDays([]));
    api<Top[]>(`/admin/reports/top-products?days=${range}&limit=8`).then(setTop).catch(() => setTop([]));
  }, [range]);

  const max = Math.max(1, ...(days ?? []).map((d) => d.revenue));
  const sum = (k: "revenue" | "orders" | "grossProfit") => (days ?? []).reduce((a, d) => a + d[k], 0);

  return (
    <div>
      <PageHeader title="Tổng quan" description="Số liệu bán hàng, không tính đơn đã hủy." />
      <div className="quick-actions">
        <Link href="/admin/san-pham" className="quick-card primary"><Icon name="box" /><span><b>Quản lý sản phẩm</b><small>Xem, tìm, sửa, ẩn, xóa</small></span></Link>
        <Link href="/admin/san-pham/moi" className="quick-card"><Icon name="plus" /><span><b>Thêm sản phẩm</b><small>Tạo mới, tải ảnh từ máy</small></span></Link>
        <Link href="/admin/don-hang?status=NEW" className="quick-card"><Icon name="receipt" /><span><b>Đơn cần xử lý</b><small>{s?.pendingOrders ?? 0} đơn chờ xác nhận / lấy hàng</small></span></Link>
        <Link href="/admin/kho" className="quick-card"><Icon name="warehouse" /><span><b>Nhập kho</b><small>{s?.lowStockVariants ?? 0} biến thể sắp hết</small></span></Link>
      </div>
      <div className="stat-tiles">
        <div className="tile"><span>Doanh thu hôm nay</span><b>{formatVnd(s?.revenueToday)}</b><small>{s?.ordersToday ?? 0} đơn</small></div>
        <div className="tile"><span>Lãi gộp hôm nay</span><b>{formatVnd(s?.grossProfitToday)}</b><small>theo giá vốn lúc bán</small></div>
        <Link href="/admin/don-hang?status=NEW" className="tile"><span>Đơn cần xử lý</span><b>{s?.pendingOrders ?? 0}</b><small>chờ xác nhận / lấy hàng</small></Link>
        <Link href="/admin/kho" className="tile"><span>Biến thể sắp hết</span><b>{s?.lowStockVariants ?? 0}</b><small>≤ ngưỡng cảnh báo</small></Link>
        <div className="tile"><span>Doanh thu 30 ngày</span><b>{formatVnd(s?.revenue30d)}</b><small>{s?.orders30d ?? 0} đơn · {s?.customers ?? 0} khách</small></div>
      </div>

      <Card title={`Doanh thu ${range} ngày`} actions={
        <span className="report-actions">
          <span className="tabs-mini" role="tablist" aria-label="Khoảng thời gian">
            {RANGES.map((r) => (
              <button key={r} type="button" role="tab" aria-selected={range === r} className={`btn-sm${range === r ? " primary" : " outline"}`} onClick={() => setRange(r)}>{r} ngày</button>
            ))}
          </span>
          <span className="tabs-mini" aria-label="Xuất báo cáo">
            <button type="button" className="btn-sm outline" disabled={exporting !== null} onClick={() => exportReport("xlsx")}>
              <Icon name="download" /> {exporting === "xlsx" ? "Đang xuất…" : "Excel"}
            </button>
            <button type="button" className="btn-sm outline" disabled={exporting !== null} onClick={() => exportReport("pdf")}>
              <Icon name="download" /> {exporting === "pdf" ? "Đang xuất…" : "PDF"}
            </button>
          </span>
        </span>
      }>
        {exportError && <p className="error" role="alert">{exportError}</p>}
        {days === null ? <div className="loading" role="status">Đang tải…</div> : (
          <>
            <p className="muted small" style={{ margin: "0 0 12px" }}>
              Tổng: <b>{formatVnd(sum("revenue"))}</b> · {sum("orders")} đơn · lãi gộp {formatVnd(sum("grossProfit"))}
            </p>
            <div className="bars" role="img" aria-label="Biểu đồ doanh thu theo ngày">
              {days.map((d, i) => (
                <div key={d.day} className="bar-col" onMouseEnter={() => setHover(i)} onMouseLeave={() => setHover(null)}>
                  {hover === i && <div className="bar-tip"><b>{fmtDay(d.day)}</b><br />{formatVnd(d.revenue)} · {d.orders} đơn</div>}
                  <div className="bar" style={{ height: `${(d.revenue / max) * 100}%` }} />
                  <span className="bar-label">{Number(d.day.slice(8))}</span>
                </div>
              ))}
            </div>
            <details className="small"><summary>Xem dạng bảng</summary>
              <div className="table-wrap"><table className="table">
                <thead><tr><th>Ngày</th><th className="num">Số đơn</th><th className="num">Doanh thu</th><th className="num">Lãi gộp</th></tr></thead>
                <tbody>{days.map((d) => <tr key={d.day}><td>{fmtDay(d.day)}</td><td className="num">{d.orders}</td><td className="num">{formatVnd(d.revenue)}</td><td className="num">{formatVnd(d.grossProfit)}</td></tr>)}</tbody>
              </table></div>
            </details>
          </>
        )}
      </Card>

      <div className="split-even">
        <Card title={`Bán chạy ${range} ngày`} flush>
          {top === null ? <div className="loading" role="status">Đang tải…</div> : top.length === 0 ? <EmptyState title="Chưa có đơn trong khoảng này" /> : (
            <div className="table-wrap"><table className="table">
              <thead><tr><th>Sản phẩm</th><th className="num">SL</th><th className="num">Doanh thu</th></tr></thead>
              <tbody>{top.map((t) => <tr key={t.sku}><td>{t.name}<div className="sub mono">{t.sku}</div></td><td className="num">{t.qty}</td><td className="num">{formatVnd(t.revenue)}</td></tr>)}</tbody>
            </table></div>
          )}
        </Card>
        <Card title={`Hàng sắp hết${low ? ` (${low.length})` : ""}`} actions={<Link className="button outline btn-sm" href="/admin/kho">Nhập kho</Link>} flush>
          {low === null ? <div className="loading" role="status">Đang tải…</div> : low.length === 0 ? <EmptyState title="Không có biến thể nào dưới ngưỡng" /> : (
            <div className="table-wrap"><table className="table">
              <thead><tr><th>Biến thể</th><th className="num">Tồn</th><th className="num">Giữ</th><th className="num">Ngưỡng</th></tr></thead>
              <tbody>{low.slice(0, 8).map((l) => <tr key={l.sku}><td>{l.productName} {l.volumeMl}ml<div className="sub mono">{l.sku}</div></td>
                <td className={`num${l.stockQty === 0 ? " low" : ""}`}>{l.stockQty}</td><td className="num">{l.reservedQty}</td><td className="num">{l.threshold}</td></tr>)}</tbody>
            </table></div>
          )}
        </Card>
      </div>
    </div>
  );
}
