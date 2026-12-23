package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * The Calendar API v3 calls, read-only, on the primary calendar, straight from the phone to Google. Runs off the
 * main thread. Only the dates, the optional search words and an event id are sent. What the model sees is shaped by
 * CalendarCore.
 */
final class CalendarApi {
    private CalendarApi() {}

    /** events.list: up to MAX_EVENTS events, one per occurrence (singleEvents), in start order. */
    static List<CalendarCore.Event> list(String token, CalendarCore.Request r, ZoneId zone) throws GoogleHttp.Failure {
        String url = CalendarCore.API + "/events?singleEvents=true&orderBy=startTime&maxResults=" + CalendarCore.MAX_EVENTS
                + "&timeMin=" + GoogleHttp.enc(CalendarCore.timeBound(r.from, zone))
                + "&timeMax=" + GoogleHttp.enc(CalendarCore.timeBound(CalendarCore.addDays(r.to, 1), zone))
                + "&timeZone=" + GoogleHttp.enc(zone.getId())
                + "&fields=" + GoogleHttp.enc("items(id,summary,location,start,end)")
                + (r.query.isEmpty() ? "" : "&q=" + GoogleHttp.enc(r.query));
        List<CalendarCore.Event> out = new ArrayList<>();
        try {
            JSONArray items = new JSONObject(GoogleHttp.get(token, url)).optJSONArray("items");
            for (int i = 0; items != null && i < items.length() && out.size() < CalendarCore.MAX_EVENTS; i++) {
                CalendarCore.Event e = event(items.getJSONObject(i));
                if (e != null) out.add(e);
            }
        } catch (JSONException e) {
            throw new GoogleHttp.Failure(GoogleText.BAD);
        }
        return out;
    }

    /** events.get. Attendees are only counted: their addresses are not even asked for. */
    static CalendarCore.Detail read(String token, String id, ZoneId zone) throws GoogleHttp.Failure {
        String url = CalendarCore.API + "/events/" + id + "?timeZone=" + GoogleHttp.enc(zone.getId())
                + "&fields=" + GoogleHttp.enc("id,summary,location,description,start,end,htmlLink,attendees(responseStatus)");
        try {
            JSONObject o = new JSONObject(GoogleHttp.get(token, url));
            CalendarCore.Event e = event(o);
            if (e == null) throw new GoogleHttp.Failure(GoogleText.BAD);
            JSONArray attendees = o.optJSONArray("attendees");
            return new CalendarCore.Detail(e, CalendarCore.descriptionText(o.optString("description")),
                    attendees == null ? 0 : attendees.length(), o.optString("htmlLink"));
        } catch (JSONException e) {
            throw new GoogleHttp.Failure(GoogleText.BAD);
        }
    }

    /** The account's address: the primary calendar's id. Shown in Settings only, never logged. */
    static String email(String token) throws GoogleHttp.Failure {
        try {
            String id = new JSONObject(GoogleHttp.get(token, CalendarCore.API + "?fields=id")).optString("id");
            if (!id.contains("@")) throw new GoogleHttp.Failure(GoogleText.BAD);
            return id;
        } catch (JSONException e) {
            throw new GoogleHttp.Failure(GoogleText.BAD);
        }
    }

    private static CalendarCore.Event event(JSONObject o) {
        JSONObject s = o.optJSONObject("start"), e = o.optJSONObject("end");
        return CalendarCore.event(o.optString("id"), o.optString("summary"), o.optString("location"),
                s == null ? null : CalendarCore.moment(s.optString("dateTime", null), s.optString("date", null)),
                e == null ? null : CalendarCore.moment(e.optString("dateTime", null), e.optString("date", null)));
    }
}
