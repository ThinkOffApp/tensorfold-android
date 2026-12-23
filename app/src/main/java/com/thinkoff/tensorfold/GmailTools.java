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
            } catch (IOException again) {
                return AgentTools.Result.refused("the Gmail session expired. Reconnect Gmail in Settings");
            }
        } catch (IOException e) {
            return AgentTools.Result.refused("could not reach Gmail (" + e.getMessage() + ")");
        }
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
            } catch (IOException again) {
                return AgentTools.Result.refused("the Gmail session expired. Reconnect Gmail in Settings");
            }
        } catch (IOException e) {
            return AgentTools.Result.refused("could not reach Gmail (" + e.getMessage() + ")");
        }
    }

    private static AgentTools.Result nextOnce(Context c, String query, boolean fresh) throws IOException {
        String token = Gmail.token(c, fresh);
        if (token == null) throw new GmailMail.Unauthorized();
        String q = GmailCore.query(query);
        java.util.List<GmailCore.Summary> found = GmailMail.search(token, q);
        java.util.List<String> bodies = new java.util.ArrayList<>();
        int read = 0;
        for (GmailCore.Summary m : found) {
            String body = "";
            try {
                body = GmailMail.read(token, m.id, 60_000).body;
                read++;
            } catch (GmailMail.Unauthorized e) {
                throw e;
            } catch (IOException ignored) {
            }
            bodies.add(body);
        }
        String shown = "📧 Gmail: " + found.size() + " for “" + GmailCore.compact(q, 60) + "”";
        String next = GmailCore.formatNext(q, found, bodies, new java.util.Date(), java.util.TimeZone.getDefault());
        android.util.Log.i("TensorFold", "gmail next: " + found.size() + " emails, " + read + " read, "
                + (next != null ? "one picked" : "no day ahead"));
        if (next != null) return new AgentTools.Result(next, shown + ", nearest date picked", true);
        return new AgentTools.Result(GmailCore.formatSearch(q, found), shown, true);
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
