package com.thinkoff.tensorfold;

import java.util.List;
import java.util.Locale;

/**
 * What the models on the phone take, and the question asked once a new one is ready while others are still there
 * (24 Dec 2026: old models should not pile up). Nothing is ever deleted without the person's own tap: a wrong
 * guess could cost a 47 GB download.
 */
final class ModelStorage {
    static final class Item {
        final String name;
        final long bytes;

        Item(String name, long bytes) {
            this.name = name;
            this.bytes = bytes;
        }
    }

    private ModelStorage() {
    }

    static String gb(long bytes) {
        return String.format(Locale.US, "%.1f GB", bytes / 1e9);
    }

    /** "2 models take 50.0 GB. 80.0 GB is free." free below 0 means unknown. */
    static String summary(List<Item> items, long free) {
        long sum = 0;
        for (Item i : items) sum += i.bytes;
        String used = items.isEmpty() ? "No model is here yet."
                : items.size() == 1 ? "One model takes " + gb(sum) + "." : items.size() + " models take " + gb(sum) + ".";
        return free < 0 ? used : used + " " + gb(free) + " is free.";
    }

    /** The button on the download card. Swiping the app away is not enough while Server mode or Phone control is on. */
    static final String CLOSE = "Close LocalFrontier";

    /** After a delete. {@code held}: the model was used since the app started, so its space is not free yet. */
    static String deleted(String name, boolean held) {
        return name + " deleted" + (held ? ". Its space comes back when another model has answered or the app has closed." : "");
    }

    /** On the download card, under what is free now. */
    static String held(long bytes) { return "A deleted model still takes " + gb(bytes) + ". Tap " + CLOSE + " to get it back, then open the app again."; }

    /** Instead of "Not enough storage" when the space of a deleted model is all that is missing, else null. */
    static String closeFirst(long need, long free, long held) {
        if (held <= 0 || need <= free || need > free + held) return null;
        return "The deleted model still takes its space. Tap " + CLOSE + " below, then open the app and download again.";
    }

    /** The text of the question after a download, or null when no other model is on the phone. */
    static String question(List<Item> others) {
        if (others.isEmpty()) return null;
        List<Item> sorted = new java.util.ArrayList<>(others);
        sorted.sort((a, b) -> Long.compare(b.bytes, a.bytes));
        StringBuilder s = new StringBuilder("You also have ");
        for (int i = 0; i < sorted.size(); i++) {
            if (i > 0) s.append(i == sorted.size() - 1 ? " and " : ", ");
            s.append(sorted.get(i).name).append(" (").append(gb(sorted.get(i).bytes)).append(")");
        }
        return s.append(". Keep ").append(sorted.size() == 1 ? "it" : "them").append(", or delete what you no longer use?").toString();
    }
}
