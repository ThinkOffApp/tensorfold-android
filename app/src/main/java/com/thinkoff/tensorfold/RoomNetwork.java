package com.thinkoff.tensorfold;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URL;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

/**
 * Which way the phone reaches the computer with the rooms. Over plain http the key can be read on the way, and another
 * Wi-Fi can have another computer at the same address, so RoomAlertJob sends it by itself only on a way where Rooms worked
 * while the person used it. Android tells the name of a Wi-Fi only to apps that may know where the phone is, so a network
 * is known by its router and its address settings.
 */
final class RoomNetwork {
    private RoomNetwork() {}

    /** One name for each way to {@code server} now; empty when Android does not tell. May look up the address, so not on the main thread. */
    static Set<String> ways(Context c, String server) throws IOException {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        Network active = cm.getActiveNetwork();
        Set<String> out = new TreeSet<>();
        if (active == null) return out;
        for (InetAddress a : InetAddress.getAllByName(new URL(server).getHost())) {
            String way = a.isLoopbackAddress() ? "this phone" : way(cm, active, a);
            if (way == null) return Collections.emptySet();
            out.add(way);
        }
        return out;
    }

    private static String way(ConnectivityManager cm, Network active, InetAddress to) {
        String name = name(cm, active, to, true);
        if (name != null) return name;
        // A VPN such as Tailscale is on, but it does not carry this address: the Wi-Fi under it does.
        for (Network n : cm.getAllNetworks()) if (!n.equals(active) && (name = name(cm, n, to, false)) != null) return name;
        return null;
    }

    private static String name(ConnectivityManager cm, Network n, InetAddress to, boolean active) {
        NetworkCapabilities caps = cm.getNetworkCapabilities(n);
        LinkProperties lp = cm.getLinkProperties(n);
        if (caps == null || lp == null) return null;
        Set<String> parts = new TreeSet<>();
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
            if (!active || !carries(lp, to)) return null;
            lp.getLinkAddresses().forEach(a -> parts.add(plain(a.getAddress())));   // this phone's own address in the VPN
            return "vpn " + parts;
        }
        boolean cell = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
        if (cell) return active ? "mobile" : null;
        for (RouteInfo r : lp.getRoutes()) {
            InetAddress by = r.getGateway();
            if (r.isDefaultRoute()) {
                if (by != null && !by.isAnyLocalAddress()) parts.add("router " + plain(by));
            } else if (r.getDestination().getAddress() instanceof Inet4Address) {
                parts.add("net " + r.getDestination());
            }
        }
        for (InetAddress d : lp.getDnsServers()) if (d instanceof Inet4Address) parts.add("dns " + plain(d));
        if (lp.getDomains() != null) parts.add("domain " + lp.getDomains());
        return parts.isEmpty() ? null : (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "wifi " : "cable ") + parts;
    }

    /** The most exact route for this address leads into the VPN. */
    private static boolean carries(LinkProperties lp, InetAddress to) {
        RouteInfo best = null;
        for (RouteInfo r : lp.getRoutes())
            if (r.matches(to) && (best == null || r.getDestination().getPrefixLength() > best.getDestination().getPrefixLength())) best = r;
        return best != null && (android.os.Build.VERSION.SDK_INT < 33 || best.getType() == RouteInfo.RTN_UNICAST);
    }

    /** Without the "%wlan0" of an address that is only valid on its network. */
    private static String plain(InetAddress a) { return a.getHostAddress().split("%")[0]; }
}
