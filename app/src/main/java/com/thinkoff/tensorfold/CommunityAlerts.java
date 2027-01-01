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

import java.util.ArrayList;
import java.util.List;

/**
 * "Answers and mentions" of the community: off until the person switches it on in the room's menu, and then a look about
 * every 15 minutes, when Android allows it. Only the server says which posts are for them. It has its own switch, job and
 * channel, apart from those of the person's own Rooms (RoomAlertJob), and ends when they leave.
 */
public final class CommunityAlerts extends JobService {
    private static final int JOB = 7360, NOTE = 7360, PAGES = 5;
    private static final long EVERY_MS = 15 * 60_000L;
    private static final String CHANNEL = "community_answers", X_ALERT = "community_alert", X_SLUG = "community_slug";
    /** Another number: the switch was moved, and a look that is still running must not write or tell anything. */
    private static volatile int epoch;

    private volatile HostedApi.Call running;

    @Override public boolean onStartJob(JobParameters job) {
        HostedApi.Call call = running = new HostedApi.Call();
        new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            look(getApplicationContext(), false, call);
            jobFinished(job, false);
        }, "community-alerts").start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters job) {
        if (running != null) running.end();
        return false;   // the next turn comes by itself
    }

    // ── The switch ─────────────────────────────────────────────────────

    /** Android shows the notifications of this app, and this kind of them. */
    static boolean allowed(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel ch = nm.getNotificationChannel(CHANNEL);
        return nm.areNotificationsEnabled() && (ch == null || ch.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    /** On: a first look at once, which only remembers where each room is now. Off: there is no request any more. */
    static void setOn(Context context, boolean on) {
        Context c = context.getApplicationContext();
        if (!on && !HostedStore.alerts(c)) return;
        epoch++;
        HostedStore.alerts(c, on);
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        for (android.service.notification.StatusBarNotification s : nm.getActiveNotifications()) if (s.getId() == NOTE) nm.cancel(s.getTag(), NOTE);
        if (!on) {
            c.getSystemService(JobScheduler.class).cancel(JOB);
            return;
        }
        channel(c);
        ensure(c);
        new Thread(() -> look(c, true, new HostedApi.Call()), "community-alerts-first").start();
    }

    /** At every start of the app: the job is there when it should be, and only then. */
    static void ensure(Context c) {
        JobScheduler s = c.getSystemService(JobScheduler.class);
        boolean wanted = Community.joined(c) && HostedStore.alerts(c), there = s.getPendingJob(JOB) != null;
        if (wanted && !there) s.schedule(new JobInfo.Builder(JOB, new ComponentName(c, CommunityAlerts.class)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setRequiresBatteryNotLow(true).setPersisted(true).setPeriodic(EVERY_MS).build());
        else if (!wanted && there) s.cancel(JOB);
    }

    // ── One look ───────────────────────────────────────────────────────

    private static void look(Context c, boolean first, HostedApi.Call call) {
        final int my = epoch;
        if (!Community.joined(c) || !HostedStore.alerts(c)) { ensure(c); return; }
        for (HostedStore.Place p : HostedStore.rooms(c)) {
            if (!first && RoomAlertJob.onScreen) return;   // the person is in the app and sees it there
            long cursor = HostedStore.cursor(c, p.slug), told = HostedStore.told(c, p.slug);
            try {
                List<HostedCore.Answer> answers = new ArrayList<>();
                if (cursor < 0) {
                    answers.add(Community.call(c, api -> api.newest(p.slug)));
                } else {
                    long at = cursor;
                    for (int i = 0; i < PAGES; i++) {
                        final long after = at;
                        HostedCore.Answer a = Community.call(c, api -> api.messages(p.slug, after, 0, call));
                        answers.add(a);
                        at = a.cursor;
                        if (!a.more) break;
                    }
                }
                String shown = HostedStore.shown(c, p.slug);
                HostedCore.Look l = new HostedCore.Look(cursor, told, HostedStore.seen(c, p.slug), shown, answers);
                synchronized (CommunityAlerts.class) {
                    if (my != epoch || !first && RoomAlertJob.onScreen) return;
                    if (cursor >= 0 && l.newest != null) {
                        tell(c, p, l);
                        shown = l.newest.id;
                    } else if (l.takenBack) {   // what was removed in the room does not stay on the lock screen
                        c.getSystemService(NotificationManager.class).cancel(p.slug, NOTE);
                        shown = "";
                    }
                    HostedStore.looked(c, p.slug, l.cursor, l.told, shown);
                }
            } catch (HostedApi.Problem no) {
                if (no.is("not_found")) { HostedStore.leftRoom(c, p.slug); continue; }
                // The room itself says what is wrong when the person opens it. Asking on would change nothing.
                if (!no.passing() && !no.is(HostedApi.Problem.UNREAD)) setOn(c, false);
                return;
            }
        }
    }

    // ── The notification ───────────────────────────────────────────────

    private static void channel(Context c) {
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Answers and mentions in the community", NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("Somebody in the LocalFrontier community answered you or wrote your name");
        c.getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }

    private static void tell(Context c, HostedStore.Place p, HostedCore.Look l) {
        channel(c);
        String title = CommunityText.alertTitle(l.count), text = CommunityText.alertText(l.newest);
        Intent i = new Intent(c, ChatActivity.class).setAction(X_ALERT + " " + p.slug).putExtra(X_ALERT, true).putExtra(X_SLUG, p.slug).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Notification hidden = new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.room_bubbles).setContentTitle("New in the community").build();
        Notification.Builder b = new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.room_bubbles).setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text)).setCategory(Notification.CATEGORY_MESSAGE)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(hidden)
                .setContentIntent(PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)).setAutoCancel(true);
        long at = HostedCore.millis(l.newest.createdAt);
        if (at > 0) b.setWhen(at).setShowWhen(true);
        c.getSystemService(NotificationManager.class).notify(p.slug, NOTE, b.build());
    }

    /** The room is on the screen, or was left: its notification goes. */
    static void opened(Context c, String slug) {
        if (HostedStore.shown(c, slug).isEmpty()) return;
        HostedStore.shown(c, slug, "");
        c.getSystemService(NotificationManager.class).cancel(slug, NOTE);
    }

    static boolean tapped(Intent i) { return i != null && i.getBooleanExtra(X_ALERT, false); }

    /** The room a tapped notification is about, once; null when this person is not in it any more. */
    static HostedStore.Place take(Context c, Intent i) {
        String slug = i.getStringExtra(X_SLUG);
        i.removeExtra(X_ALERT);
        i.removeExtra(X_SLUG);
        i.setAction(Intent.ACTION_MAIN);
        if (Community.on()) for (HostedStore.Place p : HostedStore.rooms(c)) if (p.slug.equals(slug)) return p;
        return null;
    }
}
