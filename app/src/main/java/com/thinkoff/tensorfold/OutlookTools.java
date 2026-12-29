package com.thinkoff.tensorfold;

import android.content.Context;

import java.io.IOException;
import java.util.List;

/** outlook_search, outlook_read, and outlook_calendar for the model. Run off the main thread. */
final class OutlookTools {
    private OutlookTools() {}

    /** Outlook is offered to the model when connected, during the free day or with Premium. */
    static boolean usable(Context c) {
        return Outlook.connected(c) && open(c);
    }

    /** With the user's own Microsoft client ID Outlook is not part of what Premium sells, so it is not locked either. */
    static boolean open(Context c) {
        return !Outlook.builtInClientId(c) || BridgeAccess.open(c);
    }

    static AgentTools.Result run(Context c, AgentTools.Call call) {
        if (!Outlook.connected(c)) return AgentTools.Result.refused("Outlook is not connected. Connect it in Settings first");
        if (!open(c)) return AgentTools.Result.refused("Outlook is part of Premium. It works again once Premium is active");
        try {
            return once(c, call, false);
        } catch (OutlookGraph.Unauthorized e) {
            try {
                return once(c, call, true);
            } catch (OutlookGraph.Unauthorized again) {
                return AgentTools.Result.refused("the Outlook session expired. Reconnect Outlook in Settings");
            } catch (IOException offline) {
                return unreachable(offline);
            }
        } catch (IOException e) {
            return unreachable(e);
        }
    }

    private static AgentTools.Result unreachable(IOException e) {
        return AgentTools.Result.refused("could not reach Microsoft Graph (" + e.getMessage() + ")");
    }

    private static AgentTools.Result once(Context c, AgentTools.Call call, boolean forceRefresh) throws IOException {
        String token = Outlook.token(c, forceRefresh);
        if (token == null) throw new OutlookGraph.Unauthorized();
        if ("outlook_read".equals(call.name)) {
            String id = OutlookCore.messageId(call.args.get("id"));
            if (id == null) return AgentTools.Result.refused("the email id is empty");
            OutlookCore.Detail d = OutlookGraph.read(token, id);
            return new AgentTools.Result(OutlookCore.formatDetail(d), "✉️ Read Outlook email: " + OutlookCore.compact(d.subject, 80), true);
        }
        if ("outlook_calendar".equals(call.name)) {
            int days = OutlookCore.calendarDays(call.args.get("days"));
            List<OutlookCore.CalendarEvent> events = OutlookGraph.calendar(token, days);
            return new AgentTools.Result(
                    OutlookCore.formatCalendar(days, events),
                    "📅 Outlook calendar: " + events.size() + (events.size() == 1 ? " event" : " events") + " (next " + days + "d)",
                    true
            );
        }
        String q = OutlookCore.query(call.args.get("query"));
        List<OutlookCore.Summary> found = OutlookGraph.search(token, q);
        String shown = q.isEmpty()
                ? "✉️ Outlook: " + found.size() + " recent" + (found.size() == 1 ? " message" : " messages")
                : "✉️ Outlook search \"" + OutlookCore.compact(q, 50) + "\": " + found.size() + (found.size() == 1 ? " result" : " results");
        return new AgentTools.Result(OutlookCore.formatSearch(q, found), shown, true);
    }
}
