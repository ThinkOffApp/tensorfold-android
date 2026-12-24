package com.thinkoff.tensorfold;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Self-contained HTML charts for Beta 31 lab shares (mirrors s26/tools/charts31.py). */
final class LabCharts {
    private static final String[] LABELS = {
        "Stock (upstream 0.7.3 style)",
        "Callo + stops",
        "Fork optimized",
    };
    private static final String[] COLORS = {"#94a3b8", "#c4b5fd", "#34d399"};

    static File writeBeta31(File labTxt) throws Exception {
        Metrics m = parse(labTxt);
        File html = new File(labTxt.getParentFile(), "LF-beta31-performance.html");
        try (FileOutputStream out = new FileOutputStream(html)) {
            out.write(render(m).getBytes(StandardCharsets.UTF_8));
        }
        return html;
    }

    static Metrics parse(File labTxt) throws Exception {
        StringBuilder text = new StringBuilder();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(labTxt), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) text.append(line).append('\n');
        }
        return parse(text.toString());
    }

    static Metrics parse(String text) throws Exception {
        Metrics m = new Metrics();
        m.finished = text.contains("Finished pass=beta31");
        m.structural = text.contains("Structural failures: 0");
        int[][] shellStep = new int[3][3];
        for (String line : text.split("\n")) {
            if (line.startsWith("WORK28 ")) {
                JSONObject w = new JSONObject(line.substring(7));
                int arm = w.getInt("arm");
                if ("shell".equals(w.getString("group"))) {
                    m.shellMs[arm] += w.getLong("ms");
                    if ("pass".equals(w.optString("status"))) m.shellPass[arm]++;
                    JSONArray steps = w.getJSONArray("steps");
                    for (int i = 0; i < 3 && i < steps.length(); i++) {
                        shellStep[arm][i] += steps.getJSONObject(i).getInt("ms");
                    }
                } else if ("code".equals(w.getString("group"))) {
                    m.codeMs[arm] += w.getLong("ms");
                    if ("pass".equals(w.optString("status"))) m.codePass[arm]++;
                }
            } else if (line.startsWith("QUICK27 ")) {
                JSONObject q = new JSONObject(line.substring(8));
                if ("repeat".equals(q.optString("group"))) continue;
                int arm = q.getInt("arm");
                m.quickMs[arm] += q.getInt("ms");
                if (q.optBoolean("right")) m.quickCorrect[arm]++;
            }
        }
        m.shellStepStock = shellStep[0];
        m.shellStepOpt = shellStep[2];
        for (int a = 0; a < 3; a++) m.combinedMs[a] = m.shellMs[a] + m.codeMs[a];
        long base = m.combinedMs[0] > 0 ? m.combinedMs[0] : 1;
        m.combinedSavedOpt = 100.0 * (1.0 - (double) m.combinedMs[2] / base);
        Matcher beta = Pattern.compile("Beta 31 (\\d+)/48 correct").matcher(text);
        if (beta.find()) m.footerQuickCorrect = Integer.parseInt(beta.group(1));
        return m;
    }

    static String render(Metrics m) {
        String gate = m.finished && m.structural ? "PASS" : "INCOMPLETE";
        double saved = m.combinedSavedOpt;
        StringBuilder charts = new StringBuilder();
        charts.append(barChart("Fresh short answers · correct / 48", new double[]{
            m.quickCorrect[0], m.quickCorrect[1], m.quickCorrect[2]}, 48, "", LABELS, COLORS));
        charts.append(barChart("Agentic workload · seconds (shell + JS)", new double[]{
            m.combinedMs[0] / 1000.0, m.combinedMs[1] / 1000.0, m.combinedMs[2] / 1000.0}, 0, "s", LABELS, COLORS));
        int readStock = m.shellStepStock[0] + m.shellStepStock[2];
        int readOpt = m.shellStepOpt[0] + m.shellStepOpt[2];
        double stepMax = Math.max(readStock, Math.max(m.shellStepStock[1], 1));
        charts.append(barChartMs("Shell repair · read vs patch (ms)",
            new String[]{"Read steps (stock)", "Read steps (optimized)", "Patch step (stock)", "Patch step (optimized)"},
            new double[]{readStock, readOpt, m.shellStepStock[1], m.shellStepOpt[1]},
            new String[]{COLORS[0], COLORS[2], COLORS[0], COLORS[2]}, stepMax));
        return "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\"/>"
            + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"/>"
            + "<title>LocalFrontier Beta 31 · Christmas performance</title>"
            + "<style>:root{--bg:#0f1419;--card:#1a2332;--text:#e7ecf3;--muted:#8b9cb3}"
            + "body{margin:0;font:16px/1.45 system-ui,sans-serif;background:var(--bg);color:var(--text)}"
            + "main{max-width:720px;margin:0 auto;padding:20px 16px 48px}"
            + "h1{font-size:1.35rem;margin:0 0 8px}.sub{color:var(--muted);font-size:.9rem;margin-bottom:20px}"
            + ".card{background:var(--card);border-radius:12px;padding:16px;margin:16px 0}"
            + ".badge{display:inline-block;padding:4px 10px;border-radius:999px;font-size:.85rem;background:#14532d;color:#bbf7d0}"
            + ".kpi{display:grid;grid-template-columns:1fr 1fr;gap:12px}"
            + ".kpi div{background:#111827;border-radius:8px;padding:12px}.kpi strong{font-size:1.4rem;display:block}"
            + ".chart{width:100%;height:auto;display:block}.chart .h{font-weight:600;fill:var(--text);font-size:14px}"
            + ".chart .lbl{fill:var(--muted);font-size:12px}.chart .val{fill:var(--text);font-size:12px}"
            + ".foot{font-size:.85rem;color:var(--muted);margin-top:24px}</style></head><body><main>"
            + "<h1>Beta 31 · Christmas preview</h1>"
            + "<p class=\"sub\">On-device lab report · Gates: <span class=\"badge\">" + gate + "</span></p>"
            + "<div class=\"kpi card\">"
            + kpi(String.format(Locale.US, "%.1f%%", saved), "agentic time saved vs stock")
            + kpi(m.footerQuickCorrect > 0 ? m.footerQuickCorrect + "/48" : m.quickCorrect[2] + "/48", "short answers (optimized)")
            + kpi(m.shellPass[2] + "/12", "shell repairs")
            + kpi(m.codePass[2] + "/8", "HumanEval JS")
            + "</div>" + charts
            + "<p class=\"foot\">Stock matches ThinkOffApp v0.7.3 with Callo quick answers off. "
            + "Optimized is this fork with LiveAnswer routing and hybrid coding.</p>"
            + "</main></body></html>";
    }

    private static String kpi(String val, String label) {
        return "<div><strong>" + escape(val) + "</strong>" + escape(label) + "</div>";
    }

    private static String barChart(String title, double[] vals, double maxHint, String unit,
                                 String[] labels, String[] colors) {
        double max = maxHint;
        for (double v : vals) max = Math.max(max, v);
        if (max < 1) max = 1;
        return barChartMs(title, labels, vals, colors, max, unit);
    }

    private static String barChartMs(String title, String[] labels, double[] vals, String[] colors, double max) {
        return barChartMs(title, labels, vals, colors, max, " ms");
    }

    private static String barChartMs(String title, String[] labels, double[] vals, String[] colors, double max, String unit) {
        int barH = 22, gap = 14, y = 36;
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < labels.length; i++) {
            int width = (int) (420 * (vals[i] / max));
            rows.append(String.format(Locale.US,
                "<text x=\"0\" y=\"%d\" class=\"lbl\">%s</text>"
                    + "<rect x=\"200\" y=\"%d\" width=\"%d\" height=\"%d\" rx=\"4\" fill=\"%s\"/>"
                    + "<text x=\"%d\" y=\"%d\" class=\"val\">%.1f%s</text>",
                y + 16, escape(labels[i]), y, width, barH, colors[i % colors.length],
                210 + width, y + 16, vals[i], unit));
            y += barH + gap;
        }
        int h = y + 8;
        return String.format(Locale.US,
            "<div class=\"card\"><svg viewBox=\"0 0 640 %d\" class=\"chart\" role=\"img\">"
                + "<text x=\"0\" y=\"20\" class=\"h\">%s</text>%s</svg></div>",
            h, escape(title), rows);
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    static final class Metrics {
        boolean finished, structural;
        int footerQuickCorrect;
        final long[] shellMs = new long[3];
        final long[] codeMs = new long[3];
        final long[] combinedMs = new long[3];
        final int[] shellPass = new int[3];
        final int[] codePass = new int[3];
        final int[] quickCorrect = new int[3];
        final long[] quickMs = new long[3];
        int[] shellStepStock = new int[3];
        int[] shellStepOpt = new int[3];
        double combinedSavedOpt;
    }
}