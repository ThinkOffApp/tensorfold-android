package com.thinkoff.tensorfold;

import java.util.function.IntSupplier;

/**
 * The steps on our server that take more than one call, or that must be right after an answer was lost. No Android
 * classes: the tests run them against the pretend server. HostedStore gives the places where things are kept.
 */
final class HostedSteps {
    private HostedSteps() {}

    // ── This phone's key ───────────────────────────────────────────────

    /** What reading the stored key gave: none stored, read, never readable here again, or not readable just now. */
    static final int MISSING = 0, READ = 1, LOST = 2, FAILED = 3;
    /** What follows: use it, make a new one, or stop and tell the person. */
    static final int KEEP = 0, MAKE = 1, STOP = 2;

    /**
     * One failed read must not cost a person the account: it is tried once more, and then only the person decides
     * ({@code again}: they set up again or entered a return code) that a new key takes its place.
     */
    static int key(IntSupplier read, boolean again) {
        int got = read.getAsInt();
        if (got == FAILED) got = read.getAsInt();
        return got == READ ? KEEP : got == FAILED && !again ? STOP : MAKE;
    }

    // ── The account ────────────────────────────────────────────────────

    /** {@code again}: an earlier try got no answer. When the server no longer knows this phone then, that one had arrived. */
    static void delete(HostedApi api, boolean again) throws HostedApi.Problem {
        try {
            api.deleteAccount();
        } catch (HostedApi.Problem p) {
            if (!again || !p.is("key")) throw p;
        }
    }

    /**
     * Whether this phone keeps its key when the account is deleted. The server keeps out for a while the phone of somebody who
     * deletes a closed account or deletes while silenced, and it knows that phone only by its key. In every other case the key goes.
     */
    static boolean keepsKey(HostedCore.Account a) { return a.suspended || !a.silencedUntil.isEmpty(); }

    // ── The return code ────────────────────────────────────────────────

    /** The return codes on this phone. */
    interface Codes {
        /** One that is to take the place of all others and is not at the server yet; else null. */
        String next();
        String own();
        /** The server has had {@link #own}. It may have ended since: another phone can end it. */
        boolean known();
        /** Makes and stores a new own code; null when this phone cannot store it. */
        String fresh();
        void works(String code);
    }

    /** What is not at the server yet is sent. */
    static void share(HostedApi api, Codes codes) throws HostedApi.Problem {
        String next = codes.next(), own = codes.own();
        if (next != null) {
            api.saveCode(next, true);
            codes.works(next);
        } else if (own != null && !codes.known()) {
            api.saveCode(own, false);
            codes.works(own);
        }
    }

    static final class Code {
        final String code;
        /** The one this phone had does not work any more; this is a new one. */
        final boolean replaced;

        Code(String code, boolean replaced) { this.code = code; this.replaced = replaced; }
    }

    /**
     * A code that works at this moment. Entering it from this phone, which is in the account already, changes nothing
     * and says whether the server still takes it.
     */
    static Code code(HostedApi api, Codes codes) throws HostedApi.Problem {
        boolean checked = codes.next() != null || !codes.known();   // the server says so itself when it is sent now
        String own = null;
        try {
            share(api, codes);
            own = codes.own();
            if (own != null && !checked) api.recover(own);
        } catch (HostedApi.Problem p) {
            if (!p.is("code") && !(checked && p.is("invalid"))) throw p;
            own = null;
        }
        if (own != null) return new Code(own, false);
        own = codes.fresh();
        if (own == null) throw new HostedApi.Problem(0, "storage", "This phone could not store a new code.", null, 0);
        api.saveCode(own, false);
        codes.works(own);
        return new Code(own, true);
    }

    // ── Joining and leaving ────────────────────────────────────────────

    /**
     * Somebody who left is back on the same phone, without a new name. An account without posts is deleted 30 days after
     * leaving, and then the server treats this phone like any new one. The account is asked for first: "key" says that it is gone.
     */
    static HostedCore.Joined again(HostedApi api, String slug) throws HostedApi.Problem {
        try {
            return api.joinPublic(slug, null, null, null);
        } catch (HostedApi.Problem p) {
            if (p.is("terms") || p.is("name_needed") || p.is("door_closed") || p.is("not_here")) api.account();
            throw p;
        }
    }

    /**
     * After the return code brought the account back: the public rooms it is still in, or, when it had left them all, this
     * one again without a name. A person whose name was given away meanwhile gets name_taken, with a suggestion.
     */
    static java.util.List<HostedCore.Room> back(HostedApi api, String slug) throws HostedApi.Problem {
        java.util.List<HostedCore.Room> in = publicOnes(api.rooms());
        if (!in.isEmpty()) return in;
        api.joinPublic(slug, null, null, null);
        return publicOnes(api.rooms());
    }

    static java.util.List<HostedCore.Room> publicOnes(java.util.List<HostedCore.Room> all) {
        java.util.List<HostedCore.Room> out = new java.util.ArrayList<>();
        for (HostedCore.Room r : all) if (r.isPublic) out.add(r);
        return out;
    }

    /** Leaving with the posts left there. An answer that was lost shows as not_found the second time: that is done, too. */
    static void leave(HostedApi api, String slug) throws HostedApi.Problem {
        try {
            api.leave(slug);
        } catch (HostedApi.Problem p) {
            if (!p.is("not_found")) throw p;
        }
    }

    /** Deleting one post: "not there" after a lost answer means that it is done. */
    static void deletePost(HostedApi api, String slug, String id) throws HostedApi.Problem {
        try {
            api.deleteMessage(slug, id);
        } catch (HostedApi.Problem p) {
            if (!p.is("not_found")) throw p;
        }
    }
}
