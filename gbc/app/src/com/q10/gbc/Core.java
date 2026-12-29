package com.q10.gbc;

import java.nio.ByteBuffer;

/** Native engine: one global instance. Every call must come from the game thread. */
final class Core {
    static { System.loadLibrary("gbccore"); }
    static final int WIDTH = 160, HEIGHT = 144, FRAME_BYTES = WIDTH * HEIGHT * 2; // RGB 565
    static final int RIGHT = 1, LEFT = 2, UP = 4, DOWN = 8, A = 16, B = 32, SELECT = 64, START = 128;

    static native int load(byte[] rom, int rate);
    /** Runs about one frame. Returns how many sound values it put in audio (left, right, left...). */
    static native int run(int pad, boolean draw, short[] audio);
    /** Copies the picture to a direct buffer if it changed since the last copy. */
    static native boolean copyFrame(ByteBuffer to);

    // now = Unix seconds, so a cartridge clock can catch up with the time the game was closed.
    // Results: 0 done, 1 this game has nothing to save, negative = failed.
    static native int saveSram(String path, int now);
    static native int loadSram(String path, int now);
    static native int saveState(String path, int now);
    static native int loadState(String path, int now);
    /** True if battery memory or the cartridge clock was changed since it was last saved. */
    static native boolean unsaved();
    static native void advanceClock(int seconds);
    static native void reset();
    static native void setPalette(int p);

    static int now() { return (int) (System.currentTimeMillis() / 1000); }
    private Core() {}
}
