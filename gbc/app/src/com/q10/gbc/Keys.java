package com.q10.gbc;

import android.content.SharedPreferences;
import android.view.KeyEvent;
import java.util.Locale;

/** Which keyboard key does what. */
final class Keys {
    static final String[] NAMES = { "Up", "Down", "Left", "Right", "A", "B", "Start", "Select", "Fast forward (hold)", "Menu" };
    static final int FAST = 8, MENU = 9, COUNT = 10;
    private static final int[] BITS = { Core.UP, Core.DOWN, Core.LEFT, Core.RIGHT, Core.A, Core.B, Core.START, Core.SELECT };
    private static final int[] DEFAULTS = { KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_D,
        KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_T, KeyEvent.KEYCODE_M };

    private final SharedPreferences prefs;
    private final int[] codes = new int[COUNT];

    Keys(SharedPreferences p) { prefs = p; for (int i = 0; i < COUNT; i++) codes[i] = p.getInt("key" + i, DEFAULTS[i]); }

    /** The action for a key code, or -1. */
    int action(int code) { for (int i = 0; i < COUNT; i++) if (codes[i] == code) return i; return -1; }
    /** The key code of a press. The phone's key map leaves out the letters, so fall back on the character itself. */
    static int code(KeyEvent e) {
        int code = e.getKeyCode();
        if (code != KeyEvent.KEYCODE_UNKNOWN) return code;
        String s = e.getCharacters();
        int c = s != null && s.length() == 1 ? s.charAt(0) : e.getUnicodeChar(0);
        if (c == 0) c = e.getScanCode();
        c = c < 128 ? Character.toLowerCase(c) : 0;
        if (c >= 'a' && c <= 'z') return KeyEvent.KEYCODE_A + c - 'a';
        if (c >= '0' && c <= '9') return KeyEvent.KEYCODE_0 + c - '0';
        return c == ' ' ? KeyEvent.KEYCODE_SPACE : c == '\n' || c == '\r' ? KeyEvent.KEYCODE_ENTER : KeyEvent.KEYCODE_UNKNOWN;
    }
    /** The Game Boy button for an action, or 0 for fast forward and menu. */
    static int button(int action) { return action < BITS.length ? BITS[action] : 0; }

    void set(int[] chosen) {
        SharedPreferences.Editor e = prefs.edit();
        for (int i = 0; i < COUNT; i++) { codes[i] = chosen[i]; e.putInt("key" + i, chosen[i]); }
        e.apply();
    }
    void reset() { set(DEFAULTS); }

    String name(int action) { return label(codes[action]); }
    static String label(int code) {
        String s = KeyEvent.keyCodeToString(code).replace("KEYCODE_", "").replace('_', ' ').toLowerCase(Locale.US);
        return s.substring(0, 1).toUpperCase(Locale.US) + s.substring(1);
    }
    String describe() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < COUNT; i++) s.append(NAMES[i]).append(":  ").append(name(i)).append('\n');
        return s.append("\nYou can change these in the menu.").toString();
    }
}
