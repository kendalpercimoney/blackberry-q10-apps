package com.q10.gbc;

import java.text.Normalizer;

/**
 * A small picture made of big pixels, with four colours and one font. The Q10's screen is 720 pixels wide, so 240 of
 * these pixels fill it exactly, three by three, and stay perfectly sharp.
 */
final class Pixels {
    static final int WIDTH = 240;
    static final int DARK = 0xFF081820, DIM = 0xFF346856, MID = 0xFF88C070, LIGHT = 0xFFE0F8D0;
    /** Height of capital letters. */
    static final int CAPS = 7;
    static final char TICK = '\u2713', DOWN = '\u25be', CROSS = '\u00d7', NEXT = '\u203a';

    final int width = WIDTH, height;
    final int[] data;
    private int top, bottom; // drawing is limited to these rows

    Pixels(int h) { height = h; data = new int[width * h]; bottom = h; }

    void limit(int y0, int y1) { top = Math.max(0, y0); bottom = Math.min(height, y1); }
    void noLimit() { limit(0, height); }
    void fill(int x, int y, int w, int h, int colour) {
        int x1 = Math.min(width, x + w), y1 = Math.min(bottom, y + h); x = Math.max(0, x);
        for (int j = Math.max(top, y); j < y1; j++) for (int i = x; i < x1; i++) data[j * width + i] = colour;
    }
    /** An outline one pixel wide, with the corner pixels left out so it looks rounded. */
    void frame(int x, int y, int w, int h, int colour) {
        fill(x + 1, y, w - 2, 1, colour); fill(x + 1, y + h - 1, w - 2, 1, colour);
        fill(x, y + 1, 1, h - 2, colour); fill(x + w - 1, y + 1, 1, h - 2, colour);
    }
    void box(int x, int y, int w, int h, int colour) { fill(x + 1, y, w - 2, h, colour); fill(x, y + 1, w, h - 2, colour); }
    /** Darkens everything drawn so far with a checkerboard, as old games did. */
    void dim() { for (int y = 0; y < height; y++) for (int x = y & 1; x < width; x += 2) data[y * width + x] = DARK; }

    /** Draws text with the top of its capitals at y. Returns where the next letter would go. */
    int text(String s, int x, int y, int colour) { return text(s, x, y, colour, false); }
    int text(String s, int x, int y, int colour, boolean bold) {
        for (int i = 0; i < s.length(); i++) {
            int wide = bold ? WIDE.indexOf(s.charAt(i)) : -1; boolean twice = bold && wide < 0;
            int[] g = wide < 0 ? glyph(s.charAt(i)) : WIDES[wide];
            for (int c = 0; c < g.length; c++) for (int r = 0; r < 12; r++) if ((g[c] >> r & 1) != 0) fill(x + c, y + r - 3, twice ? 2 : 1, 1, colour);
            x += g.length + (twice ? 2 : 1);
        }
        return x;
    }
    static int measure(String s, boolean bold) {
        int w = 0;
        for (int i = 0; i < s.length(); i++) {
            int wide = bold ? WIDE.indexOf(s.charAt(i)) : -1;
            w += wide >= 0 ? WIDES[wide].length + 1 : glyph(s.charAt(i)).length + (bold ? 2 : 1);
        }
        return Math.max(0, w - 1);
    }
    /** Shortens text with dots so it fits. */
    static String fit(String s, int w, boolean bold) {
        if (measure(s, bold) <= w) return s;
        int n = s.length();
        while (n > 0 && measure(s.substring(0, n).trim() + "\u2026", bold) > w) n--;
        return s.substring(0, n).trim() + "\u2026";
    }

    // ---- font: each letter is a list of columns, lowest bit at the top; 7 rows for capitals and 2 for tails ----
    private static final String[] ASCII = ("0,0,0|5F|3,0,3|14,7F,14,7F,14|24,2A,7F,2A,12|23,13,8,64,62|36,49,55,22,50|3|1C,22,41|41,22,1C|2A,1C,7F,1C,2A|8,8,3E,8,8|"
        + "100,C0|8,8,8,8|60,60|60,18,C,3|3E,41,41,41,3E|0,42,7F,40,0|62,51,49,49,46|22,41,49,49,36|18,14,12,7F,10|27,45,45,45,39|3C,4A,49,49,30|1,71,9,5,3|36,49,49,49,36|6,49,49,29,1E|"
        + "36,36|100,F6|8,14,22,41|14,14,14,14|41,22,14,8|2,1,51,9,6|3E,41,5D,55,1E|"
        + "7E,9,9,9,7E|7F,49,49,49,36|3E,41,41,41,22|7F,41,41,41,3E|7F,49,49,49,41|7F,9,9,9,1|3E,41,49,49,7A|7F,8,8,8,7F|41,7F,41|20,40,40,40,3F|7F,8,14,22,41|7F,40,40,40,40|"
        + "7F,2,C,2,7F|7F,4,8,10,7F|3E,41,41,41,3E|7F,9,9,9,6|3E,41,51,21,5E|7F,9,19,29,46|26,49,49,49,32|1,1,7F,1,1|3F,40,40,40,3F|1F,20,40,20,1F|3F,40,38,40,3F|63,14,8,14,63|7,8,70,8,7|61,51,49,45,43|"
        + "7F,41,41|3,C,18,60|41,41,7F|4,2,1,2,4|40,40,40,40,40|1,2|"
        + "20,54,54,54,78|7F,44,44,44,38|38,44,44,44,28|38,44,44,44,7F|38,54,54,54,18|4,7E,5,5|38,144,144,144,FC|7F,4,4,4,78|7D|100,FD|7F,10,28,44|3F,40|"
        + "7C,4,78,4,78|7C,4,4,4,78|38,44,44,44,38|1FC,44,44,44,38|38,44,44,44,1FC|7C,8,4,4|48,54,54,54,24|4,3F,44,44|3C,40,40,40,7C|1C,20,40,20,1C|3C,40,38,40,3C|44,28,10,28,44|3C,140,140,140,FC|44,64,54,4C,44|"
        + "8,36,41|7F|41,36,8|8,4,8,10,8").split("\\|");
    private static final String OTHER = "\u2713\u25be\u00d7\u203a\u2026\u00b5\u00df\u00b7\u00b0\u00f8\u00d8\u00e6\u00a9";
    private static final String[] OTHERS = { "10,20,40,20,10,8,4", "4,C,1C,C,4", "41,63,36,1C,36,63,41", "41,63,36,1C,8", "40,0,40,0,40", "1FC,40,40,40,3C", "7E,1,49,4E,30", "8", "2,5,2",
        "38,64,54,4C,38", "3E,61,5D,43,3E", "20,54,54,38,54,54,18", "3E,41,5D,55,41,3E" };
    /** Bold is every letter drawn twice, side by side. These would fill up, so they have their own bold shape. */
    private static final String WIDE = "mwMW";
    private static final int[][] WIDES = { columns("7C,7C,4,7C,78,4,7C,78"), columns("3C,7C,40,78,78,40,7C,3C"), columns("7F,7F,E,1C,E,7F,7F"), columns("3F,7F,60,38,60,7F,3F") };
    /** Accents, two rows high. They sit just above the letter. */
    private static final String MARKS = "\u0300\u0301\u0302\u0303\u0308\u030a\u030c\u0304";
    private static final int[][] ACCENTS = { { 1, 2 }, { 2, 1 }, { 2, 1, 2 }, { 2, 1, 2, 1 }, { 1, 0, 1 }, { 3, 3 }, { 1, 2, 1 }, { 1, 1, 1 } };
    private static final int[][] CACHE = new int[0x250][];

    /** Columns with three empty rows added on top, where accents go. */
    private static synchronized int[] glyph(char c) {
        if (c < CACHE.length && CACHE[c] != null) return CACHE[c];
        int[] g = make(c);
        if (c < CACHE.length) CACHE[c] = g;
        return g;
    }
    private static int[] make(char c) {
        if (c == '\u2019' || c == '\u2018') c = '\''; else if (c == '\u201c' || c == '\u201d') c = '"'; else if (c == '\u2013' || c == '\u2014') c = '-'; else if (c == '\u03bc') c = '\u00b5'; else if (c == '\u00a0') c = ' ';
        int o = OTHER.indexOf(c);
        if (c >= ' ' && c <= '~') return columns(ASCII[c - ' ']);
        if (o >= 0) return columns(OTHERS[o]);
        String d = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
        if (d.length() < 2 || d.charAt(0) <= ' ' || d.charAt(0) > '~') return new int[] { 0x3F8, 0x208, 0x208, 0x3F8 }; // a letter this font does not have
        char base = d.charAt(0); int m = MARKS.indexOf(d.charAt(1));
        int[] g = columns(base == 'i' ? "7C" : ASCII[base - ' ']);
        if (m < 0) return g;
        int[] a = ACCENTS[m], r = new int[Math.max(g.length, a.length)];
        int up = Character.isUpperCase(base) ? 0 : 2, gx = (r.length - g.length) / 2, ax = (r.length - a.length + 1) / 2;
        for (int i = 0; i < g.length; i++) r[gx + i] = g[i];
        for (int i = 0; i < a.length; i++) r[ax + i] |= a[i] << up;
        return r;
    }
    private static int[] columns(String s) {
        String[] p = s.split(","); int[] r = new int[p.length];
        for (int i = 0; i < r.length; i++) r[i] = Integer.parseInt(p[i], 16) << 3;
        return r;
    }
}
