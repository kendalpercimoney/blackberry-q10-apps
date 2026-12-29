package com.q10.gbc;

import android.content.SharedPreferences;
import android.view.KeyEvent;
import java.util.Locale;

/** Which keyboard key does what. Every action has a main key and may have a backup key. */
final class Keys {
    static final String[] NAMES = { "Up", "Down", "Left", "Right", "A", "B", "Start", "Select", "Fast forward (hold)", "Menu" };
    static final int FAST = 8, MENU = 9, COUNT = 10;
    private static final int[] BITS = { Core.UP, Core.DOWN, Core.LEFT, Core.RIGHT, Core.A, Core.B, Core.START, Core.SELECT };
    private static final int[] DEFAULTS = { KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_D,
        KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_T, KeyEvent.KEYCODE_M };

    static final int MAIN = 0, BACKUP = 1, NONE = KeyEvent.KEYCODE_UNKNOWN;
    private static final String[] STORED = { "key", "backup" };
    /** Added to the scan code of keys that Android has no code for, such as Alt on this phone. */
    private static final int RAW = 0x100000;

    private final SharedPreferences prefs;
    private final int[][] codes = new int[2][COUNT];

    Keys(SharedPreferences p) {
        prefs = p;
        for (int i = 0; i < COUNT; i++) { codes[MAIN][i] = p.getInt(STORED[MAIN] + i, DEFAULTS[i]); codes[BACKUP][i] = p.getInt(STORED[BACKUP] + i, NONE); }
    }
    /** The action for a key code, or -1. */
    int action(int code) {
        if (code != NONE) for (int[] c : codes) for (int i = 0; i < COUNT; i++) if (c[i] == code) return i;
        return -1;
    }
    /** The key code of a press. The phone's key map leaves out the letters, so fall back on the character itself. */
    static int code(KeyEvent e) {
        int code = e.getKeyCode();
        if (code != KeyEvent.KEYCODE_UNKNOWN) return code;
        String s = e.getCharacters();
        int c = s != null && s.length() == 1 ? s.charAt(0) : e.getUnicodeChar(0);
        if (c == 0) c = e.getScanCode();
        if (c >= 128) return RAW + c;
        c = Character.toLowerCase(c);
        if (c >= 'a' && c <= 'z') return KeyEvent.KEYCODE_A + c - 'a';
        if (c >= '0' && c <= '9') return KeyEvent.KEYCODE_0 + c - '0';
        return c == ' ' ? KeyEvent.KEYCODE_SPACE : c == '\n' || c == '\r' ? KeyEvent.KEYCODE_ENTER : c > ' ' ? RAW + c : NONE;
    }
    /** The Game Boy button for an action, or 0 for fast forward and menu. */
    static int button(int action) { return action < BITS.length ? BITS[action] : 0; }

    /**
     * Gives an action a new key. A key that was in use elsewhere trades places with the old one, so no action
     * loses its only key. Returns what to tell the user.
     */
    String set(int slot, int action, int code) {
        int old = codes[slot][action];
        if (old == code) return NAMES[action] + " already uses " + label(code);
        String also = "";
        for (int s = 0; s < 2; s++) for (int i = 0; i < COUNT; i++) if (codes[s][i] == code) {
            if (old == NONE && s == MAIN) {
                if (i == action || codes[BACKUP][i] == NONE) return label(code) + " is the only key for " + NAMES[i];
                codes[MAIN][i] = codes[BACKUP][i]; codes[BACKUP][i] = NONE;
            } else codes[s][i] = old;
            if (i != action) also = ". " + NAMES[i] + " is now " + name(i);
        }
        codes[slot][action] = code;
        store();
        return NAMES[action] + " is now " + name(action) + also;
    }
    void clearBackup(int action) { codes[BACKUP][action] = NONE; store(); }
    void reset() { codes[MAIN] = DEFAULTS.clone(); codes[BACKUP] = new int[COUNT]; store(); }
    private void store() {
        SharedPreferences.Editor e = prefs.edit();
        for (int s = 0; s < 2; s++) for (int i = 0; i < COUNT; i++) e.putInt(STORED[s] + i, codes[s][i]);
        e.apply();
    }

    int get(int slot, int action) { return codes[slot][action]; }
    String name(int action) { return label(codes[MAIN][action]) + (codes[BACKUP][action] == NONE ? "" : " or " + label(codes[BACKUP][action])); }
    static String label(int code) {
        if (code == NONE) return "none";
        if (code >= RAW) {
            int c = code - RAW;
            return c < 128 ? String.valueOf((char) c) : c == 0xF0E9 || c == 0xF0EA ? "Alt" : "Key " + c;
        }
        String s = KeyEvent.keyCodeToString(code).replace("KEYCODE_", "").replace('_', ' ').toLowerCase(Locale.US);
        return s.substring(0, 1).toUpperCase(Locale.US) + s.substring(1);
    }
    String describe() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < COUNT; i++) s.append(NAMES[i]).append(":  ").append(name(i)).append('\n');
        return s.append("\nYou can change these, and add backup keys, in the menu.").toString();
    }
}
