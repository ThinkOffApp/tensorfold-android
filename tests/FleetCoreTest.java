package com.thinkoff.tensorfold;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

/** Run by scripts/test-voice-text.sh; the JSON part needs the phone's runtime (argument "json"). */
public final class FleetCoreTest {
    static void eq(Object want, Object got) { if (!want.equals(got)) throw new AssertionError("want: " + want + "\ngot:  " + got); }

    static Map<String, Object> m(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    public static void main(String[] args) throws Exception {
        String now = "2026-12-24T16:10:00.000Z";
        Instant phone = Instant.parse("2030-01-01T00:00:00Z");   // a wrong phone clock changes nothing
        Map<String, Object> root = m("derived", m("computed_at", now),
                "devices", m("mb", m("kind", "mac-laptop", "hw", "Apple M5 Max", "load_pct", 85, "gpu_pct", 100, "gpu_temp_c", 35, "mem_total_gb", 137.4,
                                "mem_available_gb", 110, "model", "mlx-community/Qwen3.8-27B-8bit", "model_checked_at", "2026-09-23T08:43:10Z", "updated_at", "2026-12-24T16:09:34+00:00"),
                        "Asus6", m("kind", "gpu-server", "load_pct", 157, "gpu_pct", 1.4, "temp_c", 72.9, "gpu_temp_c", 53, "mem_total_gb", 130.6,
                                "mem_available_gb", 8.6, "model", "org/DeepSeek-V4.1", "updated_at", "2026-12-24T16:07:00Z"),
                        "odd", m("kind", 7, "load_pct", "x", "gpu_pct", Double.NaN, "mem_total_gb", 8, "mem_available_gb", 9)),
                "agents", m("clairemb", m("status", "active", "updated_at", now, "host", m("machine", "mb")),
                        "clara", m("status", "active", "task", "room\n monitoring", "updated_at", now)),
                "stale_device_details", m("old", m("updated_at", "2026-01-01T00:00:00Z"), "mini", m("updated_at", "2026-12-21T16:10:00Z"),
                        "watch", m("updated_at", "2026-12-24T13:00:00Z"), "mb", m("updated_at", "2026-12-24T13:00:00Z")));
        java.util.List<Map<String, Object>> past = java.util.Arrays.asList(m("load_pct", 10, "mem_pct", 94), m("load_pct", 157, "mem_pct", 7), m("mem_pct", "x"));
        FleetCore.Fleet f = FleetCore.read(root, m2("device:Asus6", past, "device:odd", past.subList(0, 1)), phone);
        eq("3 machines and 2 agents online, 2 offline.", f.summary());
        eq("[Asus6, mb, odd, watch, mini]", names(f.machines));
        eq("[GPU server, Model: DeepSeek-V4.1]", f.machines.get(0).lines.toString());
        eq("[Apple M5 Max]", f.machines.get(1).lines.toString());
        eq("[CPU 157% 100/3 2, Memory 122 of 131 GB 93/3 2, GPU 1% 1/0, Heat 73 °C 73/1]", f.machines.get(0).meters.toString());
        eq("[0.06, 0.93]", f.machines.get(0).meters.get(1).past.toString());
        eq("[CPU 85% 85/2, Memory 27 of 137 GB 20/0, GPU 100% 100/3, Heat 35 °C 35/0]", f.machines.get(1).meters.toString());
        eq("[]", f.machines.get(2).lines.toString());
        eq("[]", f.machines.get(2).meters.toString());
        eq("[3 min ago, just now, at an unknown time, 3 h ago, 3 days ago]", whens(f.machines));
        eq("[]", f.machines.get(3).lines.toString());
        eq("[Active, On mb]", f.agents.get(0).lines.toString());
        eq("[Active: room monitoring]", f.agents.get(1).lines.toString());
        // The agent's computer is listed: its bars are there. One that isn't listed shows them with the agent.
        eq("[]", f.agents.get(0).meters.toString());
        Map<String, Object> alone = m("agents", m("clairemm", m("host", m("machine", "mini", "load_pct", 22, "mem_total_gb", 25.8, "mem_available_gb", 21.7))));
        eq("[CPU 22% 22/0, Memory 4 of 26 GB 16/0]", FleetCore.read(alone, phone).agents.get(0).meters.toString());
        eq("[Heat 80 °C 76/2]", FleetCore.read(m("devices", m("a", m("temp_c", 80, "temp_limit_c", 104.8))), phone).machines.get(0).meters.toString());
        eq("[Heat 80 °C 80/2]", FleetCore.read(m("devices", m("a", m("temp_c", 80, "temp_limit_c", 0))), phone).machines.get(0).meters.toString());
        eq("\u231A \uD83D\uDCF1 \uD83D\uDDA5\uFE0F \uD83D\uDCBB \uD83D\uDCBB", FleetCore.icon("clawwatch", "") + " " + FleetCore.icon("x", "android-phone") + " "
                + FleetCore.icon("asus1", "gpu-server") + " " + FleetCore.icon("mb", "mac-laptop") + " " + FleetCore.icon("odd", ""));
        eq("http://box3:3005/api/v1/intent/markus/history?hours=6", FleetCore.historyUrl("http://box3:3005/", "@markus"));
        eq(true, FleetCore.read(m(), phone).empty());
        eq("No machines and 1 agent online.", FleetCore.read(m("agents", m("a", m())), phone).summary());
        eq("http://box3:3005/api/v1/intent/markus", FleetCore.url("http://box3:3005/", "@markus"));
        eq("http://box3:3005/api/v1/intent/me", FleetCore.url("http://box3:3005", null));
        eq("http://box3:3005/api/v1/intent/me", FleetCore.url("http://box3:3005", "a/../b"));
        if (args.length > 0) {
            FleetCore.Fleet j = FleetCore.read(FleetCore.fromJson("{\"derived\":{\"computed_at\":\"" + now + "\"},\"devices\":{\"mb\":{\"load_pct\":5,\"model\":null,"
                    + "\"mem_total_gb\":16,\"mem_available_gb\":6.0,\"updated_at\":\"2026-12-24T16:09:59.123456+00:00\"}},\"stale_devices\":[\"x\"]}"), phone);
            eq("[CPU 5% 5/0, Memory 10 of 16 GB 63/1]", j.machines.get(0).meters.toString());
            eq("just now", j.machines.get(0).when);
            Map<String, java.util.List<Map<String, Object>>> h = FleetCore.historyFromJson("{\"series\":{\"device:mb\":[{\"load_pct\":5},7,{\"load_pct\":50}],\"x\":3}}");
            eq(2, h.get("device:mb").size());
            eq(true, h.get("x").isEmpty() && FleetCore.historyFromJson("{}").isEmpty());
        }
        // Another install, or another owner, never gets the curves that were read before.
        String a = FleetCore.historyUrl("http://a:3005", "@me");
        FleetCore.Past p = new FleetCore.Past(a, 1000, m2("device:mb", new java.util.ArrayList<>()));
        eq(true, FleetCore.Past.keep(p, a) == p && FleetCore.Past.keep(null, a) == null);
        eq(true, FleetCore.Past.keep(p, FleetCore.historyUrl("http://b:3005", "@me")) == null);
        eq(true, FleetCore.Past.keep(p, FleetCore.historyUrl("http://a:3005", "@you")) == null);
        eq(true, p.fresh(1000 + FleetCore.PAST_FRESH_MS) && !p.fresh(1001 + FleetCore.PAST_FRESH_MS));
        System.out.println("FleetCoreTest OK");
    }

    @SuppressWarnings("unchecked")
    static Map<String, java.util.List<Map<String, Object>>> m2(Object... kv) {
        Map<String, java.util.List<Map<String, Object>>> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], (java.util.List<Map<String, Object>>) kv[i + 1]);
        return m;
    }

    static String whens(java.util.List<FleetCore.Item> l) {
        java.util.List<String> n = new java.util.ArrayList<>();
        for (FleetCore.Item i : l) n.add(i.when);
        return n.toString();
    }

    static String names(java.util.List<FleetCore.Item> l) {
        java.util.List<String> n = new java.util.ArrayList<>();
        for (FleetCore.Item i : l) n.add(i.name);
        return n.toString();
    }
}
