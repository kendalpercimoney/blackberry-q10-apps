package com.q10.receive;

import android.util.Log;
import java.io.IOException;
import java.net.*;
import java.util.*;
import org.json.*;

/** Makes the phone show up in other LocalSend apps. */
final class Discovery extends Thread {
    private static final String GROUP = "224.0.0.167", TAG = "Receive";
    private static final int HEARING_MS = 15000, DEAF_MS = 4000;
    interface Info { JSONObject get() throws JSONException; }
    private final Info info;
    private final String fingerprint;
    private volatile MulticastSocket socket;
    private volatile boolean stopped;

    Discovery(Info i, String fingerprint) { super("receive-discovery"); info = i; this.fingerprint = fingerprint; }

    /** The phone's address on the local network, or null. */
    static InetAddress address() {
        InetAddress other = null;
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(n.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress() || a.isLinkLocalAddress()) continue; // link local = USB cable
                    if (a.isSiteLocalAddress()) return a;
                    other = a;
                }
        } catch (Exception ignored) {}
        return other;
    }
    void end() { stopped = true; MulticastSocket s = socket; if (s != null) s.close(); interrupt(); }

    @Override public void run() {
        while (!stopped) {
            InetAddress me = address();
            try {
                if (me != null) work(me);
            } catch (Exception e) { if (!stopped) Log.w(TAG, "discovery restarts: " + e); }
            finally { MulticastSocket s = socket; if (s != null) s.close(); }
            if (!stopped) try { sleep(3000); } catch (InterruptedException e) { return; }
        }
    }
    /** Runs until the address changes: answers others at once, and says hello every few seconds in case they can't be heard. */
    private void work(InetAddress me) throws IOException, JSONException {
        InetAddress group = InetAddress.getByName(GROUP);
        MulticastSocket s = socket = new MulticastSocket(null);
        if (stopped) { s.close(); return; }
        s.setReuseAddress(true);
        s.bind(new InetSocketAddress(Server.PORT));
        s.setTimeToLive(1);
        s.setSoTimeout(1000);
        // Named explicitly: without a default route the system can't pick a network itself.
        NetworkInterface net = NetworkInterface.getByInetAddress(me);
        if (net == null) throw new IOException("no interface for " + me);
        s.setNetworkInterface(net);
        int every = HEARING_MS;
        try { s.joinGroup(new InetSocketAddress(group, Server.PORT), net); Log.i(TAG, "listening on " + net.getName() + " " + me.getHostAddress()); }
        catch (IOException e) { every = DEAF_MS; Log.w(TAG, "can only announce, not listen: " + e); }
        byte[] buf = new byte[65536];
        long next = 0;
        send(s, group, true);
        while (!stopped && me.equals(address())) {
            long now = System.nanoTime() / 1000000;
            if (now >= next) { send(s, group, false); next = now + every; }
            DatagramPacket p = new DatagramPacket(buf, buf.length);
            try { s.receive(p); } catch (SocketTimeoutException e) { continue; }
            JSONObject o;
            try { o = new JSONObject(new String(p.getData(), 0, p.getLength(), "UTF-8")); } catch (JSONException e) { continue; }
            if (fingerprint.equals(o.optString("fingerprint"))) continue;
            if (o.optBoolean("announce") || o.optBoolean("announcement")) {
                Log.i(TAG, "answering " + p.getAddress().getHostAddress());
                send(s, group, false);
            }
        }
    }
    private void send(MulticastSocket s, InetAddress group, boolean announce) throws IOException, JSONException {
        byte[] b = info.get().put("port", Server.PORT).put("protocol", "http").put("announce", announce).put("announcement", announce).toString().getBytes("UTF-8");
        s.send(new DatagramPacket(b, b.length, group, Server.PORT));
    }
}
