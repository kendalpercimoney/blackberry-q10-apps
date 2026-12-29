package com.q10.receive;

import android.app.*;
import android.content.*;
import android.media.MediaScannerConnection;
import android.net.wifi.WifiManager;
import android.os.*;
import android.util.Log;
import java.io.*;
import java.net.InetAddress;
import org.json.*;

/** Keeps the receiver running, also while another app is in front. */
public class ReceiveService extends Service implements Server.Host {
    private static final String TAG = "Receive";
    private static final int STATUS = 1, ALERT = 2;
    private Hub hub;
    private Server server;
    private Discovery discovery;
    private WifiManager.MulticastLock multicast;
    private WifiManager.WifiLock wifi;
    private PowerManager.WakeLock awake;
    private final Runnable tick = new Runnable() { public void run() { check(); hub.main.postDelayed(this, 3000); } };

    @Override public IBinder onBind(Intent i) { return null; }
    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && "cancel".equals(i.getAction()) && server != null && hub.active != null) server.cancel(hub.active, "Stopped");
        return START_STICKY;
    }
    @Override public void onCreate() {
        super.onCreate();
        hub = Hub.get(this);
        WifiManager w = (WifiManager) getSystemService(WIFI_SERVICE);
        multicast = w.createMulticastLock(TAG); multicast.setReferenceCounted(false);
        wifi = w.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, TAG); wifi.setReferenceCounted(false);
        awake = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG); awake.setReferenceCounted(false);
        try { multicast.acquire(); } catch (RuntimeException e) { Log.w(TAG, "multicast lock", e); }
        hub.running = true;
        startForeground(STATUS, note("Ready to receive files", null, false));
        discovery = new Discovery(new Discovery.Info() { public JSONObject get() throws JSONException { return hub.info(); } }, hub.fingerprint());
        discovery.start();
        tick.run();
    }
    @Override public void onDestroy() {
        hub.main.removeCallbacks(tick);
        if (hub.asking != null) { hub.asking.answer(false); hub.asking = null; }
        if (server != null) server.stop();
        discovery.end();
        busy(false);
        if (multicast.isHeld()) multicast.release();
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(ALERT);
        hub.running = false; hub.active = null; hub.changed();
        super.onDestroy();
    }
    private void check() {
        if (server == null) try { server = new Server(this, Server.PORT); hub.problem = null; }
        catch (IOException e) { Log.w(TAG, "server", e); hub.problem = "Another app is using LocalSend's port"; }
        if (server != null) server.tidy();
        InetAddress a = Discovery.address();
        hub.address = a == null ? null : a.getHostAddress();
        hub.changed();
    }

    private Notification note(String title, String text, boolean alert) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = new Notification.Builder(this).setSmallIcon(R.drawable.icon).setContentTitle(title).setContentText(text).setContentIntent(open).setOngoing(!alert).setAutoCancel(alert);
        if (alert) b.setDefaults(Notification.DEFAULT_ALL);
        return b.build();
    }
    /** Tells the user something, unless they are already looking at the app. */
    private void alert(String title, String text) {
        if (hub.screen == null) ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(ALERT, note(title, text, true));
    }
    private void busy(boolean on) {
        try {
            if (on) { wifi.acquire(); awake.acquire(3600000); }
            else { if (wifi.isHeld()) wifi.release(); if (awake.isHeld()) awake.release(); }
        } catch (RuntimeException e) { Log.w(TAG, "locks", e); }
    }

    // ---- from the server's threads ----
    public JSONObject info() throws JSONException { return hub.info(); }
    public File storage() { return Environment.getExternalStorageDirectory(); }
    public void ask(final Server.Request r) {
        if (hub.always()) { r.answer(true); return; }
        hub.main.post(new Runnable() { public void run() {
            if (!hub.running) { r.answer(false); return; }
            hub.asking = r;
            alert(r.session.sender + " wants to send files", describe(r.session));
            if (hub.screen == null) front();
            hub.changed();
        } });
    }
    public void askEnded(final Server.Request r) { hub.main.post(new Runnable() { public void run() { if (hub.asking == r) hub.asking = null; hub.last = r.session.sender + " cancelled"; hub.changed(); } }); }
    public void message(final String from, final String text) { hub.main.post(new Runnable() { public void run() {
        hub.messages.add(new String[] { from, text });
        alert("Message from " + from, text);
        hub.changed();
    } }); }
    public void started(final Session s) { hub.main.post(new Runnable() { public void run() { busy(true); hub.active = s; hub.last = null; hub.changed(); } }); }
    public void progress(Session s) { hub.main.post(new Runnable() { public void run() { hub.changed(); } }); }
    public void saved(final Session s, final Session.Item i) {
        MediaScannerConnection.scanFile(this, new String[] { i.saved.getPath() }, null, null);
        hub.main.post(new Runnable() { public void run() { hub.add(s, i); hub.changed(); } });
    }
    public void ended(final Session s, final String problem) { hub.main.post(new Runnable() { public void run() {
        if (hub.active == s) { hub.active = null; busy(false); }
        int n = s.count(Session.DONE);
        hub.last = problem == null ? "Received " + files(n) + " from " + s.sender : problem + ". " + n + " of " + files(s.items.size()) + " arrived";
        alert(problem == null ? "Files received" : "Transfer stopped", hub.last);
        hub.changed();
    } }); }
    private void front() { try { startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (RuntimeException e) { Log.w(TAG, "front", e); } }

    static String files(int n) { return n == 1 ? "1 file" : n + " files"; }
    static String describe(Session s) {
        if (s.items.size() == 1) return s.items.values().iterator().next().name + "  (" + Files.size(s.size()) + ")";
        StringBuilder b = new StringBuilder(files(s.items.size()) + ", " + Files.size(s.size()) + "\n");
        int shown = 0;
        for (Session.Item i : s.items.values()) { if (++shown > 5) { b.append("\n\u2026"); break; } b.append('\n').append(i.name); }
        return b.toString();
    }
}
