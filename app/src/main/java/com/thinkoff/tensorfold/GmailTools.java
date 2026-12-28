package com.thinkoff.tensorfold;

import android.content.Context;

import java.io.IOException;

/** gmail_search and gmail_read for the model. Network: run off the main thread (ChatActivity's web-call thread). */
final class GmailTools {
    private GmailTools() {}

    /** Gmail is offered to the model: connected, and Premium is active (Gmail is a Premium feature). */
    static boolean usable(Context c) {
        return Gmail.connected(c) && BridgeAccess.open(c);
    }

    static AgentTools.Result run(Context c, AgentTools.Call call) {
        if (!Gmail.connected(c)) return AgentTools.Result.refused("Gmail is not connected. Connect it in Settings first");
        if (!BridgeAccess.open(c)) return AgentTools.Result.refused("Gmail is part of Premium. It works again once Premium is active");
        try {
            return once(c, call, false);
        } catch (GmailMail.Unauthorized e) {
            try {
                return once(c, call, true);
            } catch (GmailMail.Unauthorized again) {
                return AgentTools.Result.refused("the Gmail session expired. Reconnect Gmail in Settings");
            } catch (IOException offline) {
                return unreachable(offline);
            }
        } catch (IOException e) {
            return unreachable(e);
        }
    }

    private static AgentTools.Result unreachable(IOException e) {
        return AgentTools.Result.refused("could not reach Gmail" + (e instanceof GoogleHttp.Failure ? "" : " (" + e.getMessage() + ")"));
    }

    /**
     * "Search Gmail for my next flight": the app searches, reads the emails found and gives the model the one naming
     * the nearest day ahead. Without such a day, the plain search result. Network: off the main thread.
     */
    static AgentTools.Result next(Context c, String query) {
        if (!Gmail.connected(c)) return AgentTools.Result.refused("Gmail is not connected. Connect it in Settings first");
        if (!BridgeAccess.open(c)) return AgentTools.Result.refused("Gmail is part of Premium. It works again once Premium is active");
        try {
            return nextOnce(c, query, false);
        } catch (GmailMail.Unauthorized e) {
            try {
                return nextOnce(c, query, true);
            } catch (GmailMail.Unauthorized again) {
                return AgentTools.Result.refused("the Gmail session expired. Reconnect Gmail in Settings");
            } catch (IOException offline) {
                return unreachable(offline);
            }
        } catch (IOException e) {
            return unreachable(e);
        }
    }

    /** With a bad connection the person gets an answer from the emails read so far, not minutes of waiting. */
    private static final long READ_ALL_MS = 30_000;

    private static AgentTools.Result nextOnce(Context c, String query, boolean fresh) throws IOException {
        String token = Gmail.token(c, fresh);
        if (token == null) throw new GmailMail.Unauthorized();
        String q = GmailCore.query(query);
        java.util.List<GmailCore.Summary> found = GmailMail.search(token, q);
        java.util.List<String> bodies = new java.util.ArrayList<>();
        int read = 0;
        long end = android.os.SystemClock.elapsedRealtime() + READ_ALL_MS;
        for (GmailCore.Summary m : found) {
            String body = "";
            for (int tries = 0; tries < 2 && android.os.SystemClock.elapsedRealtime() < end; tries++) {
                try {
                    body = GmailMail.read(token, m.id, 60_000).body;
                    read++;
                    break;
                } catch (GmailMail.Unauthorized e) {
                    throw e;
                } catch (IOException ignored) {
                }
            }
            bodies.add(body);
        }
        String shown = "📧 Gmail: " + found.size() + " for “" + GmailCore.compact(q, 60) + "”";
        String next = GmailCore.formatNext(q, found, bodies, new java.util.Date(), java.util.TimeZone.getDefault());
        android.util.Log.i("TensorFold", "gmail next: " + found.size() + " emails, " + read + " read, "
                + (next != null ? "one picked" : "no day ahead"));
        int missed = found.size() - read;
        if (next != null && missed > 0) next += "\nThe app could not read " + missed + " of these emails. Say so in a few words: a nearer date may be in there.";
        if (next != null) return new AgentTools.Result(next, shown + ", nearest date picked", true);
        String list = GmailCore.formatSearch(q, found);
        if (missed > 0) list += "\nThe app looked for a day ahead in these emails but could not read " + missed + " of them. Say so in a few words.";
        return new AgentTools.Result(list, shown, true);
    }

    private static AgentTools.Result once(Context c, AgentTools.Call call, boolean fresh) throws IOException {
        String token = Gmail.token(c, fresh);
        if (token == null) throw new GmailMail.Unauthorized();
        if ("gmail_read".equals(call.name)) {
            String id = GmailCore.id(call.args.get("id"));
            if (id == null) return AgentTools.Result.refused("the email id is empty");
            GmailCore.Detail d = GmailMail.read(token, id);
            return new AgentTools.Result(GmailCore.formatDetail(d), "📧 Read: " + GmailCore.compact(d.subject, 80), true);
        }
        String q = GmailCore.query(call.args.get("query"));
        java.util.List<GmailCore.Summary> found = GmailMail.search(token, q);
        return new AgentTools.Result(GmailCore.formatSearch(q, found), "📧 Gmail: " + found.size() + " for “" + GmailCore.compact(q, 60) + "”", true);
    }
}
