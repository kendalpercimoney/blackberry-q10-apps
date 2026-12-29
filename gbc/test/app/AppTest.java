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
@Config(sdk = 18, shadows = AppTest.Bitmap16.class)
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
    private static AlertDialog dialog() { ShadowLooper.idleMainLooper(); return ShadowAlertDialog.getLatestAlertDialog(); }
    private static void pick(int item) { AlertDialog d = dialog(); Shadow.<ShadowAlertDialog>extract(d).clickOnItem(item); ShadowLooper.idleMainLooper(); }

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
        EditText search = field(a, "search");
        search.setText("TETRIS");
        assertEquals(1, shown.size());
        search.onEditorAction(0);
        Intent i = Shadow.<ShadowActivity>extract(a).getNextStartedActivity();
        assertEquals(GameActivity.class.getName(), i.getComponent().getClassName());
        assertTrue(i.getStringExtra("rom").endsWith("Tetris-like.gb"));
        search.setText("nothing like this"); search.onEditorAction(0);
        assertNull(Shadow.<ShadowActivity>extract(a).getNextStartedActivity());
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
        assertTrue(dialog().isShowing()); assertTrue((Boolean) field(emu(a), "paused"));
        pick(1); pick(2);                       // Save state, slot 3
        final File slot = emu(a).slot(3);
        await("slot file", slot::exists);
        await("saved message", () -> "Saved to slot 3".equals(ShadowToast.getTextOfLatestToast()));
        assertFalse((Boolean) field(emu(a), "paused"));
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK); pick(2); pick(2);
        await("loaded message", () -> "Loaded slot 3".equals(ShadowToast.getTextOfLatestToast()));
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK); pick(2); pick(0);
        await("empty message", () -> "That slot is empty".equals(ShadowToast.getTextOfLatestToast()));
        write(slot, new byte[(int) slot.length()]);
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK); pick(2); pick(2);
        await("damaged message", () -> "Slot 3 could not be loaded".equals(ShadowToast.getTextOfLatestToast()));
        assertTrue(emu(a).isReady());
    }
    @Test public void menuSettingsAreKept() throws Exception {
        GameActivity a = play(Roms.BUILTIN).get();
        ready(a);
        for (int i = 3; i <= 5; i++) { key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK); pick(i); }
        assertEquals(1, prefs().getInt("picture", 0)); assertTrue(prefs().getBoolean("muted", false)); assertEquals(1, prefs().getInt("colours", 0));
        assertTrue((Boolean) field(emu(a), "muted"));
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK); pick(7);
        dialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        await("runs on", () -> !(Boolean) field(emu(a), "paused"));
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK); pick(8);
        assertTrue(a.isFinishing());
    }
    @Test public void menuTapWhileLeavingIsHarmless() throws Exception {
        ActivityController<GameActivity> c = play(Roms.BUILTIN);
        ready(c.get());
        key(c.get(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK);
        AlertDialog d = dialog();
        c.pause();
        for (int i = 1; i < 6; i++) Shadow.<ShadowAlertDialog>extract(d).clickOnItem(i);
        c.resume(); ready(c.get());
    }
    @Test public void changingKeys() throws Exception {
        GameActivity a = play(Roms.BUILTIN).get();
        ready(a);
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK); pick(6);
        pick(0); pick(0); press(KeyEvent.KEYCODE_E);          // Up, main key
        pick(4); pick(1); press(KeyEvent.KEYCODE_P);          // A, backup key
        assertEquals("A is now L or P", ShadowToast.getTextOfLatestToast());
        dialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        await("unpaused", () -> !(Boolean) field(emu(a), "paused"));
        Keys k = new Keys(prefs());                           // as after a restart
        assertEquals(0, k.action(KeyEvent.KEYCODE_E)); assertEquals(-1, k.action(KeyEvent.KEYCODE_W));
        assertEquals(4, k.action(KeyEvent.KEYCODE_L)); assertEquals(4, k.action(KeyEvent.KEYCODE_P));
        key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_L); key(a, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_P); key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_L);
        assertEquals("still held with the backup key", Core.A, held(a));
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_P); assertEquals(0, held(a));
        key(a, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK); pick(6); pick(4); pick(2);   // remove the backup
        assertEquals(-1, new Keys(prefs()).action(KeyEvent.KEYCODE_P));
        dialog().getButton(DialogInterface.BUTTON_NEUTRAL).performClick(); dialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick(); ShadowLooper.idleMainLooper();
        assertEquals(0, new Keys(prefs()).action(KeyEvent.KEYCODE_W));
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
    private static void press(int code) {
        AlertDialog d = dialog();
        d.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code)); d.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
        ShadowLooper.idleMainLooper();
    }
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
        assertEquals(new Rect(40, 36, 680, 612), ScreenView.place(720, 648, ScreenView.EVEN)); // 4x on the Q10
        assertEquals(new Rect(0, 36, 720, 684), ScreenView.place(720, 720, ScreenView.SHAPE));
        assertEquals(new Rect(0, 0, 720, 720), ScreenView.place(720, 720, ScreenView.FILL));
        Rect small = ScreenView.place(100, 100, ScreenView.EVEN); assertTrue(small.left >= 0 && small.top >= 0 && small.width() == 100);
    }
    @Test public void firstRunShowsControlsOnce() throws Exception {
        prefs().edit().clear().commit();
        GameActivity a = play(Roms.BUILTIN).get();
        assertTrue(Shadow.<ShadowAlertDialog>extract(dialog()).getMessage().toString().contains("Up:  W"));
        ready(a); assertTrue((Boolean) field(emu(a), "paused"));
        dialog().dismiss(); ShadowLooper.idleMainLooper();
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
