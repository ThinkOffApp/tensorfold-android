package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.PowerManager;
import android.util.Base64;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

/**
 * Server mode: off by default. When on, the TensorFold Connect API also answers other devices on the same Wi-Fi (or
 * Ethernet), with a key of its own, from a foreground service that keeps serving with the screen off. Callers from
 * the mobile network or the internet are never answered.
 */
final class ServerMode {
    private ServerMode() {}

    static final String ACTION_START = "app.localfrontier.server.START", ACTION_STOP = "app.localfrontier.server.STOP";

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("server_mode", Context.MODE_PRIVATE);
    }

    static boolean on(Context c) { return prefs(c).getBoolean("on", false); }

    /** Why Server mode is on but does not answer, or null. While the service is still starting there is no problem yet. */
    static String problem(Context c) { return on(c) ? ServerModeService.problem : null; }

    /** Also answer devices on the user's Tailscale network (off by default; the key is still needed). */
    static boolean tailscale(Context c) { return prefs(c).getBoolean("tailscale", false); }

    static void setTailscale(Context c, boolean on) { prefs(c).edit().putBoolean("tailscale", on).apply(); }

    /** This phone's own Tailscale addresses: on a VPN network, in Tailscale's ranges. Empty when Tailscale is off. */
    static List<InetAddress> tailscaleAddresses(Context c) {
        List<InetAddress> out = new ArrayList<>();
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return out;
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
            LinkProperties lp = cm.getLinkProperties(n);
            if (lp == null) continue;
            for (LinkAddress la : lp.getLinkAddresses()) if (ConnectHttp.isTailscale(la.getAddress())) out.add(la.getAddress());
        }
        return out;
    }

    /**
     * A caller on the user's Tailscale network: Allow Tailscale is on, the caller has a Tailscale address, and the
     * connection arrived on this phone's own Tailscale address (so a carrier's 100.64 address on mobile data never counts).
     */
    static boolean arrivedOnTailscale(Context c, InetAddress remote, InetAddress local) {
        if (!tailscale(c) || !ConnectHttp.isTailscale(remote) || local == null) return false;
        for (InetAddress a : tailscaleAddresses(c)) if (a.equals(local)) return true;
        return false;
    }

    /** The address to show for Tailscale: http://<Tailscale IPv4>:8765/v1, or null when Tailscale is off. */
    static String tailscaleUrl(Context c) {
        for (InetAddress a : tailscaleAddresses(c)) {
            if (a instanceof Inet4Address) return "http://" + a.getHostAddress() + ":" + ConnectServer.PORT + "/v1";
        }
        return null;
    }

    static void setOn(Context c, boolean on) {
        prefs(c).edit().putBoolean("on", on).apply();
        Intent i = new Intent(c, ServerModeService.class).setAction(on ? ACTION_START : ACTION_STOP);
        if (on && Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    /** Server mode is on but the phone was restarted or the app updated since: the service starts again. Nothing
     *  changes when it is running. Called with the app in front, where Android allows it. */
    static void resume(Context c) {
        if (!on(c)) return;
        try {
            setOn(c, true);
        } catch (RuntimeException e) {
            android.util.Log.w("TFConnect", "server mode could not start again: " + e.getClass().getSimpleName());
        }
    }

    /** The key other devices send as Authorization: Bearer <key>; made when first asked for. */
    static synchronized String key(Context c) {
        String k = prefs(c).getString("key", null);
        if (k == null) k = newKey(c);
        return k;
    }

    static synchronized String newKey(Context c) {
        byte[] b = new byte[24];
        new SecureRandom().nextBytes(b);
        String k = "lfs_" + Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
        prefs(c).edit().putString("key", k).apply();
        return k;
    }

    static boolean keyMatches(Context c, String bearer) {
        String k = prefs(c).getString("key", null);
        return k != null && ConnectHttp.sameKey(k, bearer);
    }

    /** This phone's addresses on Wi-Fi and Ethernet networks (never mobile data). */
    static List<InetAddress> localNetworkAddresses(Context c) {
        List<InetAddress> out = new ArrayList<>();
        ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return out;
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            if (caps == null || !(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) continue;
            LinkProperties lp = cm.getLinkProperties(n);
            if (lp == null) continue;
            for (LinkAddress la : lp.getLinkAddresses()) out.add(la.getAddress());
        }
        return out;
    }

    /** The address to show: http://<Wi-Fi IPv4>:8765/v1, or null when not on Wi-Fi. */
    static String baseUrl(Context c) {
        for (InetAddress a : localNetworkAddresses(c)) {
            if (a instanceof Inet4Address) return "http://" + a.getHostAddress() + ":" + ConnectServer.PORT + "/v1";
        }
        return null;
    }

    /** True when the connection came in on this phone's Wi-Fi or Ethernet address. */
    static boolean arrivedOnLocalNetwork(Context c, InetAddress local) {
        if (local == null) return false;
        for (InetAddress a : localNetworkAddresses(c)) if (a.equals(local)) return true;
        return false;
    }

    /** Android's thermal status is severe (3) or worse: stop answering until the phone cools down. */
    static boolean tooHot(Context c) {
        return thermalStatus(c) >= PowerManager.THERMAL_STATUS_SEVERE;
    }

    /** Current Android thermal status (0=none .. 6=shutdown), or -1 when unavailable. */
    static int thermalStatus(Context c) {
        if (Build.VERSION.SDK_INT < 29) return -1;
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        return pm == null ? -1 : pm.getCurrentThermalStatus();
    }

    /** System memory available in bytes, or -1 when unavailable. */
    static long availableMemoryBytes(Context c) {
        android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) return -1L;
        android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        return mi.availMem > 0 ? mi.availMem : -1L;
    }
}
