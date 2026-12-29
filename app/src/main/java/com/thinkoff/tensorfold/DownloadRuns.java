package com.thinkoff.tensorfold;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The downloads DownloadService runs now, and what its one notification says about them. The service, its locks and
 * its notification stay until the last one has ended. No Android in here, see DownloadRunsTest.
 */
final class DownloadRuns {
    private static final class Run {
        final String name;
        String line = "Starting download…";
        int pct = -1;
        boolean waiting;

        Run(String name) { this.name = name; }
    }

    private final Map<String, Run> runs = new LinkedHashMap<>();

    /** False when this model is downloading already. */
    boolean begin(String id, String name) {
        if (runs.containsKey(id)) return false;
        runs.put(id, new Run(name));
        return true;
    }

    /** False when it had ended before: a download that was cut off still reports for a moment. */
    boolean end(String id) { return runs.remove(id) != null; }

    boolean none() { return runs.isEmpty(); }

    java.util.List<String> ids() { return new java.util.ArrayList<>(runs.keySet()); }

    boolean progress(String id, String line, int pct) {
        Run r = runs.get(id);
        if (r == null) return false;
        r.line = line;
        r.pct = pct;
        return true;
    }

    /** {@code waiting}: it waits for the network and needs nothing kept awake for it. */
    void waiting(String id, boolean waiting) {
        Run r = runs.get(id);
        if (r != null) r.waiting = waiting;
    }

    /** One of them is at work, not waiting for the network. */
    boolean working() {
        for (Run r : runs.values()) if (!r.waiting) return true;
        return false;
    }

    String title() {
        return runs.size() == 1 ? runs.values().iterator().next().name : runs.size() + " models";
    }

    /** One download: what it does now. More: how far each one is. */
    String text() {
        if (runs.size() == 1) return runs.values().iterator().next().line;
        StringBuilder s = new StringBuilder();
        for (Run r : runs.values()) s.append(s.length() == 0 ? "" : " · ").append(r.name).append(' ').append(Math.max(0, r.pct)).append('%');
        return s.toString();
    }

    /** For the bar: the average, or -1 while none has begun. */
    int pct() {
        int sum = 0;
        boolean begun = false;
        for (Run r : runs.values()) {
            begun |= r.pct >= 0;
            sum += Math.max(0, r.pct);
        }
        return begun ? sum / runs.size() : -1;
    }
}
