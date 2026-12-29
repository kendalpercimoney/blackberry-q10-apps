package com.q10.gbc;

/** The small buttons under the game. */
final class Strip {
    static final int MENU = 0, SAVE = 1, LOAD = 2, SELECT = 3, START = 4, FAST = 5;
    private static final String[] NAMES = { "MENU", "SAVE", "LOAD", "SELECT", "START", "FAST" };
    private static final int[] WIDTHS = { 36, 36, 36, 46, 40, 36 };
    /** Least height. The Q10 has 24 rows left under a game of full width, less one that its hidden bar keeps. */
    static final int HEIGHT = 23;

    /** The button at a place across the screen; there are no gaps, so near misses count. */
    static int at(int x) {
        for (int i = 0; i < WIDTHS.length; i++) { x -= WIDTHS[i] + 2; if (x < 0) return i; }
        return WIDTHS.length - 1;
    }
    /** Draws the buttons between y and the bottom. Bits say which are held down and which are switched on. */
    static void draw(Pixels g, int y, int held, int on) {
        g.fill(0, y, g.width, g.height - y, Pixels.DARK);
        int h = Math.min(30, g.height - y - 4), top = y + (g.height - y - h) / 2, x = 0;
        for (int i = 0; i < NAMES.length; i++) {
            boolean lit = (held >> i & 1) != 0, set = (on >> i & 1) != 0;
            if (lit || set) g.box(x, top, WIDTHS[i], h, lit ? Pixels.LIGHT : Pixels.MID); else g.frame(x, top, WIDTHS[i], h, Pixels.DIM);
            g.text(NAMES[i], x + (WIDTHS[i] - Pixels.measure(NAMES[i], false)) / 2, top + (h - Pixels.CAPS) / 2, lit || set ? Pixels.DARK : Pixels.MID);
            x += WIDTHS[i] + 2;
        }
    }
    private Strip() {}
}
