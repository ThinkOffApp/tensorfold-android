package com.thinkoff.tensorfold;

import android.content.Intent;
import android.net.Uri;

import com.google.android.play.core.appupdate.AppUpdateInfo;
import com.google.android.play.core.appupdate.AppUpdateManager;
import com.google.android.play.core.appupdate.AppUpdateManagerFactory;
import com.google.android.play.core.appupdate.AppUpdateOptions;
import com.google.android.play.core.install.InstallStateUpdatedListener;
import com.google.android.play.core.install.model.AppUpdateType;
import com.google.android.play.core.install.model.InstallStatus;
import com.google.android.play.core.install.model.UpdateAvailability;

/**
 * Play builds. Installed from Google Play: Play's In-App Updates, flexible flow. A quiet bar says an update is out;
 * Update asks Play (Play shows its own confirmation), Play downloads it in the background, and "Restart to update"
 * installs it. Not now (or declining in Play's dialog) holds until the next version. This build has no install
 * permission (Play does not allow it), so a copy installed some other way only gets a bar that opens the Play page.
 */
final class ChannelUpdates {
    private ChannelUpdates() {}

    static final int REQUEST = 4711;
    private static AppUpdateManager manager;
    private static InstallStateUpdatedListener listener;
    private static String asked;
    /** The activity on screen, for the listener Play calls (a rotation makes a new one). */
    private static java.lang.ref.WeakReference<ChatActivity> shown = new java.lang.ref.WeakReference<>(null);

    static void start(ChatActivity a) {
        shown = new java.lang.ref.WeakReference<>(a);
        if (!AppUpdates.enabled(a)) return;
        if (AppUpdates.channel(AppUpdates.installer(a)) != AppUpdates.Channel.PLAY) {
            AppUpdates.Release r = AppUpdates.release(ModelList.cachedBody(a), "play");
            String v = r == null ? null : AppUpdates.offer(r.version, ModelList.appVersion(a), AppUpdates.notNow(a), true);
            if (v != null) {
                a.showUpdateBar("LocalFrontier " + v + " is out", "Update", () -> openPlay(a), () -> AppUpdates.setNotNow(a, v));
            }
            return;
        }
        AppUpdateManager m = manager(a);
        m.getAppUpdateInfo().addOnSuccessListener(info -> {
            if (a.isFinishing() || a.isDestroyed()) return;
            if (info.installStatus() == InstallStatus.DOWNLOADED) {
                restartBar(a);
                return;
            }
            if (info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE
                    || !info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)) return;
            String key = "play:" + info.availableVersionCode();
            if (key.equals(AppUpdates.notNow(a))) return;
            AppUpdates.Release r = AppUpdates.release(ModelList.cachedBody(a), "play");
            String named = r != null && AppUpdates.offer(r.version, ModelList.appVersion(a), null, true) != null ? r.version + " " : "";
            a.showUpdateBar("LocalFrontier " + named + "is out", "Update", () -> ask(a, info, key),
                    () -> AppUpdates.setNotNow(a, key));
        });
    }

    /** Play's own dialog; when the user agrees, Play downloads in the background and the listener says when done. */
    private static void ask(ChatActivity a, AppUpdateInfo info, String key) {
        asked = key;
        try {
            manager(a).startUpdateFlowForResult(info, a, AppUpdateOptions.defaultOptions(AppUpdateType.FLEXIBLE), REQUEST);
        } catch (Exception e) {
            openPlay(a);
        }
    }

    static void onActivityResult(ChatActivity a, int requestCode, int resultCode) {
        // Declined in Play's dialog: the same as Not now for this version.
        if (requestCode == REQUEST && resultCode != android.app.Activity.RESULT_OK && asked != null) AppUpdates.setNotNow(a, asked);
    }

    /** Back in the app with an update downloaded meanwhile: offer the restart again. */
    static void onResume(ChatActivity a) {
        shown = new java.lang.ref.WeakReference<>(a);
        if (manager == null || !AppUpdates.enabled(a)) return;
        manager.getAppUpdateInfo().addOnSuccessListener(info -> {
            if (info.installStatus() == InstallStatus.DOWNLOADED && !a.isFinishing()) restartBar(a);
        });
    }

    private static AppUpdateManager manager(ChatActivity a) {
        if (manager == null) {
            manager = AppUpdateManagerFactory.create(a.getApplicationContext());
            listener = state -> {
                ChatActivity on = shown.get();
                if (state.installStatus() == InstallStatus.DOWNLOADED && on != null) on.runOnUiThread(() -> restartBar(on));
            };
            manager.registerListener(listener);
        }
        return manager;
    }

    private static void restartBar(ChatActivity a) {
        a.showUpdateBar("The LocalFrontier update is downloaded", "Restart to update", () -> manager.completeUpdate(), () -> {});
    }

    private static void openPlay(ChatActivity a) {
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + a.getPackageName())));
        } catch (android.content.ActivityNotFoundException e) {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + a.getPackageName())));
        }
    }
}
