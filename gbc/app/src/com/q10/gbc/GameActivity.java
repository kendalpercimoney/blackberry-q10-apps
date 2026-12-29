package com.q10.gbc;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.media.AudioManager;
import android.os.*;
import android.text.format.DateUtils;
import android.util.Log;
import android.view.*;
import android.widget.*;
import java.io.File;

/** Plays one game: screen, buttons and menu. */
public class GameActivity extends Activity implements Emulator.Listener {
    private static final String[] PALETTES = { "black and white", "Game Boy green", "Game Boy Color" };
    private static final int[] PALETTE_IDS = { 33, 32, 35 }; // engine's numbers
    private static final String[] PICTURES = { "fill screen", "original shape", "sharp pixels" }; // ScreenView's modes

    private SharedPreferences prefs;
    private Keys keys;
    private String rom;
    private ScreenView screen;
    private Emulator emu;          // null unless in front
    private int keyPad, dialogs;
    private boolean logKeys;      // for finding keyboard problems: on if there is a file GBC/keylog

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        rom = getIntent().getStringExtra("rom");
        if (rom == null) { finish(); return; }
        prefs = getSharedPreferences("settings", 0);
        keys = new Keys(prefs);
        logKeys = new File(Roms.home(), "keylog").exists();
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM); // keys are buttons here, not text for the phone's typing help
        setContentView(layout());
        hideBars();
        if (!prefs.getBoolean("helped", false)) {
            prefs.edit().putBoolean("helped", true).apply();
            show(new AlertDialog.Builder(this).setTitle("Controls").setMessage(keys.describe()).setPositiveButton("Play", null));
        }
    }
    /** Only the game, edge to edge. A tap opens the menu. */
    private View layout() {
        FrameLayout v = new FrameLayout(this);
        v.setBackgroundColor(Color.BLACK);
        screen = new ScreenView(this);
        screen.setMode(picture());
        screen.setOnClickListener(new View.OnClickListener() { public void onClick(View w) { menu(); } });
        v.addView(screen, new FrameLayout.LayoutParams(-1, -1));
        return v;
    }
    private void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LOW_PROFILE
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    // ---- buttons ----
    private void pushPad() { if (emu != null) emu.setPad(keyPad); }
    private void releaseAll() { keyPad = 0; pushPad(); if (emu != null) emu.setFast(false); }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = Keys.code(e);
        if (logKeys) Log.d("GBCKeys", e + " chars=" + e.getCharacters() + " -> " + code);
        boolean typed = e.getAction() == KeyEvent.ACTION_MULTIPLE; // a whole press in one event
        boolean down = typed || e.getAction() == KeyEvent.ACTION_DOWN;
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_MENU) { if (!down) menu(); return true; }
        int action = keys == null ? -1 : keys.action(code);
        if (action < 0) return super.dispatchKeyEvent(e);
        if (action == Keys.MENU) { if (down && e.getRepeatCount() == 0) menu(); }
        else if (action == Keys.FAST) { if (emu != null) emu.setFast(down && !typed); }
        else {
            int bit = Keys.button(action);
            keyPad = down ? keyPad | bit : keyPad & ~bit;
            pushPad();
            if (typed) { keyPad &= ~bit; pushPad(); }
        }
        return true;
    }
    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) hideBars(); else releaseAll(); }

    // ---- life of the game: runs only while this screen is in front, and picks up where it was ----
    @Override protected void onResume() {
        super.onResume();
        if (rom == null) return;
        emu = new Emulator(this, rom, PALETTE_IDS[palette()], prefs.getBoolean("muted", false), this);
        emu.setPaused(dialogs > 0);
        emu.start();
    }
    @Override protected void onPause() {
        releaseAll();
        if (emu != null) { emu.finish(); emu = null; }
        super.onPause();
    }
    private int palette() { return Math.max(0, Math.min(PALETTES.length - 1, prefs.getInt("colours", 0))); }
    private int picture() { return Math.max(0, Math.min(PICTURES.length - 1, prefs.getInt("picture", 0))); }

    public void onFrame() { screen.update(); }
    public void onMessage(String s) { toast(s, false); }
    public void onFailed(String s) { toast(s, true); }
    private void toast(final String s, final boolean close) { runOnUiThread(new Runnable() { public void run() {
        Toast.makeText(GameActivity.this, s, close ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
        if (close) finish();
    } }); }

    // ---- menu ----
    /** Shows a dialog with the game paused behind it. */
    private void show(AlertDialog.Builder b) {
        dialogs++;
        releaseAll();
        if (emu != null) emu.setPaused(true);
        AlertDialog d = b.create();
        d.setOnDismissListener(new DialogInterface.OnDismissListener() { public void onDismiss(DialogInterface x) {
            if (--dialogs == 0 && emu != null) emu.setPaused(false);
        } });
        d.show();
    }
    private void menu() {
        if (emu == null || !emu.isReady() || dialogs > 0) return;
        final boolean muted = prefs.getBoolean("muted", false);
        final int next = (palette() + 1) % PALETTES.length, nextPicture = (picture() + 1) % PICTURES.length;
        String[] items = { "Resume", "Save state", "Load state", "Picture: " + PICTURES[picture()], "Sound: " + (muted ? "off" : "on"),
            "Colours of old games: " + PALETTES[palette()], "Change keys", "Restart game", "Quit to game list" };
        show(new AlertDialog.Builder(this).setTitle(Roms.title(rom)).setItems(items, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int i) {
                if (emu == null) return; // the app went to the background meanwhile
                switch (i) {
                    case 1: slots(true); break;
                    case 2: slots(false); break;
                    case 3: prefs.edit().putInt("picture", nextPicture).apply(); screen.setMode(nextPicture); break;
                    case 4: prefs.edit().putBoolean("muted", !muted).apply(); emu.setMuted(!muted); break;
                    case 5: prefs.edit().putInt("colours", next).apply(); emu.setPalette(PALETTE_IDS[next]); break;
                    case 6: chooseKey(0, new int[Keys.COUNT]); break;
                    case 7: confirmRestart(); break;
                    case 8: finish(); break;
                }
            } }));
    }
    private void confirmRestart() {
        show(new AlertDialog.Builder(this).setTitle("Restart this game?").setMessage("Progress since your last in-game save will be lost.")
            .setPositiveButton("Restart", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int i) { if (emu != null) emu.restart(); } })
            .setNegativeButton("Cancel", null));
    }
    private void slots(final boolean save) {
        if (!emu.isReady()) return;
        String[] s = new String[Emulator.SLOTS];
        for (int i = 0; i < s.length; i++) {
            File f = emu.slot(i + 1);
            s[i] = "Slot " + (i + 1) + ":  " + (f.exists() ? DateUtils.formatDateTime(this, f.lastModified(),
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_ALL) : "empty");
        }
        show(new AlertDialog.Builder(this).setTitle(save ? "Save to" : "Load from").setItems(s, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int i) {
                if (emu == null || !emu.isReady()) return;
                if (save) emu.saveSlot(i + 1);
                else if (emu.slot(i + 1).exists()) emu.loadSlot(i + 1);
                else onMessage("That slot is empty");
            } }));
    }
    /** Asks for one key after another; nothing changes until the last one. */
    private void chooseKey(final int action, final int[] chosen) {
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Press a key for: " + Keys.NAMES[action])
            .setMessage("Now: " + keys.name(action)).setNegativeButton("Cancel", null)
            .setNeutralButton("Use defaults", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { keys.reset(); onMessage("Default keys restored"); } });
        b.setOnKeyListener(new DialogInterface.OnKeyListener() {
            private int pressed = -1; // so the release of the key that opened this doesn't count
            public boolean onKey(DialogInterface d, int raw, KeyEvent e) {
                int code = Keys.code(e);
                if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) return false;
                if (e.getAction() == KeyEvent.ACTION_DOWN) { pressed = code; return true; }
                if (code != pressed || code == KeyEvent.KEYCODE_UNKNOWN) return true;
                pressed = -1;
                for (int j = 0; j < action; j++) if (chosen[j] == code) { onMessage(Keys.label(code) + " is already used for " + Keys.NAMES[j]); return true; }
                chosen[action] = code;
                if (action + 1 < Keys.COUNT) chooseKey(action + 1, chosen); else { keys.set(chosen); onMessage("Keys saved"); }
                d.dismiss();
                return true;
            } });
        show(b);
    }
}
