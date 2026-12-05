"""Chuyển một tệp Markdown của dự án thành HTML rồi in PDF bằng Microsoft Edge headless (không cần thư viện ngoài).

Chạy:  python scripts/md-to-pdf.py docs/BAO-CAO-SU-CO.md docs/BAO-CAO-SU-CO.pdf
Hỗ trợ phần Markdown tài liệu dùng: tiêu đề, đoạn, danh sách, bảng, khối code, trích dẫn, ảnh, liên kết, in đậm/nghiêng.
Khối ```mermaid``` được thay bằng ảnh SVG cùng tên đặt trong docs/diag/ (kien-truc-giam-sat.svg) để PDF không cần JavaScript.
"""
import html
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
MERMAID_IMAGE = "diag/kien-truc-giam-sat.svg"

CSS = """
@page { size: A4; margin: 14mm 12mm; }
body { font-family: 'Segoe UI', Arial, sans-serif; font-size: 10.5pt; color: #1f2937; line-height: 1.45; }
h1 { font-size: 20pt; margin: 0 0 8px; } h2 { font-size: 15pt; border-bottom: 1px solid #e5e7eb; padding-bottom: 3px; margin-top: 22px; }
h2 { page-break-after: avoid; } h3 { font-size: 12.5pt; margin-top: 16px; page-break-after: avoid; } h4 { font-size: 11pt; margin-top: 12px; }
table { border-collapse: collapse; width: 100%; margin: 6px 0 10px; font-size: 9pt; page-break-inside: auto; }
th, td { border: 1px solid #d1d5db; padding: 3px 6px; vertical-align: top; text-align: left; }
th { background: #f3f4f6; } tr { page-break-inside: avoid; }
code { font-family: Consolas, monospace; font-size: 8.8pt; background: #f3f4f6; padding: 0 3px; border-radius: 3px; word-break: break-all; }
pre { background: #f6f8fa; border: 1px solid #e5e7eb; padding: 8px; font-size: 8.5pt; white-space: pre-wrap; page-break-inside: avoid; }
pre code { background: none; padding: 0; word-break: normal; }
blockquote { border-left: 4px solid #e8743b; background: #fff7ed; margin: 8px 0; padding: 6px 10px; }
img { max-width: 100%; page-break-inside: avoid; } a { color: #1d4ed8; text-decoration: none; }
"""


def inline(s: str) -> str:
    parts = re.split(r"(`[^`]+`)", s)
    out = []
    for p in parts:
        if p.startswith("`") and p.endswith("`") and len(p) > 1:
            out.append("<code>" + html.escape(p[1:-1]) + "</code>")
            continue
        p = html.escape(p, quote=False)
        p = re.sub(r"!\[([^\]]*)\]\(([^)]+)\)", r'<img alt="\1" src="\2">', p)
        p = re.sub(r"\[([^\]]+)\]\(([^)]+)\)", r'<a href="\2">\1</a>', p)
        p = re.sub(r"\*\*([^*]+)\*\*", r"<b>\1</b>", p)
        p = re.sub(r"(?<![\w*])\*([^*\n]+)\*(?![\w*])", r"<i>\1</i>", p)
        out.append(p)
    return "".join(out)


def table(rows: list[str]) -> str:
    def cells(r):
        r = r.strip().strip("|")
        return [c.strip().replace("\\|", "|") for c in re.split(r"(?<!\\)\|", r)]
    head, body = cells(rows[0]), [cells(r) for r in rows[2:]]
    h = "<table><thead><tr>" + "".join(f"<th>{inline(c)}</th>" for c in head) + "</tr></thead><tbody>"
    for r in body:
        h += "<tr>" + "".join(f"<td>{inline(c)}</td>" for c in r) + "</tr>"
    return h + "</tbody></table>"


def convert(md: str) -> str:
    lines = md.replace("\r\n", "\n").split("\n")
    out, i = [], 0
    while i < len(lines):
        ln = lines[i]
        if ln.startswith("```"):
            lang = ln[3:].strip()
            j = i + 1
            while j < len(lines) and not lines[j].startswith("```"):
                j += 1
            code = "\n".join(lines[i + 1:j])
            out.append(f'<p><img src="{MERMAID_IMAGE}" alt="sơ đồ"></p>' if lang == "mermaid"
                       else "<pre><code>" + html.escape(code) + "</code></pre>")
            i = j + 1
        elif m := re.match(r"^(#{1,6}) (.*)", ln):
            out.append(f"<h{len(m.group(1))}>{inline(m.group(2))}</h{len(m.group(1))}>")
            i += 1
        elif ln.startswith("|"):
            j = i
            while j < len(lines) and lines[j].startswith("|"):
                j += 1
            out.append(table(lines[i:j]))
            i = j
        elif ln.startswith(">"):
            j, buf = i, []
            while j < len(lines) and lines[j].startswith(">"):
                buf.append(lines[j][1:].strip())
                j += 1
            out.append("<blockquote>" + inline(" ".join(buf)) + "</blockquote>")
            i = j
        elif re.match(r"^\s*([-*]|\d+\.) ", ln):
            ordered = bool(re.match(r"^\s*\d+\. ", ln))
            items, j = [], i
            while j < len(lines) and (re.match(r"^\s*([-*]|\d+\.) ", lines[j]) or (lines[j].startswith("  ") and lines[j].strip())):
                if re.match(r"^\s*([-*]|\d+\.) ", lines[j]):
                    items.append(re.sub(r"^\s*([-*]|\d+\.) ", "", lines[j]))
                else:
                    items[-1] += " " + lines[j].strip()
                j += 1
            tag = "ol" if ordered else "ul"
            out.append(f"<{tag}>" + "".join(f"<li>{inline(x)}</li>" for x in items) + f"</{tag}>")
            i = j
        elif ln.strip() == "---":
            out.append("<hr>")
            i += 1
        elif ln.strip() == "" or ln.strip().startswith("<!--"):
            i += 1
        else:
            j, buf = i, []
            while j < len(lines) and lines[j].strip() and not re.match(r"^(#|\||>|```|\s*([-*]|\d+\.) )", lines[j]):
                buf.append(lines[j].strip())
                j += 1
            out.append("<p>" + inline(" ".join(buf)) + "</p>")
            i = j
    return "\n".join(out)


def main():
    src, dst = Path(sys.argv[1]).resolve(), Path(sys.argv[2]).resolve()
    body = convert(src.read_text(encoding="utf-8"))
    doc = f'<!DOCTYPE html><html lang="vi"><head><meta charset="utf-8"><base href="{src.parent.as_uri()}/"><style>{CSS}</style></head><body>{body}</body></html>'
    with tempfile.TemporaryDirectory() as tmp:
        page = Path(tmp) / "doc.html"
        page.write_text(doc, encoding="utf-8")
        subprocess.run([EDGE, "--headless=new", "--disable-gpu", f"--user-data-dir={tmp}/edge", "--no-pdf-header-footer",
                        f"--print-to-pdf={dst}", page.as_uri()], check=True, capture_output=True, timeout=120)
    print(f"{dst} ({os.path.getsize(dst) // 1024} KB)")


if __name__ == "__main__":
    main()
