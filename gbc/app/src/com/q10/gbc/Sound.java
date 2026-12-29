package com.q10.gbc;

import android.media.*;
import android.util.Log;

/**
 * Plays the game's sound with as little delay as the phone allows. It goes straight to the phone's sound driver,
 * because Android's own route queues about twice as much. If the driver can't be used, Android's route takes over.
 * Only the game thread uses it.
 */
final class Sound {
    static final int RATE = 48000;
    // Frames queued in the driver, 48 to a millisecond. Measured on a Q10: it runs dry near 4200, whatever is asked of it.
    static final int DEPTH = 6400, DEEPEST = 7300, DEEPER = 300;
    static volatile boolean wanted = true;               // the player's choice in the menu
    // Guarded by Emulator.class, and kept from game to game.
    static boolean direct = true;                        // false once the driver has failed
    private static int depth = DEPTH;

    // Native, in jni/sound.c. Core loads the library.
    private static native int open();
    private static native int write(short[] s, int n);
    private static native int queued();
    private static native int breaks();
    private static native void close();

    private final int rate;
    private AudioTrack track;                            // Android's route
    private boolean on;                                  // the driver is open
    private int broken, failures;

    Sound(int rate) { this.rate = rate; }

    /** Queues n values. Returns true if that also kept time, false if the caller must wait for the next frame itself. */
    boolean play(short[] s, int n) {
        if (n <= 0) return false;
        if (direct && wanted && rate == RATE) {
            if (track != null) pause(); // the player just chose this route
            if (on || start()) {
                if (write(s, n) == 0) { deepen(); return false; }
                Log.w(Emulator.TAG, "sound driver stopped");
                pause(); // opened again with the next frame
                if (++failures < 3) return false;
            }
            Log.w(Emulator.TAG, "using Android's sound instead");
            direct = false;
        }
        if (on) pause();
        if (track == null && !startTrack()) return false;
        return track.write(s, 0, n) > 0;
    }
    /** How long the next frame should take: a little more or less than usual keeps the queue at its depth. */
    long pace(long ns) {
        if (!on) return ns;
        int q = queued();
        return q > depth + 100 ? ns * 102 / 100 : q < depth - 100 ? ns * 97 / 100 : ns;
    }
    /** Goes quiet and lets other apps have the driver. The next play() starts it again. */
    void pause() {
        if (on) { close(); on = false; }
        if (track != null) { track.release(); track = null; }
    }
    /** For the log. */
    String describe() { return on ? "direct sound, " + queued() / 48 + " ms queued, " + broken + " breaks" : track != null ? "Android sound" : "no sound"; }

    private boolean start() {
        int r = open();
        if (r != 0) { Log.w(Emulator.TAG, "sound driver not available: " + r); return false; }
        broken = 0;
        return on = true;
    }
    private void deepen() {
        int b = breaks();
        if (b == broken) return;
        broken = b;
        depth = Math.min(DEEPEST, depth + DEEPER);
        Log.i(Emulator.TAG, "sound ran dry, queue now " + depth / 48 + " ms");
    }
    private boolean startTrack() {
        if (failures > 5) return false; // the timer keeps the pace instead
        try {
            int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            AudioTrack a = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT,
                Math.max(min, rate / 60 * 4 * 4), AudioTrack.MODE_STREAM); // about four frames
            if (a.getState() == AudioTrack.STATE_INITIALIZED) { a.play(); track = a; return true; }
            a.release();
        } catch (Exception e) { Log.w(Emulator.TAG, "no sound", e); }
        failures = 6;
        return false;
    }
}
