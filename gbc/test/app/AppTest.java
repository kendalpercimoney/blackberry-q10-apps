package com.q10.gbc;

import static org.junit.Assert.*;
import org.robolectric.shadow.api.Shadow;
import android.app.*;
import android.content.*;
import android.graphics.Rect;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.*;

/** Runs the real app code, with the real engine, on Android 4.3 classes. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 18, qualifiers = "w800dp-h800dp-mdpi", shadows = AppTest.Bitmap16.class)
public class AppTest {
    private static final byte[] UCITY = read("roms/ucity.gbc"), LIBBET = read("roms/libbet.gb");
    private final List<ActivityController<?>> open = new ArrayList<>();
    private File home;

    private static byte[] read(String p) { try { return Files.readAllBytes(new File(p).toPath()); } catch (IOException e) { throw new RuntimeException(e); } }
    private static void write(File f, byte[] d) throws IOException { f.getParentFile().mkdirs(); Files.write(f.toPath(), d); }
    interface Cond { boolean ok() throws Exception; }
    private static void await(String what, Cond c) throws Exception {
        long end = System.currentTimeMillis() + 8000;
        while (!c.ok()) { ShadowLooper.idleMainLooper(); if (System.currentTimeMillis() > end) fail("timed out: " + what); Thread.sleep(5); }
    }
    @Before public void setUp() {
        ShadowEnvironment.setExternalStorageState(Environment.MEDIA_MOUNTED);
        home = Roms.home();
        prefs().edit().putBoolean("helped", true).commit();
    }
    @After public void tearDown() { for (ActivityController<?> c : open) if (!c.get().isDestroyed()) try { c.pause().stop().destroy(); } catch (RuntimeException ignored) {} }
    private SharedPreferences prefs() { return RuntimeEnvironment.getApplication().getSharedPreferences("settings", 0); }

    private ActivityController<GameActivity> play(String rom) throws Exception {
        ActivityController<GameActivity> c = Robolectric.buildActivity(GameActivity.class, new Intent().putExtra("rom", rom));
        open.add(c);
        c.create().start().resume().visible();
        return c;
    }
    private static Emulator emu(GameActivity a) throws Exception { return field(a, "emu"); }
    @SuppressWarnings("unchecked") private static <T> T field(Object o, String n) throws Exception { java.lang.reflect.Field f = o.getClass().getDeclaredField(n); f.setAccessible(true); return (T) f.get(o); }
    private static void ready(final GameActivity a) throws Exception { await("game ready", () -> emu(a) != null && emu(a).isReady()); }
    private static void key(Activity a, int action, int code) { a.dispatchKeyEvent(new KeyEvent(action, code)); }
    // ---- using the pages as a person would ----
    private static ScreenView screen(Activity a) throws Exception { ShadowLooper.idleMainLooper(); return field(a, "screen"); }
    private static Page page(Activity a) throws Exception { return field(screen(a), "page"); }
    private static void touch(ScreenView s, int action, float gx, float gy) {
        float k = s.getWidth() / 240f; long t = SystemClock.uptimeMillis();
        MotionEvent e = MotionEvent.obtain(t, t, action, gx * k, gy * k, 0); s.onTouchEvent(e); e.recycle();
    }
    private static void tapAt(Activity a, float gx, float gy) throws Exception { ScreenView s = screen(a); assertTrue("has a size", s.getWidth() > 0); touch(s, MotionEvent.ACTION_DOWN, gx, gy); touch(s, MotionEvent.ACTION_UP, gx, gy); ShadowLooper.runUiThreadTasks(); }
    /** Taps a button, row or drop-down option by its text. */
    private static void tap(Activity a, String text) throws Exception {
        Page p = page(a); assertNotNull("a page is open for " + text, p); Object open = field(p, "open");
        if (open != null) {
            String[] o = field(open, "options"); int x = field(p, "listX"), y = field(p, "listY");
            for (int i = 0; i < o.length; i++) if (o[i].contains(text)) { tapAt(a, x + 9, y + 1 + 25 * i + 12); return; }
            fail("no option " + text + " in " + Arrays.toString(o));
        }
        int head = ((String) field(p, "query")) == null ? 31 : 61, height = field(p, "height");
        for (Object i : (List<?>) field(p, "items")) if ((Integer) field(i, "kind") != 0 && text.equals(field(i, "text"))) {
            int x = field(i, "x"), y = field(i, "y"), w = field(i, "w"), h = field(i, "h"), at = head + y - p.scroll() + h / 2;
            if (at > height - 4) { p.scrollTo(y - 40); p.setHeight(height); at = head + y - p.scroll() + h / 2; }
            tapAt(a, x + w - 20, at); return;
        }
        fail("nothing called " + text);
    }
    private static boolean shows(Activity a, String text) throws Exception { for (Object i : (List<?>) field(page(a), "items")) if (((String) field(i, "text")).contains(text)) return true; return false; }
    private static void said(final Activity a, final String text) throws Exception { await("message " + text, () -> text.equals(screen(a).message())); }
    /** Keeps a picture of the screen, for looking at. */
    private static void shot(Activity a, String name) throws Exception {
        ScreenView s = screen(a); s.refresh(); Pixels g = field(s, "drawn"); int n = 3, top = field(s, "uiTop");
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(g.width * n, g.height * n, 1);
        for (int y = top * n; y < g.height * n; y++) for (int x = 0; x < g.width * n; x++) b.setRGB(x, y, g.data[y / n * g.width + x / n]);
        File f = new File("build/test/pages/" + name + ".png"); f.getParentFile().mkdirs(); javax.imageio.ImageIO.write(b, "png", f);
    }

    private static int sound(String m) throws Exception { java.lang.reflect.Method f = Sound.class.getDeclaredMethod(m); f.setAccessible(true); return (Integer) f.invoke(null); }
    private static void rate(int r) throws Exception { java.lang.reflect.Field f = Emulator.class.getDeclaredField("rate"); f.setAccessible(true); f.set(null, r); }
    private static Boolean directOn(GameActivity a) throws Exception { return field(field(emu(a), "audio"), "on"); }
    @Test public void playsStraightToTheDriver() throws Exception {
        rate(48000);
        ActivityController<GameActivity> c = play(Roms.BUILTIN); final GameActivity a = c.get(); ready(a);
        await("driver open", () -> directOn(a));
        int before = sound("queued"); Thread.sleep(500); int made = sound("queued") - before; // the stand-in never plays any
        assertTrue("about real time: " + made, made > 18000 && made < 30000);
        emu(a).setFast(true); await("quiet in fast forward", () -> !directOn(a));
        emu(a).setFast(false); await("back after it", () -> directOn(a));
        Object audio = field(emu(a), "audio");
        c.pause(); assertEquals("let go on leaving", false, field(audio, "on"));
        c.resume(); ready(a); await("back on return", () -> directOn(a));
        Sound.wanted = false; await("the player's choice", () -> !directOn(a) && field(field(emu(a), "audio"), "track") != null);
        Sound.wanted = true; await("and back", () -> directOn(a) && field(field(emu(a), "audio"), "track") == null);
    }
    @Test public void fallsBackToAndroidsSound() throws Exception {
        rate(48000); Sound.direct = false;
        try {
            final GameActivity a = play(Roms.BUILTIN).get(); ready(a);
            await("Android's route", () -> field(field(emu(a), "audio"), "track") != null);
            assertFalse(directOn(a));
        } finally { Sound.direct = true; }
    }
    @Test public void findsGamesIncludingZips() throws Exception {
        write(new File(home, "roms/One.gb"), LIBBET);
        write(new File(home, "roms/deep/Two.GBC"), UCITY);
        write(new File(home, "roms/notes.txt"), new byte[9]);
        write(new File(home, "roms/broken.zip"), new byte[99]);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(b);
        z.putNextEntry(new ZipEntry("readme.txt")); z.write(1); z.putNextEntry(new ZipEntry("x/Three.gb")); z.write(LIBBET); z.close();
        write(new File(home, "roms/Three.zip"), b.toByteArray());
        List<String> names = new ArrayList<>();
        for (String p : Roms.scan()) names.add(Roms.title(p));
        assertEquals(Arrays.asList("One", "Three", "Two"), names);
        assertArrayEquals(LIBBET, Roms.read(RuntimeEnvironment.getApplication(), new File(home, "roms/Three.zip").getPath()));
        assertArrayEquals(UCITY, Roms.read(RuntimeEnvironment.getApplication(), Roms.BUILTIN));
        try { Roms.read(RuntimeEnvironment.getApplication(), new File(home, "roms/broken.zip").getPath()); fail(); } catch (IOException expected) {}
    }
    @Test public void listSearchAndEnterOpensGame() throws Exception {
        write(new File(home, "roms/Tetris-like.gb"), LIBBET);
        ActivityController<LibraryActivity> c = Robolectric.buildActivity(LibraryActivity.class);
        open.add(c);
        final LibraryActivity a = c.setup().get();
        final List<String> shown = field(a, "shown");
        await("scan", () -> shown.size() == 2);
        assertTrue(new File(home, "saves").isDirectory());
        shot(a, "library");
        for (char ch : "TETRIS".toCharArray()) a.dispatchKeyEvent(new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_UNKNOWN, 0, 0, 1, ch));
        assertEquals(1, shown.size()); shot(a, "library-search");
        key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER);
        Intent i = Shadow.<ShadowActivity>extract(a).getNextStartedActivity();
        assertEquals(GameActivity.class.getName(), i.getComponent().getClassName());
        assertTrue(i.getStringExtra("rom").endsWith("Tetris-like.gb"));
        for (int n = 0; n < 9; n++) a.dispatchKeyEvent(new KeyEvent(0, "q", 0, 0));
        assertEquals(0, shown.size()); shot(a, "library-none"); key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER);
        assertNull(Shadow.<ShadowActivity>extract(a).getNextStartedActivity());
        key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL); assertEquals("TETRISqqqqqqqq", field(a, "query"));
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK); assertEquals(2, shown.size()); assertFalse(a.isFinishing());
        tap(a, "\u00b5City"); assertEquals(Roms.BUILTIN, Shadow.<ShadowActivity>extract(a).getNextStartedActivity().getStringExtra("rom"));
    }
    @Test public void longListScrollsAndGlides() throws Exception {
        String[] names = { "Pok\u00e9mon-like Adventure", "A Very Long Game Name That Cannot Possibly Fit On One Line", "\u00c4ventyr", "Zelda-like", "Kirby-like", "Wario-like", "Mole-like", "Golf-like", "Dr. Like", "\u30b2\u30fc\u30e0" };
        for (String n : names) write(new File(home, "roms/" + n + ".gbc"), UCITY);
        ActivityController<LibraryActivity> c = Robolectric.buildActivity(LibraryActivity.class); open.add(c);
        LibraryActivity a = c.setup().get(); final List<String> shown = field(a, "shown"); await("scan", () -> shown.size() == 11);
        shot(a, "library-many");
        Page p = page(a); Intent before = Shadow.<ShadowActivity>extract(a).getNextStartedActivity(); assertNull(before);
        p.down(100, 200, 0); for (int t = 1; t <= 5; t++) p.move(100, 200 - 12 * t, 10 * t); p.up(100, 140, 52);
        int s = p.scroll(); assertEquals(60, s); assertNull("a drag opens nothing", Shadow.<ShadowActivity>extract(a).getNextStartedActivity());
        int n = 0; while (p.glide(16)) assertTrue(++n < 500); assertTrue(p.scroll() > s);
        shot(a, "library-scrolled");
        for (int k = 0; k < 20; k++) p.key(Page.DOWN); p.key(Page.OK);
        assertEquals(shown.get(10), Shadow.<ShadowActivity>extract(a).getNextStartedActivity().getStringExtra("rom"));
    }
    private static int held(GameActivity a) throws Exception { Pad p = field(emu(a), "pad"); return (Integer) field(p, "held"); }
    @Test public void keysReachTheGameAndAreReleased() throws Exception {
        GameActivity a = play(Roms.BUILTIN).get();
        ready(a);
        key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_W); key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_L);
        assertEquals(Core.UP | Core.A, held(a));
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_W);
        assertEquals(Core.A, held(a));
        key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_T);
        assertTrue((Boolean) field(emu(a), "fast"));
        a.onWindowFocusChanged(false);
        assertEquals(0, held(a));
        assertFalse((Boolean) field(emu(a), "fast"));
    }
    @Test public void leavingSavesAndComingBackResumes() throws Exception {
        ActivityController<GameActivity> c = play(Roms.BUILTIN);
        ready(c.get());
        final ScreenView s = field(c.get(), "screen");
        final java.nio.ByteBuffer pic = field(s, "picture");
        await("a picture", () -> { synchronized (pic) { for (int i = 0; i < pic.capacity(); i++) if (pic.get(i) != pic.get(i & 1)) return true; } return false; });
        c.pause();
        assertNull(emu(c.get()));
        File[] states = new File(home, "states").listFiles();
        assertEquals(1, states.length); assertTrue(states[0].getName().endsWith(".auto"));
        c.resume(); ready(c.get());
        c.pause().stop().destroy();
    }
    @Test public void menuPausesSavesAndLoads() throws Exception {
        GameActivity a = play(Roms.BUILTIN).get();
        ready(a);
        key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_M);
        assertNotNull(page(a)); assertTrue((Boolean) field(emu(a), "paused")); shot(a, "menu");
        tap(a, "Save"); assertTrue(page(a).listOpen()); shot(a, "menu-save"); tap(a, "3   Empty");
        final File slot = emu(a).slot(3);
        await("slot file", slot::exists);
        said(a, "Saved to slot 3");
        assertNull(page(a)); assertFalse((Boolean) field(emu(a), "paused"));
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK); tap(a, "Load"); shot(a, "menu-load"); tap(a, "3   "); said(a, "Loaded slot 3");
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK); tap(a, "Load"); tap(a, "1   Empty"); said(a, "That slot is empty"); shot(a, "menu-message");
        assertNotNull("still open, to pick another", page(a));
        write(slot, new byte[(int) slot.length()]);
        tap(a, "Load"); tap(a, "3   "); said(a, "Slot 3 could not be loaded");
        assertTrue(emu(a).isReady());
    }
    @Test public void dropDownsSetAndKeepSettings() throws Exception {
        GameActivity a = play(Roms.BUILTIN).get();
        ready(a);
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK);
        tap(a, "Picture"); assertEquals("only opens the list", 0, prefs().getInt("picture", 0)); shot(a, "menu-picture");
        tapAt(a, 5, 235); assertFalse("a tap outside closes it", page(a).listOpen()); assertEquals(0, prefs().getInt("picture", 0)); assertNotNull(page(a));
        tap(a, "Picture"); tap(a, "Original shape"); assertEquals(1, prefs().getInt("picture", 0));
        tap(a, "Sound"); tap(a, "Android"); assertFalse(Sound.wanted); shot(a, "menu-sound"); tap(a, "Sound"); tap(a, "less delay"); assertTrue(Sound.wanted); assertFalse(prefs().getBoolean("androidSound", true));
        tap(a, "Sound"); tap(a, "Off"); assertTrue(prefs().getBoolean("muted", false)); assertTrue((Boolean) field(emu(a), "muted"));
        tap(a, "Old game colours"); shot(a, "menu-colours"); tap(a, "Game Boy green"); assertEquals(1, prefs().getInt("colours", 0));
        shot(a, "menu-changed");
        tap(a, "Restart"); shot(a, "restart"); tap(a, "Cancel"); assertTrue(shows(a, "Picture"));
        tap(a, "Restart"); tap(a, "Restart");
        assertNull(page(a)); assertFalse((Boolean) field(emu(a), "paused"));
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK); tapAt(a, 225, 14); assertNull("the cross closes it", page(a));
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK); tap(a, "Quit game");
        assertTrue(a.isFinishing());
    }
    @Test public void menuWorksWithTheGameKeys() throws Exception {
        GameActivity a = play(Roms.BUILTIN).get(); ready(a);
        int[] go = { KeyEvent.KEYCODE_M, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_L }; // open, first item, Picture, its list, third
        for (int k : go) { key(a, KeyEvent.ACTION_DOWN, k); key(a, KeyEvent.ACTION_UP, k); }
        assertEquals(2, prefs().getInt("picture", 0)); shot(a, "menu-keys"); assertEquals("nothing reaches the game", 0, held(a));
        key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER); assertTrue(page(a).listOpen());
        key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_K); assertFalse(page(a).listOpen()); assertEquals(2, prefs().getInt("picture", 0));
        key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_K); assertNull(page(a));
    }
    @Test public void buttonsUnderTheGame() throws Exception {
        prefs().edit().putInt("picture", 1).commit();
        GameActivity a = play(Roms.BUILTIN).get(); ready(a); ScreenView s = screen(a);
        shot(a, "strip"); assertEquals(216, (int) field(s, "uiTop"));
        tapAt(a, 120, 100); assertNull("a tap on the game does nothing", page(a));
        touch(s, MotionEvent.ACTION_DOWN, 180, 230); assertEquals(Core.START, held(a)); shot(a, "strip-held");
        key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_L); assertEquals(Core.START | Core.A, held(a)); key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_L);
        touch(s, MotionEvent.ACTION_MOVE, 140, 230); assertEquals("sliding off lets go", 0, held(a)); touch(s, MotionEvent.ACTION_UP, 140, 230);
        touch(s, MotionEvent.ACTION_DOWN, 135, 238); assertEquals(Core.SELECT, held(a)); touch(s, MotionEvent.ACTION_CANCEL, 135, 238); assertEquals(0, held(a));
        tapAt(a, 220, 230); assertTrue((Boolean) field(emu(a), "fast")); shot(a, "strip-fast"); tapAt(a, 220, 230); assertFalse((Boolean) field(emu(a), "fast"));
        tapAt(a, 90, 230); assertTrue(page(a).listOpen()); assertEquals("Load", field(field(page(a), "open"), "text")); page(a).back(); tapAt(a, 225, 14); assertNull(page(a));
        tapAt(a, 10, 230); assertNotNull(page(a)); assertFalse(page(a).listOpen());
        tap(a, "Picture"); tap(a, "Even pixels"); tapAt(a, 225, 14); shot(a, "strip-even"); assertEquals(192, (int) field(s, "uiTop"));
        tapAt(a, 10, 215); assertNotNull(page(a)); tap(a, "Picture"); tap(a, "Fill screen"); tapAt(a, 225, 14);
        tapAt(a, 120, 100); assertNotNull("full screen: a tap opens the menu", page(a));
    }
    private static void pass(int ms) { ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS); }
    @Test public void buttonsHideAndTheFirstTouchOnlyBringsThemBack() throws Exception {
        prefs().edit().putInt("picture", 1).commit();
        GameActivity a = play(Roms.BUILTIN).get(); ready(a); ScreenView s = screen(a);
        s.showStrip(); pass(2900); assertTrue((Boolean) field(s, "strip")); pass(200); assertFalse((Boolean) field(s, "strip")); shot(a, "strip-hidden");
        touch(s, MotionEvent.ACTION_DOWN, 180, 230); assertTrue((Boolean) field(s, "strip")); assertEquals("not pressed yet", 0, held(a)); touch(s, MotionEvent.ACTION_UP, 180, 230);
        touch(s, MotionEvent.ACTION_DOWN, 180, 230); assertEquals(Core.START, held(a));
        pass(5000); assertTrue("stays while held", (Boolean) field(s, "strip")); assertEquals(Core.START, held(a));
        touch(s, MotionEvent.ACTION_UP, 180, 230); assertEquals(0, held(a)); pass(2900); assertTrue((Boolean) field(s, "strip")); pass(200); assertFalse((Boolean) field(s, "strip"));
        tapAt(a, 10, 230); assertNull("MENU was hidden", page(a)); tapAt(a, 10, 230); assertNotNull(page(a));
        pass(5000); page(a).back(); assertTrue("back after the menu", (Boolean) field(s, "strip")); pass(3100); assertFalse((Boolean) field(s, "strip"));
        touch(s, MotionEvent.ACTION_DOWN, 100, 50); assertTrue("a touch on the game counts too", (Boolean) field(s, "strip")); touch(s, MotionEvent.ACTION_CANCEL, 100, 50);
    }
    @Test public void menuTapWhileLeavingIsHarmless() throws Exception {
        ActivityController<GameActivity> c = play(Roms.BUILTIN);
        ready(c.get());
        key(c.get(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK);
        c.pause();
        for (String t : new String[] { "Save", "Sound", "Keys", "Restart" }) { tap(c.get(), t); if (page(c.get()).listOpen()) page(c.get()).key(Page.OK); }
        c.resume(); ready(c.get()); assertTrue((Boolean) field(emu(c.get()), "paused"));
    }
    @Test public void changingKeys() throws Exception {
        GameActivity a = play(Roms.BUILTIN).get();
        ready(a);
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK); tap(a, "Keys"); shot(a, "keys");
        tap(a, "W"); shot(a, "press-key"); key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_L); press(a, KeyEvent.KEYCODE_E);  // Up, main key
        assertTrue(shows(a, "Fast forward"));
        cell(a, 4, 1); press(a, KeyEvent.KEYCODE_P);          // A, backup key
        said(a, "A is now L or P"); shot(a, "keys-changed");
        page(a).back(); page(a).back(); assertNull(page(a)); assertFalse((Boolean) field(emu(a), "paused"));
        Keys k = new Keys(prefs());                           // as after a restart
        assertEquals(0, k.action(KeyEvent.KEYCODE_E)); assertEquals(-1, k.action(KeyEvent.KEYCODE_W));
        assertEquals(4, k.action(KeyEvent.KEYCODE_L)); assertEquals(4, k.action(KeyEvent.KEYCODE_P));
        key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_L); key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_P); key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_L);
        assertEquals("still held with the backup key", Core.A, held(a));
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_P); assertEquals(0, held(a));
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK); tap(a, "Keys"); cell(a, 4, 1); shot(a, "press-key-backup"); tap(a, "Remove");
        assertEquals(-1, new Keys(prefs()).action(KeyEvent.KEYCODE_P));
        tap(a, "Use default keys"); shot(a, "defaults"); tap(a, "Use defaults");
        assertEquals(0, new Keys(prefs()).action(KeyEvent.KEYCODE_W));
        tap(a, "W"); key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK); assertTrue("back leaves without a change", shows(a, "Fast forward")); assertEquals(0, new Keys(prefs()).action(KeyEvent.KEYCODE_W));
    }
    private static void cell(GameActivity a, int action, int slot) throws Exception { ((Page.Listener) field(a, "picks")).onPick(100 + 2 * action + slot, -1); }
    /** Every place that takes text must be able to draw it, inside the page. */
    @Test public void fontAndFit() {
        for (char c = ' '; c < 0x180; c++) if (c < 127 || c > 160) assertTrue(Pixels.measure("" + c, false) > 0);
        assertTrue(Pixels.measure(Pixels.fit("A very long name that goes on and on and on for ever", 100, true), true) <= 100);
        Pixels g = new Pixels(40); g.text("\u00c5\u00e9\u00fc clipped at the edges of the picture without any trouble at all", -5, -3, Pixels.LIGHT); g.fill(-5, 30, 500, 50, Pixels.MID); g.frame(230, 35, 20, 20, Pixels.DIM);
    }
    /** Stands in for the phone: remembers whether its bar shows. */
    @Test public void phoneBarIsAlwaysPutBack() throws Exception {
        prefs().edit().putBoolean("barHidden", true).commit();   // the app was stopped during a game
        PhoneBar.show(RuntimeEnvironment.getApplication());      // no BlackBerry here: must not crash, and tries again next time
        assertTrue(prefs().getBoolean("barHidden", false));
    }
    @Test public void noActionEverLosesItsOnlyKey() {
        Keys k = new Keys(prefs()); k.reset();
        k.set(Keys.MAIN, 0, KeyEvent.KEYCODE_S);              // Up takes Down's key: they trade
        assertEquals(1, k.action(KeyEvent.KEYCODE_W)); assertEquals(0, k.action(KeyEvent.KEYCODE_S));
        assertTrue(k.set(Keys.BACKUP, 0, KeyEvent.KEYCODE_W).contains("only key for Down"));
        assertTrue(k.set(Keys.BACKUP, 0, KeyEvent.KEYCODE_S).contains("only key for Up"));
        Random r = new Random(1); int[] some = { 29, 30, 31, 32, 47, 51, 40, 39, 62, 66, 48, 41, 0x100000 + 39 };
        for (int n = 0; n < 20000; n++) {
            k.set(r.nextInt(2), r.nextInt(Keys.COUNT), some[r.nextInt(some.length)]);
            if (n % 7 == 0) k.clearBackup(r.nextInt(Keys.COUNT));
            Set<Integer> seen = new HashSet<>();
            for (int i = 0; i < Keys.COUNT; i++) for (int s = 0; s < 2; s++) { int c = k.get(s, i); assertTrue(c != Keys.NONE ? seen.add(c) : s == Keys.BACKUP); }
        }
    }
    /** Exactly what the phone sent: no key code, only the character as scan code. */
    @Test public void phoneKeys() {
        int[][] want = { { 119, KeyEvent.KEYCODE_W }, { 108, KeyEvent.KEYCODE_L }, { 32, KeyEvent.KEYCODE_SPACE }, { 39, 0x100000 + 39 }, { 61673, 0x100000 + 61673 } };
        for (int[] w : want) assertEquals(w[1], Keys.code(new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_UNKNOWN, 0, 0, 1, w[0])));
        assertEquals("Alt", Keys.label(0x100000 + 61673)); assertEquals("'", Keys.label(0x100000 + 39));
    }
    private static void press(Activity a, int code) { key(a, KeyEvent.ACTION_DOWN, code); key(a, KeyEvent.ACTION_UP, code); ShadowLooper.runUiThreadTasks(); }
    /** A cartridge with a battery and clock that writes 0x5A to its save memory, then loops. */
    private static byte[] batteryGame() {
        byte[] r = new byte[0x8000];
        r[0x100] = 0x18; r[0x101] = 0x4E; r[0x147] = 0x10; r[0x149] = 3; r[0x143] = (byte) 0x80;
        int[] code = { 0x3E, 0x0A, 0xEA, 0, 0, 0x3E, 0x5A, 0xEA, 0, 0xA0, 0x18, 0xFE };
        for (int i = 0; i < code.length; i++) r[0x150 + i] = (byte) code[i];
        return r;
    }
    @Test public void batterySaveIsWrittenAndSurvives() throws Exception {
        File rom = new File(home, "roms/Clock Game.gbc"), sav = new File(home, "saves/Clock Game.sav");
        write(rom, batteryGame());
        byte[] mine = new byte[4 * 8192 + 48]; mine[0x100] = 0x77;
        write(sav, mine);                       // copied in from another emulator
        ActivityController<GameActivity> c = play(rom.getPath());
        ready(c.get());
        await("autosave", () -> { byte[] d = Files.readAllBytes(sav.toPath()); return d.length == mine.length && d[0] == 0x5A; });
        c.pause();
        byte[] d = Files.readAllBytes(sav.toPath());
        assertEquals(0x77, d[0x100]);
        int stamp = java.nio.ByteBuffer.wrap(d, 4 * 8192 + 40, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt();
        assertTrue(Math.abs(stamp - System.currentTimeMillis() / 1000) < 60);
        assertFalse(new File(sav.getPath() + ".tmp").exists());
    }
    @Test public void badFilesAreRefusedAndTheNextGameWorks() throws Exception {
        File bad = new File(home, "roms/bad.gb"); write(bad, new byte[100]);
        final GameActivity a = play(bad.getPath()).get();
        await("closes", a::isFinishing);
        assertTrue(ShadowToast.getTextOfLatestToast().contains("doesn't look like"));
        final GameActivity b = play(new File(home, "gone.gb").getPath()).get();
        await("closes", b::isFinishing);
        ready(play(Roms.BUILTIN).get());
    }
    @Test public void aGameThatStopsWithTheScreenOffCanBeLeft() throws Exception {
        byte[] r = batteryGame(); int[] code = { 0xAF, 0xE0, 0x40, 0x18, 0xFE };
        for (int i = 0; i < code.length; i++) r[0x150 + i] = (byte) code[i];
        File rom = new File(home, "roms/dark.gbc"); write(rom, r);
        ActivityController<GameActivity> c = play(rom.getPath());
        ready(c.get()); Thread.sleep(100);
        long t = System.currentTimeMillis(); c.pause(); assertTrue(System.currentTimeMillis() - t < 2000);
        ready(play(Roms.BUILTIN).get());
    }
    @Test public void pictureFitsTheScreen() {
        assertEquals(new Rect(40, 0, 680, 576), ScreenView.place(720, 720, ScreenView.EVEN)); // 4x on the Q10
        assertEquals(new Rect(0, 0, 720, 648), ScreenView.place(720, 720, ScreenView.SHAPE)); // full width, at the top
        assertEquals(new Rect(0, 0, 720, 648), ScreenView.place(720, 719, ScreenView.SHAPE)); // the hidden bar keeps one row
        assertEquals(new Rect(0, 0, 720, 720), ScreenView.place(720, 720, ScreenView.FILL));
        Rect small = ScreenView.place(100, 100, ScreenView.EVEN); assertTrue(small.left >= 0 && small.top >= 0 && small.width() <= 100 && small.bottom <= 90);
    }
    @Test public void firstRunShowsControlsOnce() throws Exception {
        prefs().edit().clear().commit();
        GameActivity a = play(Roms.BUILTIN).get();
        assertTrue(shows(a, "Fast forward")); shot(a, "controls");
        ready(a); assertTrue((Boolean) field(emu(a), "paused"));
        key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER); assertNull(page(a));
        assertFalse((Boolean) field(emu(a), "paused")); assertTrue(prefs().getBoolean("helped", false));
    }
    @Test public void thisIsAndroid43() { assertEquals(18, Build.VERSION.SDK_INT); }
    @Test public void unreadableSaveIsKeptNotOverwritten() throws Exception {
        File rom = new File(home, "roms/Clock Game.gbc"), sav = new File(home, "saves/Clock Game.sav"), kept = new File(sav.getPath() + ".unreadable");
        write(rom, batteryGame()); write(sav, new byte[] { 1, 2, 3 });
        assertTrue(sav.setReadable(false));
        ready(play(rom.getPath()).get());
        await("new save", () -> sav.length() > 8192);
        assertEquals(3, kept.length());
    }
    /** Robolectric cannot copy into 16-bit bitmaps; Android can. */
    @org.robolectric.annotation.Implements(android.graphics.Bitmap.class)
    public static class Bitmap16 extends ShadowLegacyBitmap {
        static volatile int copied;
        @org.robolectric.annotation.Implementation @Override protected void copyPixelsFromBuffer(java.nio.Buffer b) { assertEquals(Core.FRAME_BYTES, b.remaining()); copied++; }
    }
    /** Stands in for the phone's screen: hands out a canvas and counts finished pictures. */
    @Test public void picturesAreDrawnUntilTheScreenGoes() throws Exception {
        final GameActivity a = play(Roms.BUILTIN).get();
        final android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(720, 648, android.graphics.Bitmap.Config.RGB_565);
        final int[] n = new int[2]; // locked, posted
        SurfaceHolder h = (SurfaceHolder) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { SurfaceHolder.class }, (x, m, args) -> {
            if (m.getName().equals("lockCanvas")) { n[0]++; return new android.graphics.Canvas(b); }
            if (m.getName().equals("unlockCanvasAndPost")) n[1]++;
            return null; });
        ScreenView s = field(a, "screen");
        s.surfaceDestroyed(h); s.surfaceCreated(h); s.surfaceChanged(h, 4, 720, 648);
        await("pictures", () -> { s.surfaceChanged(h, 4, 720, 648); return n[1] > 20; }); // a still picture is not redrawn by itself
        s.surfaceDestroyed(h);
        int end = n[0]; Thread.sleep(100);
        assertEquals("drawn after the screen went away", end, n[0]); assertEquals(end, n[1]); assertTrue("copied " + Bitmap16.copied + " drawn " + end, Bitmap16.copied >= end);
        assertTrue(emu(a).isReady());
    }

    @Test public void shortPressesAreNeverMissed() {
        Pad p = new Pad(); p.set(Core.A); p.set(0);
        for (int i = 0; i < Pad.MIN_FRAMES; i++) assertEquals(Core.A, p.next());
        assertEquals(0, p.next());
        p.set(Core.UP | Core.A); for (int i = 0; i < 20; i++) p.next(); p.set(Core.UP);
        assertEquals(Core.UP, p.next()); p.set(0); assertEquals(0, p.next());
    }
    /** The phone's key map has no letters, so they may come without a key code. */
    @Test public void lettersWithoutAKeyCodeWork() {
        KeyEvent w = new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_UNKNOWN, 0, 0, 0, 'w');
        assertEquals(KeyEvent.KEYCODE_W, Keys.code(w));
        assertEquals(KeyEvent.KEYCODE_L, Keys.code(new KeyEvent(0, "L", 0, 0)));
        assertEquals(KeyEvent.KEYCODE_SPACE, Keys.code(new KeyEvent(0, " ", 0, 0)));
        assertEquals(KeyEvent.KEYCODE_UNKNOWN, Keys.code(new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_UNKNOWN, 0)));
    }
}
