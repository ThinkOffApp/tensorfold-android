package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * The empty chat's starters: each shows something a cloud chatbot can't (a live page made on the phone, a private
 * question answered on the phone) and opens the mode it needs. The same wording as the iPhone app, for advanced users
 * (16 Dec 2026: the thank-you note had to go); this app has no file attach, so "Ask privately" is a private
 * question in plain words instead of the iPhone's contract question.
 * The fourth, "Today", is one of 30 prompts picked by the day of the year (the iPhone's DailyStarter list).
 */
final class Starters {
    private Starters() {}

    /** CANVAS turns Canvas on before sending; TEXT turns it off, so the answer comes as text. */
    enum Action { CANVAS, TEXT }

    static final class Starter {
        final String label, icon, prompt;
        final Action action;

        Starter(String label, String icon, String prompt, Action action) {
            this.label = label;
            this.icon = icon;
            this.prompt = prompt;
            this.action = action;
        }
    }

    static final List<Starter> FIXED = List.of(
            new Starter("Build", "🔨", "Build Tetris with touch controls, levels and a high score.", Action.CANVAS),
            // An ant farm, for the team's history (the first rooms were called Ant Farm).
            new Starter("Simulate", "🐜",
                    "Simulate an ant farm: ants dig tunnels, follow pheromone trails and carry food home.", Action.CANVAS),
            new Starter("Ask privately", "🔒",
                    "Check this SSH server config for security mistakes: PermitRootLogin yes, PasswordAuthentication yes, Port 22.",
                    Action.TEXT));

    /** One "Today" prompt: a Canvas toy (canvas true) or a question in plain words. */
    static final class Daily {
        final String prompt;
        final boolean canvas;

        Daily(String prompt, boolean canvas) {
            this.prompt = prompt;
            this.canvas = canvas;
        }
    }

    /** The iPhone's DailyStarter.all, word for word and in the same order. */
    static final List<Daily> ALL = List.of(
            new Daily("A double pendulum that shows chaos, with a fading trail.", true),
            new Daily("Explain how a KV cache works and why it limits context length.", false),
            new Daily("Conway's Game of Life I can draw on, with play, pause and step.", true),
            new Daily("Write a Python script that finds duplicate files by SHA-256, with tests.", false),
            new Daily("A Mandelbrot set I can zoom into by tapping.", true),
            new Daily("Compare B-trees and LSM-trees: when would you pick each?", false),
            new Daily("Bubble, merge and quick sort racing side by side on the same data.", true),
            new Daily("Explain mixture-of-experts and why a 35B model can run on a phone.", false),
            new Daily("A* pathfinding: I draw walls, it finds and animates the route.", true),
            new Daily("Design a SQL schema for a library with loans and holds, with indexes.", false),
            new Daily("A physics sandbox: tap to drop boxes and balls that collide and stack.", true),
            new Daily("TCP versus QUIC: the real trade-offs, with numbers where you can.", false),
            new Daily("A Web Audio synth with oscillator, filter and ADSR sliders.", true),
            new Daily("Write an async Python scraper with rate limiting and retries.", false),
            new Daily("The solar system with true orbital periods and a speed slider.", true),
            new Daily("Explain quantization (FP16, INT8, NVFP4) and what each costs in quality.", false),
            new Daily("Fourier circles drawing a square wave, with a slider for the term count.", true),
            new Daily("Show how a digital signature proves who sent a message, worked through.", false),
            new Daily("Particles that flow like a fluid around my finger.", true),
            new Daily("Find the bug: def avg(xs): return sum(xs) / len(xs)", false),
            new Daily("A tiny neural net learning XOR, drawing its decision boundary live.", true),
            new Daily("Write a regex for IPv4 addresses and test it on tricky cases.", false),
            new Daily("Voronoi diagram: colour each 4-pixel square by its nearest point; drag points by finger.", true),
            new Daily("How does Signal's double ratchet protect old messages if a key leaks?", false),
            new Daily("An L-system tree with sliders for angle, length and depth.", true),
            new Daily("Explain the CAP theorem using a real outage as the example.", false),
            new Daily("Snake that speeds up, with a high score kept between games.", true),
            new Daily("Derive the variance of a sum of two correlated random variables.", false),
            new Daily("A 3D wireframe cube and torus I can rotate by dragging.", true),
            new Daily("Write a bash one-liner for the 10 largest files in a folder, then explain it.", false));

    /** The prompt for the day of the year (1 to 366) of `day`, going round the list: the same all day. */
    static Daily pick(Calendar day, List<Daily> list) {
        if (list.isEmpty()) throw new IllegalArgumentException("empty list");
        int d = day.get(Calendar.DAY_OF_YEAR);
        return list.get((Math.max(1, d) - 1) % list.size());
    }

    static Daily pick(Calendar day) {
        return pick(day, ALL);
    }

    /** The three fixed starters and the day's own one. */
    static List<Starter> forDay(Calendar day) {
        Daily today = pick(day);
        List<Starter> out = new ArrayList<>(FIXED);
        out.add(new Starter("Today", "☀️", today.prompt, today.canvas ? Action.CANVAS : Action.TEXT));
        return out;
    }
}
