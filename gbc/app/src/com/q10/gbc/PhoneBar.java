package com.q10.gbc;

import android.app.Activity;
import android.content.*;
import android.graphics.Point;
import android.util.Log;
import android.view.Display;

/**
 * Hides the phone's bar with the back arrow. Android 4.3's own way swallows the next tap, so this uses the call that
 * BlackBerry added. That works for the whole phone, not just this app, so the bar must be put back.
 */
final class PhoneBar {
    private static final String HIDDEN = "barHidden";
    private static boolean hidden;

    static void hide(Activity a) {
        if (hidden) return;
        Display d = a.getWindowManager().getDefaultDisplay(); Point free = new Point(), all = new Point();
        d.getSize(free); d.getRealSize(all);
        if (free.y >= all.y) return; // the user has already turned it off for this app
        prefs(a).edit().putBoolean(HIDDEN, true).commit();
        if (set(false)) hidden = true; else prefs(a).edit().remove(HIDDEN).commit();
    }
    /** Also puts it back if the app was stopped before it could. */
    static void show(Context c) {
        if (!hidden && !prefs(c).getBoolean(HIDDEN, false)) return;
        if (set(true)) { hidden = false; prefs(c).edit().remove(HIDDEN).commit(); }
    }
    static void showIfThisCrashes(final Context c) {
        final Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        if (old instanceof Guard) return;
        Thread.setDefaultUncaughtExceptionHandler(new Guard() { public void uncaughtException(Thread t, Throwable e) {
            try { show(c); } finally { if (old != null) old.uncaughtException(t, e); }
        } });
    }
    private interface Guard extends Thread.UncaughtExceptionHandler {}
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("settings", 0); }
    private static boolean set(boolean visible) {
        try {
            Object wm = Class.forName("android.view.WindowManagerGlobal").getMethod("getWindowManagerService").invoke(null);
            Class.forName("android.view.IWindowManager").getMethod("setQNXNavigationBarVisible", boolean.class).invoke(wm, visible);
            return true;
        } catch (Exception e) { Log.w("GBCPlayer", "cannot change the phone's bar: " + e); return false; } // not a BlackBerry
    }
    private PhoneBar() {}
}
