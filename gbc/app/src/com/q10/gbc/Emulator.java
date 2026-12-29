package com.q10.gbc;

import android.content.Context;
import android.media.*;
import android.os.SystemClock;
import android.util.Log;
import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.zip.CRC32;

/** Runs one game on its own thread. Sound output sets the pace. */
final class Emulator extends Thread {
    /** Called on the game thread. */
    interface Listener { void onFrame(); void onMessage(String s); void onFailed(String s); }

    static final String TAG = "GBCPlayer";
    static final int SLOTS = 4;
    private static final long FRAME_NS = 16742706L;      // 59.7275 frames a second
    private static final int FAST_FACTOR = 4;            // speed, and share of frames drawn, in fast forward
    private static final int AUTOSAVE_FRAMES = 180;      // about 3 seconds after the game writes its save
    private static final int REPORT_FRAMES = 600;
    private static int rate;                             // guarded by Emulator.class

    private final Context ctx;
    private final String rom;
    private final Listener out;
    private final ConcurrentLinkedQueue<Runnable> jobs = new ConcurrentLinkedQueue<Runnable>();
    private final Object lock = new Object();
    private boolean paused, quit;                        // guarded by lock
    private final Pad pad = new Pad();
    private volatile boolean fast, muted, ready;
    private volatile String stateBase;

    // Only the game thread uses these.
    private int palette;
    private String sav;
    private AudioTrack audio;
    private boolean persisted, warned;

    Emulator(Context c, String rom, int palette, boolean muted, Listener l) {
        super("gbc-emulator");
        ctx = c.getApplicationContext(); this.rom = rom; this.palette = palette; this.muted = muted; out = l;
    }

    // ---- controls, for the screen's thread ----
    void setPad(int p) { pad.set(p); }
    void setFast(boolean f) { fast = f; }
    void setMuted(boolean m) { muted = m; }
    void setPaused(boolean p) { synchronized (lock) { paused = p; lock.notifyAll(); } }
    boolean isReady() { return ready; }
    /** Stops, saving first. Waits, so the next game never shares the engine. */
    void finish() {
        synchronized (lock) { quit = true; lock.notifyAll(); }
        try { join(4000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
    /** File of a save slot, 1 to SLOTS. Only once ready. */
    File slot(int n) { return new File(stateBase + ".s" + n); }

    void saveSlot(final int n) { post(new Runnable() { public void run() {
        out.onMessage(Core.saveState(slot(n).getPath(), Core.now()) == 0 ? "Saved to slot " + n : "Could not save. Is storage full?");
    } }); }
    void loadSlot(final int n) { post(new Runnable() { public void run() {
        flush();
        out.onMessage(Core.loadState(slot(n).getPath(), Core.now()) == 0 ? "Loaded slot " + n : "Slot " + n + " could not be loaded");
    } }); }
    void restart() { post(new Runnable() { public void run() { flush(); Core.reset(); } }); }
    void setPalette(final int p) { post(new Runnable() { public void run() { Core.setPalette(p); } }); }
    private void post(Runnable r) { jobs.add(r); synchronized (lock) { lock.notifyAll(); } }

    // ---- game thread ----
    @Override public void run() {
        synchronized (Emulator.class) { // the engine is a single global instance
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
            try {
                if (!open()) return;
                openAudio();
                ready = true;
                loop();
                persist();
            } catch (Throwable t) {
                Log.e(TAG, "game stopped", t);
                out.onFailed("Couldn't open this game: " + t.getMessage());
            } finally {
                ready = false;
                if (audio != null) audio.release();
            }
        }
    }
    private boolean open() throws java.io.IOException {
        if (rate == 0) rate = AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC) == 48000 ? 48000 : 44100;
        byte[] data = Roms.read(ctx, rom);
        CRC32 crc = new CRC32();
        crc.update(data);
        String name = Roms.saveName(rom);
        sav = new File(Roms.dir("saves"), name + ".sav").getPath();
        stateBase = new File(Roms.dir("states"), name + "-" + Long.toHexString(crc.getValue())).getPath();
        int rc = Core.load(data, rate);
        if (rc != 0) { out.onFailed("This file doesn't look like a Game Boy game (" + rc + ")"); return false; }
        Core.setPalette(palette);
        restore();
        return true;
    }
    /** Battery save first, then the exact spot where the player left. */
    private void restore() {
        File s = new File(sav), auto = new File(stateBase + ".auto");
        if (Core.loadSram(sav, Core.now()) < 0 && s.length() > 0) {
            // Never let the autosave overwrite a file we could not read.
            File kept = new File(sav + ".unreadable");
            Log.w(TAG, "unreadable save kept: " + s.renameTo(kept));
            out.onMessage("The save file could not be read. It was kept as " + kept.getName());
        }
        // A newer .sav means the player copied one in, so let it win.
        if (auto.exists() && s.lastModified() <= auto.lastModified() + 5000 && Core.loadState(auto.getPath(), Core.now()) != 0)
            Log.w(TAG, "could not resume");
    }
    private void flush() {
        if (!Core.unsaved()) return;
        boolean ok = Core.saveSram(sav, Core.now()) >= 0;
        if (!ok && !warned) out.onMessage("Could not write the game's save file. Is storage full?");
        warned = !ok; // say it once, not every few seconds
    }
    private void persist() {
        if (persisted) return;
        flush();
        if (Core.saveState(stateBase + ".auto", Core.now()) != 0) Log.w(TAG, "could not save the resume point");
        persisted = true;
    }
    private void openAudio() {
        try {
            int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            int want = Math.max(min, rate / 60 * 4 * 4); // about four frames
            AudioTrack a = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT, want, AudioTrack.MODE_STREAM);
            if (a.getState() != AudioTrack.STATE_INITIALIZED) { a.release(); return; }
            Log.i(TAG, "audio rate=" + rate + " min=" + min + " buffer=" + want);
            a.play();
            audio = a;
        } catch (Exception e) { Log.w(TAG, "no sound", e); } // the timer sets the pace instead
    }
    private void runJobs() { for (Runnable r; (r = jobs.poll()) != null;) { r.run(); persisted = false; } }

    /** Waits while paused. Returns false when it is time to stop. */
    private boolean waitWhilePaused() throws InterruptedException {
        synchronized (lock) { if (quit) return false; if (!paused) return true; }
        persist(); // the phone may stop the app at any moment now
        if (audio != null) audio.pause();
        long since = SystemClock.elapsedRealtime();
        while (true) {
            synchronized (lock) {
                if (quit) return false;
                if (!paused) break;
                if (jobs.isEmpty()) lock.wait();
            }
            runJobs();
        }
        Core.advanceClock((int) ((SystemClock.elapsedRealtime() - since) / 1000));
        if (audio != null) audio.play();
        return true;
    }
    private boolean mustPause() { synchronized (lock) { return paused || quit; } }

    private void loop() throws InterruptedException {
        short[] sound = new short[8192];
        long next = System.nanoTime(), reportStart = next, work = 0;
        int count = 0, reported = 0, unsavedFor = 0;
        while (true) {
            runJobs();
            if (mustPause()) {
                if (!waitWhilePaused()) return;
                next = reportStart = System.nanoTime(); reported = 0; work = 0;
            }
            persisted = false;
            boolean ff = fast, draw = !ff || count % FAST_FACTOR == 0;
            count++;
            long start = System.nanoTime();
            int n = Core.run(pad.next(), draw, sound);
            if (draw) out.onFrame();
            work += System.nanoTime() - start;

            if (muted) Arrays.fill(sound, 0, n, (short) 0);
            boolean paced = !ff && audio != null && n > 0 && audio.write(sound, 0, n) > 0;
            long now = System.nanoTime();
            next += ff ? FRAME_NS / FAST_FACTOR : FRAME_NS;
            if (paced || now - next > 100000000L) next = now; // sound kept time, or we fell far behind
            else if (next > now) sleep((next - now) / 1000000, (int) ((next - now) % 1000000));

            if (!Core.unsaved()) unsavedFor = 0;
            else if (++unsavedFor > AUTOSAVE_FRAMES) { flush(); unsavedFor = 0; }

            if (++reported == REPORT_FRAMES) {
                now = System.nanoTime();
                Log.i(TAG, String.format(Locale.US, "speed %.1f fps, %.2f ms work per frame", reported * 1e9 / (now - reportStart), work / 1e6 / reported));
                reported = 0; reportStart = now; work = 0;
            }
        }
    }
}
