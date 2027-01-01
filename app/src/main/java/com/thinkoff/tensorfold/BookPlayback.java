package com.thinkoff.tensorfold;

/** Main-thread page state. Every change invalidates late image, speech and timer callbacks. */
final class BookPlayback {
    final int count;
    private int index;
    private long revision;
    private boolean playing, ended;

    BookPlayback(int count, int start) {
        if (count < 1) throw new IllegalArgumentException("Empty book");
        this.count = count;
        index = Math.max(0, Math.min(start, count - 1));
    }

    int index() { return index; }
    boolean playing() { return playing; }
    boolean ended() { return ended; }
    long revision() { return revision; }

    void play() {
        if (ended) index = 0;
        ended = false;
        playing = true;
        revision++;
    }

    void pause() {
        playing = false;
        revision++;
    }

    void previous() {
        if (index > 0) index--;
        ended = false;
        revision++;
    }

    void next() {
        if (index + 1 < count) index++;
        else {
            playing = false;
            ended = true;
        }
        revision++;
    }

    boolean complete(long page) {
        if (!playing || page != revision) return false;
        next();
        return true;
    }

    static long readingMs(String text) {
        int words = text.trim().split("\\s+").length;
        return Math.max(4500L, 1200L + Math.max(words * 430L, text.codePointCount(0, text.length()) * 67L));
    }
}
