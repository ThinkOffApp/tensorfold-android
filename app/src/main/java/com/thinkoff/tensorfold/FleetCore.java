package com.thinkoff.tensorfold;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The Fleet page of LocalFrontier Rooms on the phone (24 Dec 2026): which machines and AI agents report to the
 * install, from GET /api/v1/intent/{owner}. The words are the same as on the iPhone (FleetCore.swift). No Android
 * classes in the logic, so it is tested on a computer; only fromJson needs org.json.
 */
final class FleetCore {
    private FleetCore() {}

    /** One bar: how full it is (0 to 1), what it says, how close to the limit (0 fine to 3 almost full), and the last hours. */
    static final class Meter {
        final String label, reading;
        final double fill;
        final int level;
        final List<Double> past;
        Meter(String label, double percent, String reading, int level, List<Double> past) {
            this.label = label; this.fill = part(percent); this.reading = reading; this.level = level; this.past = past;
        }
        @Override public String toString() { return label + " " + reading + " " + Math.round(fill * 100) + "/" + level + (past.isEmpty() ? "" : " " + past.size()); }
    }

    static final class Item {
        final String name, icon, when;
        final boolean online;
        final List<String> lines;
        final List<Meter> meters;
        Item(String name, String icon, boolean online, String when, List<String> lines, List<Meter> meters) {
            this.name = name; this.icon = icon; this.online = online; this.when = when; this.lines = lines; this.meters = meters;
        }
    }

    static final class Fleet {
        final List<Item> machines = new ArrayList<>(), agents = new ArrayList<>();
        boolean empty() { return machines.isEmpty() && agents.isEmpty(); }

        String summary() {
            int m = online(machines), a = online(agents), off = machines.size() + agents.size() - m - a;
            return count(m, "machine") + " and " + count(a, "agent") + " online" + (off > 0 ? ", " + off + " offline" : "") + ".";
        }

        private static int online(List<Item> l) { int n = 0; for (Item i : l) if (i.online) n++; return n; }
        private static String count(int n, String what) { return (n == 0 ? "No" : "" + n) + " " + what + (n == 1 ? "" : "s"); }
    }

    /** Who to ask for: the owner this phone has posted as, or "me", which newer servers answer for a phone's own key. */
    static String url(String base, String owner) {
        String who = owner == null ? "" : owner.trim().replaceFirst("^@+", "");
        if (!who.matches("[A-Za-z0-9._-]{1,80}")) who = "me";
        return base.replaceFirst("/+$", "") + "/api/v1/intent/" + who;
    }

    static final int HISTORY_HOURS = 6;

    static String historyUrl(String base, String owner) { return url(base, owner) + "/history?hours=" + HISTORY_HOURS; }

    static final long PAST_FRESH_MS = 300_000;

    /** The samples behind the curves and the address they came from, so one install never gets the curves of another. */
    static final class Past {
        final Map<String, List<Map<String, Object>>> series;
        private final String from;
        private final long atMs;
        Past(String from, long atMs, Map<String, List<Map<String, Object>>> series) { this.from = from; this.atMs = atMs; this.series = series; }
        boolean fresh(long nowMs) { return nowMs - atMs <= PAST_FRESH_MS; }

        /** What may still be drawn for this address, or null. */
        static Past keep(Past p, String url) { return p != null && p.from.equals(url) ? p : null; }
    }

    static final long OLDEST_OFFLINE_S = 30 * 86400L, MODEL_FRESH_S = 86400L;

    static Fleet read(Map<String, Object> root, Instant phoneNow) { return read(root, Collections.emptyMap(), phoneNow); }

    /** history: "device:name" or "agent:name" with the earlier samples, oldest first. */
    static Fleet read(Map<String, Object> root, Map<String, List<Map<String, Object>>> history, Instant phoneNow) {
        // The server's own clock when it says it, so a phone with a wrong clock still shows right ages.
        Instant now = time(map(root.get("derived")).get("computed_at"));
        if (now == null) now = phoneNow;
        Fleet f = new Fleet();
        fill(f.machines, map(root.get("devices")), map(root.get("stale_device_details")), Collections.emptySet(), false, history, now);
        fill(f.agents, map(root.get("agents")), map(root.get("stale_agent_details")), map(root.get("devices")).keySet(), true, history, now);
        return f;
    }

    private static void fill(List<Item> out, Map<String, Object> online, Map<String, Object> stale, Set<String> machines, boolean agent,
                             Map<String, List<Map<String, Object>>> history, Instant now) {
        List<String> names = new ArrayList<>(online.keySet());
        names.sort(String.CASE_INSENSITIVE_ORDER);
        for (String n : names) {
            Map<String, Object> s = map(online.get(n));
            // An agent's computer has its own card with the bars; only one that has none shows them here.
            Map<String, Object> vitals = agent ? map(s.get("host")) : s;
            boolean bars = !agent || !machines.contains(text(vitals.get("machine")));
            List<Map<String, Object>> past = history.get((agent ? "agent:" : "device:") + n);
            out.add(new Item(name(n), agent ? "\uD83E\uDD16" : icon(n, text(s.get("kind"))), true, ago(time(s.get("updated_at")), now),
                    agent ? agentLines(s) : machineLines(s, now), bars ? meters(vitals, past == null ? Collections.emptyList() : past) : Collections.emptyList()));
        }
        List<String> gone = new ArrayList<>();
        for (String n : stale.keySet()) {
            Instant t = time(map(stale.get(n)).get("updated_at"));
            if (!online.containsKey(n) && t != null && now.getEpochSecond() - t.getEpochSecond() <= OLDEST_OFFLINE_S) gone.add(n);
        }
        gone.sort((x, y) -> {
            int c = time(map(stale.get(y)).get("updated_at")).compareTo(time(map(stale.get(x)).get("updated_at")));
            return c != 0 ? c : x.compareToIgnoreCase(y);
        });
        for (String n : gone) {
            out.add(new Item(name(n), agent ? "\uD83E\uDD16" : icon(n, text(map(map(stale.get(n)).get("state")).get("kind"))), false,
                    ago(time(map(stale.get(n)).get("updated_at")), now), Collections.emptyList(), Collections.emptyList()));
        }
    }

    private static List<String> machineLines(Map<String, Object> s, Instant now) {
        List<String> lines = new ArrayList<>();
        String kind = kind(text(s.get("kind"))), hw = text(s.get("hw"));
        String what = !hw.isEmpty() ? hw : kind;
        if (!what.isEmpty()) lines.add(what);
        String model = text(s.get("model"));
        Instant checked = time(s.get("model_checked_at"));
        // A model name can be left over from weeks ago: then it says nothing about now.
        if (!model.isEmpty() && (checked == null || now.getEpochSecond() - checked.getEpochSecond() <= MODEL_FRESH_S)) {
            lines.add("Model: " + model.substring(model.lastIndexOf('/') + 1));
        }
        return lines;
    }

    private static List<Meter> meters(Map<String, Object> s, List<Map<String, Object>> history) {
        List<Meter> m = new ArrayList<>();
        Double load = number(s.get("load_pct")), gpu = number(s.get("gpu_pct")), temp = number(s.get("temp_c")), limit = number(s.get("temp_limit_c"));
        if (load != null) m.add(new Meter("CPU", load, Math.round(load) + "%", usedLevel(load), past(history, "load_pct", false)));
        Double total = number(s.get("mem_total_gb")), free = number(s.get("mem_available_gb"));
        if (total != null && total > 0 && free != null && free >= 0 && free <= total) {
            double used = 100 * (total - free) / total;
            // The samples hold how much is free, the bar shows how much is used.
            m.add(new Meter("Memory", used, Math.round(total - free) + " of " + Math.round(total) + " GB", usedLevel(used), past(history, "mem_pct", true)));
        }
        if (gpu != null) m.add(new Meter("GPU", gpu, Math.round(gpu) + "%", usedLevel(gpu), past(history, "gpu_pct", false)));
        if (temp == null) temp = number(s.get("gpu_temp_c"));
        if (temp != null) {
            // Against the limit the machine tells itself; most chips slow down near 100 °C.
            double of = 100 * temp / (limit != null && limit >= 40 && limit <= 150 ? limit : 100);
            m.add(new Meter("Heat", of, Math.round(temp) + " °C", of < 60 ? 0 : of < 75 ? 1 : of < 90 ? 2 : 3, Collections.emptyList()));
        }
        return m;
    }

    private static int usedLevel(double percent) { return percent <= 50 ? 0 : percent <= 75 ? 1 : percent <= 90 ? 2 : 3; }

    private static double part(double percent) { return Math.max(0, Math.min(1, percent / 100)); }

    private static List<Double> past(List<Map<String, Object>> samples, String key, boolean free) {
        List<Double> out = new ArrayList<>();
        for (Map<String, Object> p : samples) {
            Double v = number(p.get(key));
            if (v != null) out.add(part(free ? 100 - v : v));
        }
        return out.size() < 2 ? Collections.emptyList() : out;
    }

    static String icon(String name, String kind) {
        String k = kind(kind);
        if (k.isEmpty()) k = kind(name);
        if (k.equals("Watch")) return "\u231A";
        if (k.equals("Phone") || k.equals("Tablet")) return "\uD83D\uDCF1";
        return k.contains("erver") || k.equals("Mac mini") ? "\uD83D\uDDA5\uFE0F" : "\uD83D\uDCBB";
    }

    private static List<String> agentLines(Map<String, Object> s) {
        List<String> lines = new ArrayList<>();
        String status = text(s.get("status")), task = text(s.get("task"));
        if (task.isEmpty()) task = text(s.get("last_task"));
        if (!status.isEmpty()) status = status.substring(0, 1).toUpperCase(Locale.ROOT) + status.substring(1);
        String line = status.isEmpty() ? task : task.isEmpty() ? status : status + ": " + task;
        if (!line.isEmpty()) lines.add(line);
        String machine = text(map(s.get("host")).get("machine"));
        if (!machine.isEmpty()) lines.add("On " + machine);
        return lines;
    }

    static String kind(String k) {
        k = k.toLowerCase(Locale.ROOT);
        if (k.contains("server")) return k.contains("gpu") ? "GPU server" : "Server";
        if (k.contains("watch")) return "Watch";
        if (k.contains("phone") || k.contains("mobile") || k.contains("android")) return "Phone";
        if (k.contains("tablet") || k.contains("ipad")) return "Tablet";
        if (k.contains("mini")) return "Mac mini";
        if (k.contains("mac")) return "Mac";
        return k.contains("laptop") || k.contains("desktop") ? "Computer" : "";
    }

    static String ago(Instant t, Instant now) {
        if (t == null) return "at an unknown time";
        long s = now.getEpochSecond() - t.getEpochSecond();
        if (s < 60) return "just now";
        if (s < 3600) return s / 60 + " min ago";
        if (s < 48 * 3600) return s / 3600 + " h ago";
        return s / 86400 + " days ago";
    }

    private static String name(String n) { return clip(n.replaceFirst("^@+", "")); }

    private static String clip(String s) {
        s = s.replaceAll("\\s+", " ").trim();
        return s.length() <= 80 ? s : s.substring(0, 79) + "…";
    }

    private static String text(Object o) { return o instanceof String ? clip((String) o) : ""; }

    private static Double number(Object o) {
        if (!(o instanceof Number)) return null;
        double d = ((Number) o).doubleValue();
        return Double.isNaN(d) || Double.isInfinite(d) ? null : d;
    }

    private static Instant time(Object o) {
        try { return o instanceof String ? OffsetDateTime.parse((String) o).toInstant() : null; } catch (Exception e) { return null; }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) { return o instanceof Map ? (Map<String, Object>) o : Collections.emptyMap(); }

    /** The parts read() looks at, as plain maps. */
    static Map<String, Object> fromJson(String json) throws org.json.JSONException { return plain(new org.json.JSONObject(json)); }

    static Map<String, List<Map<String, Object>>> historyFromJson(String json) throws org.json.JSONException {
        Map<String, List<Map<String, Object>>> out = new HashMap<>();
        org.json.JSONObject series = new org.json.JSONObject(json).optJSONObject("series");
        if (series == null) return out;
        for (Iterator<String> it = series.keys(); it.hasNext(); ) {
            String k = it.next();
            org.json.JSONArray a = series.optJSONArray(k);
            List<Map<String, Object>> l = new ArrayList<>();
            for (int i = 0; a != null && i < a.length(); i++) if (a.optJSONObject(i) != null) l.add(plain(a.optJSONObject(i)));
            out.put(k, l);
        }
        return out;
    }

    private static Map<String, Object> plain(org.json.JSONObject o) {
        Map<String, Object> m = new HashMap<>();
        for (Iterator<String> it = o.keys(); it.hasNext(); ) {
            String k = it.next();
            Object v = o.opt(k);
            if (v instanceof org.json.JSONObject) m.put(k, plain((org.json.JSONObject) v));
            else if (v != org.json.JSONObject.NULL) m.put(k, v);
        }
        return m;
    }
}
