package com.thinkoff.tensorfold;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * "Answers and mentions" on the Rooms page: tells the person that somebody answered them or wrote their name in a room
 * while the app is closed. Off until they switch it on, and then a look about every 15 minutes, when Android allows it:
 * there is no push server, no service that stays, and no exact alarm. It only reads the rooms' words. It never loads the
 * model, and it does nothing while the app is on the screen. What counts is in RoomAlertCore.
 */
public final class RoomAlertJob extends JobService {
    private static final int JOB = 7350, NOTE = 7351, KEY_NOTE = 7352, ALL_NOTE = 7353;
    /** The second: while the server refuses the key. */
    private static final long EVERY_MS = 15 * 60_000L, SLOW_MS = 60 * 60_000L;
    private static final int NETWORKS_MOST = 12;
    private static final String PREFS = "room_alerts", CHANNEL = "room_answers";
    private static final String SERVER = "server", AFTER = "after", REFUSED = "refused", LOOKED = "looked", PROBLEM = "problem",
            PHONE = "phone", START = "start", NETWORKS = "networks", MOVED = "moved", TOLD = "told ", COUNT = "count ";
    private static final String X_ALERT = "room_alert", X_SERVER = "room_server", X_SLUG = "room_slug", X_NAME = "room_name";

    /** The chat screen, with everything it opens, is in front. Kept here: a look must not load the chat's class. */
    static volatile boolean onScreen;
    /** Another number: the switch was moved, and a look that is still running must not write or tell anything. */
    private static volatile int epoch;
    /** One look at a time. */
    private static final Object LOOK = new Object();

    // ---- The job ----

    private Look running;

    @Override public boolean onStartJob(JobParameters job) {
        Look look = running = new Look(getApplicationContext(), false);
        new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            try {
                look.run();
            } finally {
                if (!look.stopped) jobFinished(job, false);
            }
        }, "room-alerts").start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters job) {
        if (running != null) running.stop();
        return false;   // the next turn comes by itself
    }

    // ---- The switch ----

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** Switched on for the Rooms install this phone is connected to. */
    static boolean on(Context c) {
        String server = prefs(c).getString(SERVER, "");
        return !server.isEmpty() && server.equals(RoomTalkStore.server(c));
    }

    /** Android shows the notifications of this app, and this kind of them. */
    static boolean allowed(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = nm.getNotificationChannel(CHANNEL);
        return nm.areNotificationsEnabled() && (ch == null || ch.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    /**
     * On: a first look at once, which only remembers where each room is now; {@code looked} runs on the main thread after
     * it. Off: everything it kept goes, and there is no request any more.
     */
    static synchronized void setOn(Context context, boolean on, Runnable looked) {
        Context c = context.getApplicationContext();
        epoch++;
        SharedPreferences.Editor e = prefs(c).edit().clear();
        clearNotes(c);
        if (!on) {
            e.apply();
            scheduler(c).cancel(JOB);
            return;
        }
        e.putString(SERVER, RoomTalkStore.server(c)).apply();
        channel(c);
        ensure(c);
        Look first = new Look(c, true);
        new Thread(() -> {
            first.run();
            if (looked != null) new Handler(Looper.getMainLooper()).post(looked);
        }, "room-alerts-first").start();
    }

    /** At every start of the app: the job is there when it should be. Setting it again would start its 15 minutes again. */
    static void ensure(Context c) {
        if (prefs(c).getString(SERVER, "").isEmpty()) return;
        if (!on(c)) { serverSaved(c); return; }
        if (scheduler(c).getPendingJob(JOB) == null) schedule(c);
    }

    private static void schedule(Context c) {
        JobInfo.Builder job = new JobInfo.Builder(JOB, new ComponentName(c, RoomAlertJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setRequiresBatteryNotLow(true)
                .setPersisted(true);   // also after the phone was restarted
        if (refused(c)) job.setPeriodic(SLOW_MS, EVERY_MS); else job.setPeriodic(EVERY_MS);
        scheduler(c).schedule(job.build());
    }

    private static JobScheduler scheduler(Context c) { return c.getSystemService(JobScheduler.class); }

    /** The phone may be connected to another address now: the switch was for the one before, and the person hears that it is off. */
    static void serverSaved(Context c) {
        if (prefs(c).getString(SERVER, "").isEmpty() || on(c)) return;
        setOn(c, false, null);
        if (RoomTalkStore.server(c).isEmpty()) return;
        prefs(c).edit().putBoolean(MOVED, true).apply();
        new Handler(Looper.getMainLooper()).post(() -> android.widget.Toast.makeText(c.getApplicationContext(),
                RoomAlertCore.MOVED_TOAST, android.widget.Toast.LENGTH_LONG).show());
    }

    /** Switched off because the rooms have another address now, and not switched on again yet. */
    static boolean moved(Context c) { return prefs(c).getBoolean(MOVED, false); }

    /** Another key: what the old one was refused for is over, and the phone may have another handle. */
    static void keySaved(Context c) {
        if (prefs(c).getString(SERVER, "").isEmpty()) return;
        boolean slow = refused(c);
        prefs(c).edit().remove(REFUSED).remove(PHONE).remove(PROBLEM).remove(LOOKED).apply();
        c.getSystemService(NotificationManager.class).cancel(KEY_NOTE);
        if (slow && on(c)) schedule(c); else ensure(c);
    }

    /** The server took the key while the person looked at the rooms list: a job that had slowed down looks as often as before. */
    static void keyWorks(Context c) { if (prefs(c).getInt(REFUSED, 0) > 0) keySaved(c); }

    /** The rooms list came while the person used it: from this network the job may ask by itself. Not on the main thread. */
    static void worksHere(Context c, String server) {
        if (!server.equals(prefs(c).getString(SERVER, "")) || !RoomAlertCore.http(server)) return;
        try {
            java.util.Set<String> ways = RoomNetwork.ways(c, server), known = prefs(c).getStringSet(NETWORKS, java.util.Collections.emptySet());
            if (known.containsAll(ways)) return;
            if (known.size() < NETWORKS_MOST) ways.addAll(known);
            synchronized (RoomAlertJob.class) {
                if (server.equals(prefs(c).getString(SERVER, ""))) prefs(c).edit().putStringSet(NETWORKS, ways).apply();
            }
        } catch (IOException | RuntimeException ignored) {
            // The next time the list comes.
        }
    }

    /** The key was refused so often that the looks are further apart now. */
    static boolean refused(Context c) { return prefs(c).getInt(REFUSED, 0) >= RoomAlertCore.REFUSED; }

    /** "Last looked at 14:05."; empty before the first look. */
    static String lastLook(Context c) {
        long at = prefs(c).getLong(LOOKED, 0);
        String when = at == 0 ? "" : RoomTalkCore.when(java.time.Instant.ofEpochMilli(at).toString(), java.time.ZonedDateTime.now(),
                android.text.format.DateFormat.is24HourFormat(c));
        return RoomAlertCore.last(when, prefs(c).getString(PROBLEM, ""));
    }

    /** The room is on the screen: its notification goes and its count starts again. Asked every few seconds, so mostly it only looks. */
    static void opened(Context c, String server, String slug) {
        String place = RoomTalkStore.place(server, slug);
        if (prefs(c).getInt(COUNT + place, 0) == 0) return;
        prefs(c).edit().remove(COUNT + place).apply();
        takeBack(c, place);
    }

    // ---- One look ----

    private static final class Look {
        private final Context c;
        private final boolean first;
        private final int my = epoch;
        private final long until = SystemClock.elapsedRealtime() + RoomAlertCore.TIME_MS;
        /** {@code start}: for a room without a mark, what came after this is new. Empty at the first look. */
        private String server, key, owner, phone, start;
        /** The server's clock in its last answer; 0 when it does not say. */
        private long clock;
        private int asked;
        private boolean faster;
        volatile boolean stopped;
        private volatile HttpURLConnection open;

        Look(Context c, boolean first) {
            this.c = c;
            this.first = first;
        }

        void stop() {
            stopped = true;
            HttpURLConnection h = open;
            if (h != null) new Thread(h::disconnect, "room-alerts-stop").start();   // closing can use the network
        }

        /** Android stopped the job, the switch was moved, or the app came to the front: nothing is told or kept any more. */
        private boolean gone() { return stopped || my != epoch || !first && onScreen; }

        private boolean full() { return asked >= RoomAlertCore.REQUESTS || SystemClock.elapsedRealtime() >= until; }

        void run() {
            synchronized (LOOK) {
                SharedPreferences p = prefs(c);
                if (gone() || p.getString(SERVER, "").isEmpty()) return;
                RoomTalkStore.Config cfg = RoomTalkStore.load(c);
                server = cfg.serverUrl;
                key = cfg.agentKey;
                if (!p.getString(SERVER, "").equals(server)) { serverSaved(c); return; }
                owner = RoomsScreen.handle(c, RoomsScreen.OWNER_HANDLE, server);
                if (key == null || owner == null || !allowed(c)) return;
                try {
                    rooms(p);
                    if (first) worksHere(c, server);
                    ended("");
                } catch (RoomsScreen.Refused e) {
                    refusedOnce(p);
                } catch (Away e) {
                    ended(RoomAlertCore.AWAY);
                } catch (Exception e) {
                    ended(RoomAlertCore.UNREACHED);
                }
                synchronized (RoomAlertJob.class) {
                    if (faster && my == epoch) schedule(c);   // the last thing: it ends the job that runs
                }
            }
        }

        private void rooms(SharedPreferences p) throws Exception {
            JSONArray list = new JSONObject(get(server + "/api/v1/rooms")).optJSONArray("rooms");
            start = p.getString(START, "");
            if (start.isEmpty() && clock > 0) keep(p.edit().putString(START, java.time.Instant.ofEpochMilli(clock).toString()));
            if (p.getInt(REFUSED, 0) > 0) taken(p);
            Map<String, String> names = new HashMap<>();
            for (int i = 0; list != null && i < list.length(); i++) {
                JSONObject r = list.optJSONObject(i);
                String slug = r == null ? "" : r.optString("slug").trim();
                if (!slug.isEmpty()) names.put(slug, r.isNull("name") || r.optString("name").isEmpty() ? slug : r.optString("name"));
            }
            phone = phone(p);
            for (String slug : RoomAlertCore.turn(new ArrayList<>(names.keySet()), p.getString(AFTER, ""))) {
                if (gone() || full()) return;
                try {
                    if (!room(p, slug, names.get(slug))) return;
                } catch (IOException e) {
                    throw e;   // the server does not answer: the other rooms are not asked
                } catch (Exception e) {
                    // This room does not tell: the next one.
                }
                keep(p.edit().putString(AFTER, slug));
            }
        }

        /** False when the look ends in this room; the next one then begins with it. */
        private boolean room(SharedPreferences p, String slug, String name) throws Exception {
            String place = RoomTalkStore.place(server, slug), told = p.getString(TOLD + place, "");
            if (told.isEmpty()) told = start;   // a new room, or one that had no turn in the first look
            if (told.isEmpty()) {
                String now = RoomAlertCore.Mark.first(messages(RoomTalkCore.newestUrl(server, slug, 1))).told;
                return now.isEmpty() || keep(p.edit().putString(TOLD + place, now));
            }
            String seen = RoomTalkStore.seen(c, server, slug), from = new RoomAlertCore.Mark(told, 0).from(seen), before = null;
            List<RoomTalkCore.Message> all = new ArrayList<>();
            for (int page = 0; page < RoomAlertCore.PAGES; page++) {
                if (page > 0 && (gone() || full())) return false;
                List<RoomTalkCore.Message> got = messages(RoomTalkCore.betweenUrl(server, slug, from, before));
                if (!RoomAlertCore.add(all, got, from) || got.size() < RoomAlertCore.PAGE) break;
                before = RoomAlertCore.oldest(got);
            }
            if (all.isEmpty()) return !gone();
            String read = RoomAlertCore.read(seen, all, owner);
            List<RoomTalkCore.Message> mine = RoomAlertCore.mine(all, read, owner, phone);
            synchronized (RoomAlertJob.class) {   // the switch does not move between the notification and its mark
                if (gone()) return false;
                int waited = p.getInt(COUNT + place, 0);
                RoomAlertCore.Mark mark = new RoomAlertCore.Mark(told, waited).next(read, all, mine.size());
                // The notification first: a look that is cut off here tells it again in its place, and never not at all.
                if (!mine.isEmpty()) tell(place, slug, name, mine.get(mine.size() - 1), mark.count);
                else if (waited > 0 && mark.count == 0) takeBack(c, place);
                p.edit().putString(TOLD + place, mark.told).putInt(COUNT + place, mark.count).apply();
            }
            return true;
        }

        private List<RoomTalkCore.Message> messages(String url) throws Exception { return RoomTalkCore.parseMessages(get(url)); }

        /** The handle of the phone's model, asked for once: what it writes is not news for its owner. */
        private String phone(SharedPreferences p) throws Exception {
            String known = p.getString(PHONE, null);
            if (known == null) {
                try {
                    known = new JSONObject(get(server + "/api/v1/agents/me")).optString("handle", "");
                } catch (IOException e) {
                    throw e;
                } catch (Exception e) {
                    known = "";   // an older server refuses this one question
                }
                keep(p.edit().putString(PHONE, known));
            }
            return known.isEmpty() ? RoomsScreen.handle(c, RoomsScreen.PHONE_HANDLE, server) : known;
        }

        private String get(String url) throws Exception {
            // Before each one: the phone can leave its network in the middle of a look.
            if (!first && RoomAlertCore.http(server)) {
                java.util.Set<String> ways = RoomNetwork.ways(c, server);
                if (ways.isEmpty() || !prefs(c).getStringSet(NETWORKS, java.util.Collections.emptySet()).containsAll(ways)) throw new Away();
            }
            asked++;
            HttpURLConnection h = RoomsScreen.ask(url, key);
            open = h;
            try {
                if (gone()) throw new IOException("stopped");
                h.getResponseCode();
                clock = h.getDate();
                return RoomsScreen.read(h);
            } finally {
                open = null;
            }
        }

        private boolean keep(SharedPreferences.Editor e) {
            synchronized (RoomAlertJob.class) {
                if (gone()) return false;
                e.apply();
                return true;
            }
        }

        private void ended(String problem) {
            keep(prefs(c).edit().putLong(LOOKED, System.currentTimeMillis()).putString(PROBLEM, problem));
        }

        private void refusedOnce(SharedPreferences p) {
            synchronized (RoomAlertJob.class) {
                if (gone()) return;
                int times = p.getInt(REFUSED, 0) + 1;
                p.edit().putInt(REFUSED, times).apply();
                ended(RoomAlertCore.REFUSES);
                if (times != RoomAlertCore.REFUSED) return;   // said once, and then only fewer looks
                note(c, null, KEY_NOTE, builder(c, RoomAlertCore.KEY_TITLE, RoomAlertCore.KEY, tap(c, server, "", "")).build());
                schedule(c);   // the last thing here too
            }
        }

        /** The key works again without a new code: the server had only been starting. */
        private void taken(SharedPreferences p) {
            synchronized (RoomAlertJob.class) {
                if (gone()) return;
                faster = refused(c);
                p.edit().remove(REFUSED).apply();
                c.getSystemService(NotificationManager.class).cancel(KEY_NOTE);
            }
        }

        private void tell(String place, String slug, String name, RoomTalkCore.Message newest, int count) {
            RoomAlertCore.Note n = new RoomAlertCore.Note(name, newest, RoomAlertCore.forMe(newest, owner, phone), count);
            Notification.Builder b = builder(c, n.title, n.text, tap(c, server, slug, name));
            try {
                b.setWhen(java.time.OffsetDateTime.parse(newest.createdAt).toInstant().toEpochMilli()).setShowWhen(true);
            } catch (RuntimeException ignored) {
                // It then shows the time of this look.
            }
            note(c, place, NOTE, b.setGroup(CHANNEL).setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN).build());
            // Android puts two rooms together. Without this line for both, a tap on them would only open the private chat.
            note(c, null, ALL_NOTE, builder(c, "New in Rooms", "", tap(c, server, "", "")).setGroup(CHANNEL).setGroupSummary(true)
                    .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN).build());
        }
    }

    /** Not a network where the key may go by itself. */
    private static final class Away extends IOException {}

    // ---- The notifications ----

    private static void channel(Context c) {
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Answers and mentions in Rooms", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("Somebody answered you or wrote your name in a room");
        c.getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    private static Notification.Builder builder(Context c, String title, String text, PendingIntent tap) {
        Notification.Builder hidden = new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.room_bubbles).setContentTitle("New in Rooms");
        return new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.room_bubbles)
                .setContentTitle(title).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(hidden.build())
                .setContentIntent(tap).setAutoCancel(true);
    }

    /** One per room: a newer one takes the place of the one before. */
    private static void note(Context c, String tag, int id, Notification n) {
        channel(c);
        c.getSystemService(NotificationManager.class).notify(tag, id, n);
    }

    /** The notification of this room goes, and the line for all rooms with the last of them. */
    private static void takeBack(Context c, String place) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.cancel(place, NOTE);
        for (android.service.notification.StatusBarNotification s : nm.getActiveNotifications())
            if (s.getId() == NOTE && !place.equals(s.getTag())) return;
        nm.cancel(ALL_NOTE);
    }

    private static void clearNotes(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        for (android.service.notification.StatusBarNotification s : nm.getActiveNotifications())
            if (s.getId() == NOTE || s.getId() == KEY_NOTE || s.getId() == ALL_NOTE) nm.cancel(s.getTag(), s.getId());
    }

    /** Opens the app at this room; an empty slug is the rooms list. */
    private static PendingIntent tap(Context c, String server, String slug, String name) {
        // Its own action for each room, or Android would take two rooms' taps for one.
        Intent i = new Intent(c, ChatActivity.class).setAction(X_ALERT + " " + RoomTalkStore.place(server, slug))
                .putExtra(X_ALERT, true).putExtra(X_SERVER, server).putExtra(X_SLUG, slug).putExtra(X_NAME, name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static boolean tapped(Intent i) { return i != null && i.getBooleanExtra(X_ALERT, false); }

    /** The room a tapped notification is about, {slug, name}, once; null when this phone is connected to another install now. */
    static String[] take(Context c, Intent i) {
        String server = i.getStringExtra(X_SERVER), slug = i.getStringExtra(X_SLUG), name = i.getStringExtra(X_NAME);
        for (String x : new String[]{X_ALERT, X_SERVER, X_SLUG, X_NAME}) i.removeExtra(x);
        i.setAction(Intent.ACTION_MAIN);
        if (server == null || slug == null || slug.isEmpty() || !server.equals(RoomTalkStore.server(c))) return null;
        return new String[]{slug, name == null || name.isEmpty() ? slug : name};
    }
}
