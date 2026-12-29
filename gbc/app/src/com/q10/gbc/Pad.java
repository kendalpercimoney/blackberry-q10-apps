package com.q10.gbc;

/** The buttons held down. A press always lasts a few frames, however short it was, or a game could miss it. */
final class Pad {
    static final int MIN_FRAMES = 4;
    private int held;                              // guarded by this
    private final int[] left = new int[8];         // frames each button still has to last

    synchronized void set(int now) {
        for (int i = 0; i < 8; i++) if ((now & ~held & 1 << i) != 0) left[i] = MIN_FRAMES;
        held = now;
    }
    /** The buttons for the next frame. */
    synchronized int next() {
        int p = held;
        for (int i = 0; i < 8; i++) if (left[i] > 0) { left[i]--; p |= 1 << i; }
        return p;
    }
}
