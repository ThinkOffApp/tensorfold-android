#!/usr/bin/env python3
"""Build a self-contained HTML performance report from a Beta 31 profile ZIP.

Compares lab arm 0 (stock: same as upstream 0.7.3 full-agent chat, optimizations off)
to arm 1 (Callo + code stop) and arm 2 (fork optimized: LiveAnswer + hybrid coding).

Usage: python3 charts31.py LF-beta31-profile.zip [-o report.html]
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from html import escape
from zipfile import ZipFile

ARM_STOCK, ARM_CALLO, ARM_OPT = 0, 1, 2
LABELS = (
    "Stock (upstream 0.7.3 style)",
    "Callo + stops",
    "Fork optimized",
)
COLORS = ("#94a3b8", "#c4b5fd", "#34d399")


def _records(text: str, tag: str) -> list[dict]:
    p = tag + " "
    return [json.loads(line[len(p) :]) for line in text.splitlines() if line.startswith(p)]


def _footer_metrics(text: str) -> dict[str, float]:
    out: dict[str, float] = {}
    m = re.search(r"Beta 31 (\d+)/48 correct", text)
    if m:
        out["quick_correct"] = float(m.group(1))
    m = re.search(r"Time saved vs agent ([0-9.]+)%", text)
    if m:
        out["quick_saved_pct"] = float(m.group(1))
    for key, pat in (
        ("agent_combined_s", r"Agent shell [^·]+ · JS [^·]+ · combined ([0-9.]+)s"),
        ("hybrid_combined_s", r"Hybrid \+ compact code shell [^·]+ · combined ([0-9.]+)s"),
        ("hybrid_saved_pct", r"combined [0-9.]+s · ([0-9.]+)% saved"),
    ):
        m = re.search(pat, text)
        if m:
            out[key] = float(m.group(1))
    return out


def analyze(lab: str) -> dict:
    quick = _records(lab, "QUICK27")
    work = _records(lab, "WORK28")
    fresh = [r for r in quick if r.get("group") != "repeat"]

    def arm_stats(arm: int) -> dict:
        rows = [r for r in fresh if r["arm"] == arm]
        ms = sum(r["ms"] for r in rows)
        base = sum(r["ms"] for r in fresh if r["arm"] == ARM_STOCK) or 1
        return {
            "correct": sum(r["right"] for r in rows),
            "n": len(rows) or 48,
            "ms": ms,
            "saved_pct": 100.0 * (1 - ms / base),
        }

    shell_ms = [0, 0, 0]
    code_ms = [0, 0, 0]
    shell_pass = [0, 0, 0]
    code_pass = [0, 0, 0]
    shell_step = [[0, 0, 0], [0, 0, 0], [0, 0, 0]]  # fail, patch, verdict
    for w in work:
        arm = w["arm"]
        g = w["group"]
        if g == "shell":
            shell_ms[arm] += w["ms"]
            shell_pass[arm] += 1 if w["status"] == "pass" else 0
            for i, s in enumerate(w["steps"]):
                shell_step[arm][i] += s["ms"]
        elif g == "code":
            code_ms[arm] += w["ms"]
            code_pass[arm] += 1 if w["status"] == "pass" else 0

    footer = _footer_metrics(lab)
    quick_arms = [arm_stats(a) for a in range(3)]
    combined = [shell_ms[a] + code_ms[a] for a in range(3)]
    base_combined = combined[ARM_STOCK] or 1

    return {
        "quick": quick_arms,
        "footer": footer,
        "shell_ms": shell_ms,
        "shell_pass": shell_pass,
        "shell_step": shell_step,
        "code_ms": code_ms,
        "code_pass": code_pass,
        "combined_ms": combined,
        "combined_saved": [100.0 * (1 - combined[a] / base_combined) for a in range(3)],
        "finished": "Finished pass=beta31" in lab,
        "structural": "Structural failures: 0" in lab,
    }


def _bar_svg(
    title: str,
    items: list[tuple[str, float, str]],
    unit: str,
    max_val: float | None = None,
) -> str:
    w, h, bar_h, gap = 640, 40 + len(items) * 36, 22, 14
    if not max_val:
        max_val = max(v for _, v, _ in items) or 1.0
    rows = []
    y = 36
    for label, val, color in items:
        width = int(420 * (val / max_val)) if max_val else 0
        rows.append(
            f'<text x="0" y="{y + 16}" class="lbl">{escape(label)}</text>'
            f'<rect x="200" y="{y}" width="{width}" height="{bar_h}" rx="4" fill="{color}"/>'
            f'<text x="{210 + width}" y="{y + 16}" class="val">{val:.1f}{escape(unit)}</text>'
        )
        y += bar_h + gap
    return (
        f'<svg viewBox="0 0 {w} {y + 8}" class="chart" role="img" aria-label="{escape(title)}">'
        f'<text x="0" y="20" class="h">{escape(title)}</text>{"".join(rows)}</svg>'
    )


def render_html(data: dict, source: str) -> str:
    q = data["quick"]
    items_time = [
        (LABELS[i], data["combined_ms"][i] / 1000.0, COLORS[i]) for i in range(3)
    ]
    items_quick = [
        (LABELS[i], q[i]["correct"], COLORS[i]) for i in range(3)
    ]
    step_stock = data["shell_step"][ARM_STOCK]
    step_opt = data["shell_step"][ARM_OPT]
    step_items = [
        ("Read steps (stock)", step_stock[0] + step_stock[2], COLORS[0]),
        ("Read steps (optimized)", step_opt[0] + step_opt[2], COLORS[2]),
        ("Patch step (stock)", step_stock[1], COLORS[0]),
        ("Patch step (optimized)", step_opt[1], COLORS[2]),
    ]
    saved = data["combined_saved"][ARM_OPT]
    foot = data["footer"]
    note = (
        "Stock (arm 0) matches ThinkOffApp v0.7.3 chat behavior: full agent, "
        "Callo quick answers off — no LiveAnswer or Beta 28+ lab shortcuts. "
        "Fork optimized (arm 2) is this build with routing enabled."
    )
    gate = "PASS" if data["finished"] and data["structural"] else "INCOMPLETE"
    return f"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width, initial-scale=1"/>
<title>LocalFrontier Beta 31 · Christmas performance</title>
<style>
:root {{ --bg:#0f1419; --card:#1a2332; --text:#e7ecf3; --muted:#8b9cb3; }}
body {{ margin:0; font:16px/1.45 system-ui,sans-serif; background:var(--bg); color:var(--text); }}
main {{ max-width:720px; margin:0 auto; padding:20px 16px 48px; }}
h1 {{ font-size:1.35rem; margin:0 0 8px; }}
.sub {{ color:var(--muted); font-size:0.9rem; margin-bottom:20px; }}
.card {{ background:var(--card); border-radius:12px; padding:16px; margin:16px 0; }}
.badge {{ display:inline-block; padding:4px 10px; border-radius:999px; font-size:0.85rem;
  background:#14532d; color:#bbf7d0; }}
.badge.warn {{ background:#422006; color:#fde68a; }}
.chart {{ width:100%; height:auto; display:block; }}
.chart .h {{ font-weight:600; fill:var(--text); font-size:14px; }}
.chart .lbl {{ fill:var(--muted); font-size:12px; }}
.chart .val {{ fill:var(--text); font-size:12px; }}
.kpi {{ display:grid; grid-template-columns:1fr 1fr; gap:12px; }}
.kpi div {{ background:#111827; border-radius:8px; padding:12px; }}
.kpi strong {{ font-size:1.4rem; display:block; }}
.foot {{ font-size:0.85rem; color:var(--muted); margin-top:24px; }}
</style>
</head>
<body>
<main>
<h1>Beta 31 · Christmas preview</h1>
<p class="sub">Source: {escape(source)} · Gates: <span class="badge{"" if gate == "PASS" else " warn"}">{gate}</span></p>
<div class="kpi card">
  <div><strong>{saved:.1f}%</strong>agentic combined time saved (optimized vs stock)</div>
  <div><strong>{q[ARM_OPT]["correct"]:.0f}/48</strong>short answers (optimized)</div>
  <div><strong>{data["shell_pass"][ARM_OPT]}/12</strong>shell repairs (optimized)</div>
  <div><strong>{data["code_pass"][ARM_OPT]}/8</strong>HumanEval JS (optimized)</div>
</div>
<div class="card">{_bar_svg("Fresh short answers · correct / 48", items_quick, "", 48)}</div>
<div class="card">{_bar_svg("Agentic workload · shell + JS wall time (seconds)", items_time, "s")}</div>
<div class="card">{_bar_svg("Shell repair · where time goes (ms)", step_items, " ms", max(step_stock[0]+step_stock[2], step_stock[1], 1))}</div>
<p class="foot">{escape(note)}</p>
</main>
</body>
</html>"""


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("zip", help="LF-beta31-profile.zip")
    ap.add_argument("-o", "--output", default="-", help="HTML path or - for stdout")
    args = ap.parse_args()
    with ZipFile(args.zip) as z:
        lab = z.read("lab.txt").decode()
    data = analyze(lab)
    html = render_html(data, args.zip)
    if args.output == "-":
        sys.stdout.write(html)
    else:
        with open(args.output, "w", encoding="utf-8") as f:
            f.write(html)
        print(f"Wrote {args.output}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())