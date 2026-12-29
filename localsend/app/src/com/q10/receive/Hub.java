package com.q10.receive;

import android.content.*;
import android.os.*;
import java.io.File;
import java.util.*;
import org.json.*;

/** What the service knows and the screen shows. Used on the main thread only, except the settings. */
final class Hub {
    interface Listener { void changed(); }
    static final class Entry { String path, from; long size, when; }
    private static final int KEEP = 100;
    private static Hub hub;
    static synchronized Hub get(Context c) { if (hub == null) hub = new Hub(c.getApplicationContext()); return hub; }

    final SharedPreferences prefs;
    final Handler main = new Handler(Looper.getMainLooper());
    final List<Entry> history = new ArrayList<Entry>();          // newest first
    final LinkedList<String[]> messages = new LinkedList<String[]>(); // sender, text; not yet shown
    boolean running;
    String address, problem, last;
    Server.Request asking;
    Session active;
    Listener screen;

    private Hub(Context c) {
        prefs = c.getSharedPreferences("settings", 0);
        try {
            JSONArray a = new JSONArray(prefs.getString("history", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i); Entry e = new Entry();
                e.path = o.getString("path"); e.from = o.getString("from"); e.size = o.getLong("size"); e.when = o.getLong("when");
                history.add(e);
            }
        } catch (JSONException ignored) {}
    }
    void changed() { if (screen != null) screen.changed(); }
    void add(Session s, Session.Item i) {
        Entry e = new Entry(); e.path = i.saved.getPath(); e.from = s.sender; e.size = i.size; e.when = System.currentTimeMillis();
        history.add(0, e);
        while (history.size() > KEEP) history.remove(KEEP);
        store();
    }
    void clear() { history.clear(); store(); changed(); }
    private void store() {
        JSONArray a = new JSONArray();
        try { for (Entry x : history) a.put(new JSONObject().put("path", x.path).put("from", x.from).put("size", x.size).put("when", x.when)); } catch (JSONException ignored) {}
        prefs.edit().putString("history", a.toString()).apply();
    }
    String name() { return prefs.getString("name", "BlackBerry Q10"); }
    boolean always() { return prefs.getBoolean("always", false); }
    synchronized String fingerprint() {
        String f = prefs.getString("fingerprint", null);
        if (f == null) { f = UUID.randomUUID().toString().replace("-", ""); prefs.edit().putString("fingerprint", f).commit(); }
        return f;
    }
    JSONObject info() throws JSONException {
        return new JSONObject().put("alias", name()).put("version", "2.1").put("deviceModel", "BlackBerry").put("deviceType", "mobile")
            .put("fingerprint", fingerprint()).put("download", false);
    }
}
