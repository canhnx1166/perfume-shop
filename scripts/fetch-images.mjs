// Tải ảnh minh họa nước hoa từ Wikimedia Commons (chỉ giấy phép mở) vào frontend/public/images
// và ghi nguồn/tác giả/giấy phép vào frontend/public/images/CREDITS.md.
// Chạy: node scripts/fetch-images.mjs   (Node 18+; cần Internet)
// Loại ảnh không phù hợp: thêm tên file Commons (vd "File:Xyz.jpg") vào scripts/image-skip.txt rồi chạy lại.
import { mkdir, writeFile, readFile } from "node:fs/promises";
import { existsSync } from "node:fs";
import path from "node:path";

const ROOT = path.resolve(path.dirname(new URL(import.meta.url).pathname.replace(/^\/([A-Za-z]:)/, "$1")), "..");
const OUT = path.join(ROOT, "frontend", "public", "images");
const UA = "PerfumeShopDemo/1.0 (image fetcher for a local demo shop)";
const API = "https://commons.wikimedia.org/w/api.php";

const SLUGS = ["armani-acqua-di-gio-edt", "armani-si-edp", "chanel-coco-mademoiselle-edp", "dior-sauvage-edp",
  "jo-malone-english-pear-freesia-edc", "le-labo-santal-33-edp", "margiela-jazz-club-edt",
  "margiela-lazy-sunday-morning-edt", "versace-bright-crystal-edt", "versace-eros-edt", "ysl-libre-edp", "ysl-y-edp"];
const PER_PRODUCT = 2;
const BANNERS = 3;

// Tên thương hiệu trong tên file/ mô tả => bỏ, tránh gắn logo hãng này cho sản phẩm hãng khác.
const BRAND_WORDS = /(dior|chanel|armani|versace|saint.?laurent|ysl|margiela|le.?labo|jo.?malone|guerlain|gucci|prada|lanc[oô]me|hermes|herm[eè]s|calvin|klein|givenchy|tom.?ford|bvlgari|bulgari|burberry|dolce|gabbana|paco|rabanne|hugo|boss|kenzo|carolina|herrera|thierry|mugler|jean.?paul|gaultier|azzaro|creed|cartier|montblanc|davidoff|nina.?ricci|estee|est[ée]e|clinique|dkny|lacoste|chlo[eé]|valentino|balenciaga|marc.?jacobs|victoria|bath.?&|avon|oriflame|natura|4711|farina|caron|patou|houbigant|coty|shalimar|no\.?\s?5|anna.?sui|britney|spears|kylie|jenner|celebrity)/i;
const PERFUME_WORDS = /(perfume|parfum|parfüm|profumo|perfum|fragrance|flacon|flakon|cologne|scent bottle|atomi[sz]er|nước hoa)/i;
const OK_LICENSE = /^(cc0|public domain|pd|cc by(-sa)? \d(\.\d)?( [a-z]+)?|cc-by(-sa)?-\d(\.\d)?)/i;
const BAD_WORDS = /(decant|wine|whisk|liquor|vodka|gin |rum |beer|ketchup|sauce|lighter|kew|greenhouse|carafe|ruler|museum|antique|ancient|vintage ad|advert|poster|label|logo|nude|woman|man |people|girl|boy|model|celebrity|catalog|patent|drawing|painting|engraving|illustration|map|svg|chart)/i;

const skip = new Set((existsSync(path.join(ROOT, "scripts", "image-skip.txt"))
  ? (await readFile(path.join(ROOT, "scripts", "image-skip.txt"), "utf8")).split(/\r?\n/).map((s) => s.trim()).filter(Boolean) : []));

const strip = (h = "") => h.replace(/<[^>]+>/g, "").replace(/\s+/g, " ").trim();

async function search(query, width, wantLandscape, limit = 50) {
  const u = new URL(API);
  Object.entries({ action: "query", format: "json", generator: "search", gsrsearch: `${query} filetype:bitmap`, gsrnamespace: "6",
    gsrlimit: String(limit), prop: "imageinfo", iiprop: "url|size|extmetadata|mime", iiurlwidth: String(width), origin: "*" })
    .forEach(([k, v]) => u.searchParams.set(k, v));
  const r = await fetch(u, { headers: { "User-Agent": UA } });
  if (!r.ok) throw new Error(`Commons API ${r.status}`);
  const j = await r.json();
  const pages = Object.values(j.query?.pages ?? {}).sort((a, b) => (a.index ?? 0) - (b.index ?? 0));
  const out = [];
  for (const p of pages) {
    const ii = p.imageinfo?.[0]; if (!ii) continue;
    const m = ii.extmetadata ?? {};
    const lic = strip(m.LicenseShortName?.value);
    const text = `${p.title} ${strip(m.ImageDescription?.value)} ${strip(m.ObjectName?.value)}`;
    if (skip.has(p.title)) continue;
    if (!/image\/(jpeg|png|webp)/.test(ii.mime)) continue;
    if (!OK_LICENSE.test(lic)) continue;
    if (BRAND_WORDS.test(text) || BAD_WORDS.test(p.title)) continue;
    // Bắt buộc tên file/mô tả nói tới nước hoa, tránh ảnh chai rượu, bình chiết rượu…
    if (!PERFUME_WORDS.test(text)) continue;
    if (ii.width < 700 || ii.height < 500) continue;
    const ratio = ii.width / ii.height;
    if (wantLandscape ? ratio < 1.4 : (ratio < 0.6 || ratio > 1.6)) continue;
    out.push({ title: p.title, thumb: ii.thumburl ?? ii.url, page: ii.descriptionurl, license: lic,
      licenseUrl: m.LicenseUrl?.value ?? "", author: strip(m.Artist?.value) || "Không rõ (xem trang nguồn)" });
  }
  return out;
}

async function download(url, file) {
  const r = await fetch(url, { headers: { "User-Agent": UA } });
  if (!r.ok) throw new Error(`Tải ${url}: ${r.status}`);
  await writeFile(file, Buffer.from(await r.arrayBuffer()));
}

const used = new Set();
const pick = (list, n) => { const res = []; for (const c of list) { if (res.length >= n) break; if (!used.has(c.title)) { used.add(c.title); res.push(c); } } return res; };
const uniq = (arr) => { const s = new Set(); return arr.filter((c) => !s.has(c.title) && s.add(c.title)); };

await mkdir(path.join(OUT, "products"), { recursive: true });
await mkdir(path.join(OUT, "banners"), { recursive: true });

let productPool = [];
for (const q of ["perfume bottle", "fragrance bottle", "perfume flacon", "perfume bottles", "perfume glass bottle", "flacon de parfum", "Parfümflakon", "perfume atomizer", "cologne bottle", "perfume", "parfum"]) {
  productPool.push(...await search(q, 800, false));
  if (uniq(productPool).length >= SLUGS.length * PER_PRODUCT + 10) break;
}
productPool = uniq(productPool);
let bannerPool = [];
for (const q of ["perfume bottles flowers", "perfume still life", "perfume bottles", "fragrance bottles"]) {
  bannerPool.push(...await search(q, 1600, true));
  if (uniq(bannerPool).length >= BANNERS + 3) break;
}
bannerPool = uniq(bannerPool);

const need = SLUGS.length * PER_PRODUCT;
const chosen = pick(productPool, need);
const banners = pick(bannerPool, BANNERS);
console.log(`Ứng viên: ${productPool.length} ảnh sản phẩm, ${bannerPool.length} ảnh banner. Chọn ${chosen.length}/${need} + ${banners.length}/${BANNERS}.`);
if (chosen.length < need || banners.length < BANNERS) console.warn("CẢNH BÁO: thiếu ảnh. File còn thiếu sẽ được lặp lại từ ảnh đã có.");

const credits = [];
for (let s = 0; s < SLUGS.length; s++) {
  for (let n = 1; n <= PER_PRODUCT; n++) {
    const c = chosen[(s * PER_PRODUCT + n - 1) % Math.max(chosen.length, 1)];
    if (!c) continue;
    const rel = `products/${SLUGS[s]}-${n}.jpg`;
    await download(c.thumb, path.join(OUT, rel));
    credits.push({ rel, ...c });
    console.log("✓", rel, "←", c.title);
  }
}
for (let i = 1; i <= BANNERS; i++) {
  const c = banners[(i - 1) % Math.max(banners.length, 1)];
  if (!c) continue;
  const rel = `banners/banner-${i}.jpg`;
  await download(c.thumb, path.join(OUT, rel));
  credits.push({ rel, ...c });
  console.log("✓", rel, "←", c.title);
}

const md = [
  "# Nguồn ảnh minh họa",
  "",
  "Tất cả ảnh lấy từ Wikimedia Commons với giấy phép mở (CC0 / Public domain / CC BY / CC BY-SA), tải bằng `scripts/fetch-images.mjs`.",
  "",
  "**Lưu ý:** đây là ảnh minh họa chung, KHÔNG phải ảnh chai thật của từng sản phẩm. Phải thay bằng ảnh tự chụp trước khi bán thật.",
  "Ảnh CC BY / CC BY-SA bắt buộc ghi công tác giả như bảng dưới (ví dụ: đặt link tới file này ở footer).",
  "",
  "| File | Ảnh gốc | Tác giả | Giấy phép |",
  "|---|---|---|---|",
  ...credits.map((c) => `| \`${c.rel}\` | [${c.title.replace(/\|/g, "\\|")}](${c.page}) | ${c.author.replace(/\|/g, "\\|")} | ${c.licenseUrl ? `[${c.license}](${c.licenseUrl})` : c.license} |`),
  "",
].join("\n");
await writeFile(path.join(OUT, "CREDITS.md"), md);
console.log(`Xong: ${credits.length} file. Nguồn ghi ở frontend/public/images/CREDITS.md`);
