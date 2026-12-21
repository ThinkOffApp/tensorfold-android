package com.thinkoff.tensorfold;

import android.content.Context;
import android.util.Log;

import java.time.ZoneId;

/**
 * calendar_events and calendar_read for the model. Network: run off the main thread (ChatActivity's web-call
 * thread). The log gets counts and outcomes only: never a title, the words or an address.
 */
final class CalendarTools {
    private CalendarTools() {}

    /** Google Calendar is offered to the model: connected, and Premium is active (it is a Premium feature). */
    static boolean usable(Context c) {
        return GoogleCalendar.connected(c) && BridgeAccess.open(c);
    }

    static AgentTools.Result run(Context c, AgentTools.Call call) {
        if (!GoogleCalendar.connected(c)) return failed(GoogleText.notConnected(CalendarCore.TITLE));
        if (!BridgeAccess.open(c)) return failed(GoogleText.premium(CalendarCore.TITLE));
        try {
            return once(c, call, false);
        } catch (GoogleHttp.Failure f) {
            if (f.kind != GoogleText.UNAUTHORIZED) return failed(f);
            try {
                return once(c, call, true);
            } catch (GoogleHttp.Failure again) {
                return failed(again);
            }
        }
    }

    private static AgentTools.Result once(Context c, AgentTools.Call call, boolean fresh) throws GoogleHttp.Failure {
        ZoneId zone = ZoneId.systemDefault();
        if ("calendar_read".equals(call.name)) {
            String id = CalendarCore.eventId(call.args.get("id"));
            if (id == null) return AgentTools.Result.refused("the event id is empty");
            String token = token(c, fresh);
            CalendarCore.Detail d = CalendarApi.read(token, id, zone);
            Log.i("TensorFold", "calendar: read");
            return new AgentTools.Result(CalendarCore.formatDetail(d), CalendarCore.shownRead(d.event.title), true);
        }
        CalendarCore.Parsed p = CalendarCore.request(call.args.get("from"), call.args.get("to"), CalendarCore.words(call.args),
                CalendarCore.today(zone));
        if (p.request == null) return AgentTools.Result.refused(p.error);
        String token = token(c, fresh);
        java.util.List<CalendarCore.Event> events = CalendarApi.list(token, p.request, zone);
        Log.i("TensorFold", "calendar: " + events.size() + " events");
        return new AgentTools.Result(CalendarCore.formatEvents(p.request, events), CalendarCore.shownEvents(events.size(), p.request.query), true);
    }

    private static String token(Context c, boolean fresh) throws GoogleHttp.Failure {
        String token = GoogleCalendar.token(c, fresh);
        if (token == null) throw new GoogleHttp.Failure(GoogleText.UNAUTHORIZED);
        return token;
    }

    private static AgentTools.Result failed(GoogleHttp.Failure f) {
        Log.i("TensorFold", "calendar: failed (kind " + f.kind + ")");
        return failed(GoogleText.reason(f.kind, CalendarCore.TITLE));
    }

    private static AgentTools.Result failed(String reason) {
        return new AgentTools.Result(GoogleText.forModel(reason), GoogleText.shown(CalendarCore.ICON, reason), true);
    }
}
