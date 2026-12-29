package com.q10.gbc;

import android.app.*;
import android.content.*;
import android.media.AudioManager;
import android.os.*;
import android.text.format.DateUtils;
import android.util.Log;
import android.view.*;
import android.widget.Toast;
import java.io.File;

/** Plays one game: screen, buttons and menu. */
public class GameActivity extends Activity implements Emulator.Listener, ScreenView.Listener {
    private static final String[] PALETTES = { "Black and white", "Game Boy green", "Game Boy Color" };
    private static final int[] PALETTE_IDS = { 33, 32, 35 }; // engine's numbers
    private static final String[] PICTURES = { "Fill screen", "Original shape", "Even pixels, smaller" }; // ScreenView's modes
    private static final String[] SOUNDS = { "On, less delay", "On, Android's way", "Off" };

    private SharedPreferences prefs;
    private Keys keys;
    private String rom;
    private ScreenView screen;
    private Emulator emu;          // null unless in front
    private final java.util.Set<Integer> held = new java.util.HashSet<Integer>(); // key codes
    private Page page;            // null while playing
    private Runnable back;        // what leaving the page does
    private int touched;          // Game Boy buttons held on the screen
    private boolean fast;         // switched on with the button on the screen
    private int pressed, waitSlot, waitAction = -1; // while waiting for a new key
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
        screen = new ScreenView(this);
        screen.setMode(picture());
        screen.setListener(this);
        setContentView(screen);
        PhoneBar.showIfThisCrashes(getApplicationContext());
        if (!prefs.getBoolean("helped", false)) {
            prefs.edit().putBoolean("helped", true).apply();
            controls();
        }
    }

    // ---- buttons ----
    private void pushPad() {
        int pad = touched;
        for (int code : held) { int a = keys.action(code); if (a >= 0) pad |= Keys.button(a); }
        if (emu != null) emu.setPad(pad);
    }
    private void releaseAll() { held.clear(); touched = 0; pushPad(); setFast(false); }
    private void setFast(boolean f) { fast = f; if (emu != null) emu.setFast(f); screen.setOn(f ? 1 << Strip.FAST : 0); }

    public void onTap() { menu(); }
    public void onStrip(int bits, int fresh) {
        touched = ((bits >> Strip.SELECT & 1) != 0 ? Core.SELECT : 0) | ((bits >> Strip.START & 1) != 0 ? Core.START : 0);
        pushPad();
        if ((fresh >> Strip.FAST & 1) != 0) setFast(!fast);
        if ((fresh >> Strip.MENU & 1) != 0) menu();
        else if ((fresh >> Strip.SAVE & 1) != 0) { menu(); if (page != null) { page.openList(SAVE); screen.refresh(); } }
        else if ((fresh >> Strip.LOAD & 1) != 0) { menu(); if (page != null) { page.openList(LOAD); screen.refresh(); } }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = Keys.code(e);
        if (logKeys) Log.d("GBCKeys", e + " chars=" + e.getCharacters() + " -> " + code);
        boolean typed = e.getAction() == KeyEvent.ACTION_MULTIPLE; // a whole press in one event
        boolean down = typed || e.getAction() == KeyEvent.ACTION_DOWN;
        boolean isBack = code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_MENU;
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN || keys == null) return super.dispatchKeyEvent(e);
        if (isBack) { if (!down) { if (page == null) menu(); else { page.back(); screen.refresh(); } } return true; }
        if (waitAction >= 0) { newKey(code, down, typed, e.getRepeatCount()); return true; }
        int action = keys.action(code);
        if (page != null) { if (down) pageKey(code, action, e.getRepeatCount() > 0); return true; }
        if (action < 0) return super.dispatchKeyEvent(e);
        if (action == Keys.MENU) { if (down && e.getRepeatCount() == 0) menu(); }
        else if (action == Keys.FAST) { if (e.getRepeatCount() == 0) setFast(down && !typed); }
        else {
            if (down) held.add(code); else held.remove(code);
            pushPad();
            if (typed) { held.remove(code); pushPad(); }
        }
        return true;
    }
    /** The game's own buttons also work the menus. */
    private void pageKey(int code, int action, boolean repeat) {
        Page p = page;
        if (action >= Page.UP && action <= Page.RIGHT) p.key(action);
        else if (repeat) return;
        else if (code == KeyEvent.KEYCODE_ENTER || action == 4) p.key(Page.OK);
        else if (action == 5) p.back();
        else if (action == Keys.MENU) close();
        screen.refresh();
    }
    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (keys == null) return; if (f) PhoneBar.hide(this); else releaseAll(); }

    // ---- life of the game: runs only while this screen is in front, and picks up where it was ----
    @Override protected void onResume() {
        super.onResume();
        if (rom == null) return;
        Sound.wanted = !prefs.getBoolean("androidSound", false);
        emu = new Emulator(this, rom, PALETTE_IDS[palette()], prefs.getBoolean("muted", false), this);
        emu.setPaused(page != null);
        emu.start();
        screen.showStrip();
        PhoneBar.hide(this);
    }
    @Override protected void onPause() {
        if (keys != null) releaseAll();
        PhoneBar.show(this);
        if (emu != null) { emu.finish(); emu = null; }
        super.onPause();
    }
    private int palette() { return Math.max(0, Math.min(PALETTES.length - 1, prefs.getInt("colours", 0))); }
    private int picture() { return Math.max(0, Math.min(PICTURES.length - 1, prefs.getInt("picture", 0))); }

    public void onFrame() { screen.update(); }
    public void onMessage(String s) { toast(s, false); }
    public void onFailed(String s) { toast(s, true); }
    private void toast(final String s, final boolean close) { runOnUiThread(new Runnable() { public void run() {
        if (!close) { screen.message(s); return; }
        Toast.makeText(GameActivity.this, s, Toast.LENGTH_LONG).show(); // this screen goes away
        finish();
    } }); }

    // ---- pages ----
    private static final int SAVE = 1, LOAD = 2, PICTURE = 3, SOUND = 4, COLOURS = 5, KEYS = 6, RESTART = 7, QUIT = 8, YES = 9, NO = 10, CLEAR = 11, DEFAULTS = 12, KEY = 100;
    private final Runnable toGame = new Runnable() { public void run() { close(); } };
    private final Runnable toMenu = new Runnable() { public void run() { show(menuPage(), toGame); } };

    /** Shows a page with the game paused behind it. */
    private void show(Page p, Runnable whenBack) {
        waitAction = -1;
        if (page == null) releaseAll();
        page = p; back = whenBack;
        if (emu != null) emu.setPaused(true);
        screen.setPage(p);
    }
    private void close() {
        waitAction = -1; page = null;
        screen.setPage(null);
        if (emu != null) emu.setPaused(false);
    }
    private final Page.Listener picks = new Page.Listener() { public void onPick(int id, int option) {
        if (id == Page.BACK) { back.run(); return; }
        if (emu == null) return; // the app went to the background meanwhile
        if (id >= KEY) { pressKey((id - KEY) % 2, (id - KEY) / 2); return; }
        switch (id) {
            case SAVE: if (emu.isReady()) { emu.saveSlot(option + 1); close(); } break;
            case LOAD:
                if (!emu.isReady()) break;
                if (emu.slot(option + 1).exists()) { emu.loadSlot(option + 1); close(); } else onMessage("That slot is empty");
                break;
            case PICTURE: prefs.edit().putInt("picture", option).apply(); screen.setMode(option); break;
            case SOUND: // fast, safe or off
                if (option < 2) { prefs.edit().putBoolean("androidSound", option == 1).apply(); Sound.wanted = option == 0; }
                prefs.edit().putBoolean("muted", option == 2).apply(); emu.setMuted(option == 2); break;
            case COLOURS: prefs.edit().putInt("colours", option).apply(); emu.setPalette(PALETTE_IDS[option]); break;
            case KEYS: keyList(0); break;
            case RESTART: ask("Restart game?", "Progress since your last in-game save will be lost.", "Restart", new Runnable() { public void run() { emu.restart(); close(); } }, toMenu); break;
            case QUIT: finish(); break;
            case DEFAULTS: keyScroll = 0; ask("Use default keys?", "Your own keys and backup keys will be removed.", "Use defaults", new Runnable() { public void run() { keys.reset(); keyList(0); } }, toKeys); break;
            case CLEAR: keys.clearBackup(waitAction); toKeys.run(); break;
            case YES: yes.run(); break;
            case NO: back.run(); break;
        }
    } };
    private Runnable yes;
    private int keyScroll;
    private final Runnable toKeys = new Runnable() { public void run() { keyList(keyScroll); } };

    private void menu() { if (emu != null && emu.isReady() && page == null) toMenu.run(); }
    private Page menuPage() {
        String[] slots = new String[Emulator.SLOTS];
        for (int i = 0; i < slots.length; i++) {
            File f = emu.slot(i + 1);
            slots[i] = (i + 1) + "   " + (f.exists() ? DateUtils.formatDateTime(this, f.lastModified(),
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_ABBREV_ALL) : "Empty");
        }
        return new Page(Roms.title(rom), true, picks).gap(10)
            .buttons(SAVE, "Save", slots, LOAD, "Load", slots).gap(8)
            .choice(PICTURE, "Picture", PICTURES, picture())
            .choice(SOUND, "Sound", SOUNDS, prefs.getBoolean("muted", false) ? 2 : prefs.getBoolean("androidSound", false) ? 1 : 0)
            .choice(COLOURS, "Old game colours", PALETTES, palette())
            .row(KEYS, "Keys", "" + Pixels.NEXT).gap(8)
            .buttons(RESTART, "Restart", null, QUIT, "Quit game", null);
    }
    private void ask(String title, String text, String yesText, Runnable doIt, Runnable whenBack) {
        yes = doIt;
        show(new Page(title, true, picks).gap(14).text(text, false).gap(16).buttons(NO, "Cancel", null, YES, yesText, null), whenBack);
    }
    /** Shown before the first game. */
    private void controls() {
        Page p = new Page("Controls", true, picks).gap(6);
        for (int i = 0; i < Keys.COUNT; i++) p.pair(Keys.NAMES[i], keys.name(i));
        show(p.gap(8).buttons(NO, "Play", null).focusFirst(), toGame);
    }
    /** All actions with their main and backup keys. */
    private void keyList(int scroll) {
        Page p = new Page("Keys", true, picks).gap(4).columns("", "Main", "Backup");
        for (int i = 0; i < Keys.COUNT; i++) p.keys(Keys.NAMES[i], KEY + 2 * i, Keys.label(keys.get(Keys.MAIN, i)), KEY + 2 * i + 1, Keys.label(keys.get(Keys.BACKUP, i)));
        show(p.gap(10).buttons(DEFAULTS, "Use default keys", null).scrollTo(scroll), toMenu);
    }
    private void pressKey(int slot, int action) {
        keyScroll = page.scroll();
        Page p = new Page(slot == Keys.MAIN ? "Main key" : "Backup key", true, picks).gap(14).text("Press the key for " + Keys.NAMES[action], true)
            .gap(6).text("Now: " + (keys.get(slot, action) == Keys.NONE ? "none" : Keys.label(keys.get(slot, action))), false).gap(16);
        if (slot == Keys.BACKUP && keys.get(slot, action) != Keys.NONE) p.buttons(NO, "Cancel", null, CLEAR, "Remove", null); else p.buttons(NO, "Cancel", null);
        show(p, toKeys);
        waitSlot = slot; waitAction = action; pressed = Keys.NONE;
    }
    /** Takes the new key when it is let go, so the release of the key that opened this page does not count. */
    private void newKey(int code, boolean down, boolean typed, int repeat) {
        if (down && !typed) { if (repeat == 0) pressed = code; return; }
        if (code == Keys.NONE || !typed && code != pressed) return;
        String s = keys.set(waitSlot, waitAction, code);
        toKeys.run();
        onMessage(s);
    }
}
