package com.q10.gbc;

import java.util.*;

/**
 * One screen of the app: a header, then rows, buttons and drop-down lists. Works by touch and by keys, and knows
 * nothing of Android, so tests can use it directly. All sizes are in the big pixels of {@link Pixels}.
 */
final class Page {
    /** Something was chosen. The option is the place in the drop-down list, or -1 if it has none. */
    interface Listener { void onPick(int id, int option); }
    static final int UP = 0, DOWN = 1, LEFT = 2, RIGHT = 3, OK = 4;
    static final int BACK = -1; // id of the cross in the header

    private static final int MARGIN = 10, HEADER = 31, SEARCH = 30, OPTION = 25, PAD = 8;
    private static final int TEXT = 0, BUTTON = 1, CHOICE = 2, ROW = 3, KEY = 4;
    private static final class Item {
        int id, kind, x, y, w, h, chosen = -1; String text, value; String[] options; boolean bold;
        boolean active() { return kind != TEXT; }
    }
    private final String title;
    private final Listener listener;
    private final boolean closes;
    private final List<Item> items = new ArrayList<Item>();
    private String query;           // null: no search field
    private int bottom, focus = -1, scroll, height = 240;
    private boolean showFocus;
    private Item open; private int option, listX, listY, listW; // the open drop-down list
    private float downY, lastY, speed; private int downX, downScroll; private long lastTime; private boolean dragging, pressed, onCross;

    Page(String title, boolean closes, Listener l) { this.title = title; this.closes = closes; listener = l; }

    // ---- building ----
    private Item add(int kind, int id, String text, int x, int w, int h) {
        Item i = new Item(); i.kind = kind; i.id = id; i.text = text; i.x = x; i.y = bottom; i.w = w; i.h = h;
        items.add(i);
        return i;
    }
    Page gap(int h) { bottom += h; return this; }
    /** Buttons side by side. Those with options open a drop-down list. */
    Page buttons(Object... idTextOptions) {
        int n = idTextOptions.length / 3, w = (Pixels.WIDTH - 2 * MARGIN - 6 * (n - 1)) / n;
        for (int i = 0; i < n; i++) add(BUTTON, (Integer) idTextOptions[3 * i], (String) idTextOptions[3 * i + 1], MARGIN + i * (w + 6), w, 26).options = (String[]) idTextOptions[3 * i + 2];
        bottom += 26;
        return this;
    }
    Page choice(int id, String text, String[] options, int chosen) {
        Item i = add(CHOICE, id, text, 0, Pixels.WIDTH, 28); i.options = options; i.chosen = chosen; bottom += 28;
        return this;
    }
    Page row(int id, String text, String value) { add(ROW, id, text, 0, Pixels.WIDTH, 28).value = value; bottom += 28; return this; }
    /** A name with its main and backup key. */
    Page keys(String text, int mainId, String main, int backupId, String backup) {
        add(TEXT, 0, text, MARGIN, 90, 26);
        add(KEY, mainId, main, 112, 56, 26); add(KEY, backupId, backup, 174, 56, 26);
        bottom += 26;
        return this;
    }
    Page columns(String a, String b, String c) {
        add(TEXT, 0, a, MARGIN, 90, 18).value = ""; add(TEXT, 0, b, 112, 56, 18).value = ""; add(TEXT, 0, c, 174, 56, 18).value = ""; bottom += 18;
        return this;
    }
    Page pair(String a, String b) { add(TEXT, 0, a, MARGIN, 120, 14).value = ""; add(TEXT, 0, b, 130, 100, 14); bottom += 14; return this; }
    /** Text over as many lines as it needs. */
    Page text(String s, boolean bold) {
        String line = "";
        for (String word : s.split(" ")) {
            String more = line.isEmpty() ? word : line + " " + word;
            if (Pixels.measure(more, bold) > Pixels.WIDTH - 2 * MARGIN) { line(line, bold); line = word; } else line = more;
        }
        line(line, bold);
        return this;
    }
    private void line(String s, boolean bold) { add(TEXT, 0, s, MARGIN, Pixels.WIDTH, 14).bold = bold; bottom += 14; }

    // ---- search and position ----
    Page search(String q) { query = q; showFocus = true; focus = -1; return this; }
    private int head() { return HEADER + (query == null ? 0 : SEARCH); }
    private int maxScroll() { return Math.max(0, bottom + 8 - (height - head())); }
    int scroll() { return scroll; }
    Page scrollTo(int y) { scroll = y; return this; }
    void setHeight(int h) { height = h; scroll = Math.min(scroll, maxScroll()); }
    /** Marks the first thing that can be chosen, for Enter. */
    Page focusFirst() { for (int i = 0; i < items.size(); i++) if (items.get(i).active()) { focus = i; showFocus = true; break; } return this; }
    /** Opens the drop-down list of an item, as if it was tapped. */
    Page openList(int id) { for (Item i : items) if (i.id == id && i.options != null) { focus = items.indexOf(i); drop(i); } return this; }
    boolean listOpen() { return open != null; }

    // ---- keys ----
    void key(int k) {
        if (open != null) {
            if (k == UP) option = (option + open.options.length - 1) % open.options.length;
            else if (k == DOWN) option = (option + 1) % open.options.length;
            else if (k == OK) choose(open, option);
            return;
        }
        if (k == OK) { if (focus >= 0 && showFocus) activate(items.get(focus)); else focusFirst(); return; }
        if (focus < 0 || !showFocus) { focusFirst(); return; }
        Item from = items.get(focus); int best = -1, cost = Integer.MAX_VALUE;
        for (int i = 0; i < items.size(); i++) {
            Item t = items.get(i);
            if (!t.active() || i == focus) continue;
            int dx = t.x - from.x, dy = t.y - from.y;
            boolean ok = k == UP ? dy < 0 : k == DOWN ? dy > 0 : dy == 0 && (k == LEFT ? dx < 0 : dx > 0);
            int c = Math.abs(dy) * 1000 + Math.abs(dx);
            if (ok && c < cost) { best = i; cost = c; }
        }
        if (best < 0) return;
        focus = best; Item t = items.get(best); int room = height - head();
        if (t.y < scroll + 4) scroll = Math.max(0, t.y - 20);
        if (t.y + t.h > scroll + room - 4) scroll = Math.min(maxScroll(), t.y + t.h - room + 20);
        speed = 0;
    }
    /** Back key: closes the list if one is open, else leaves the page. */
    void back() { if (open != null) open = null; else listener.onPick(BACK, -1); }

    // ---- touch ----
    void down(int x, int y, long now) {
        pressed = true; dragging = false; downX = x; downY = lastY = y; downScroll = scroll; lastTime = now; speed = 0; onCross = false;
        if (open != null) { int o = optionAt(x, y); if (o >= 0) option = o; return; }
        if (y < HEADER) { onCross = closes && x >= Pixels.WIDTH - 40; return; }
        int i = itemAt(x, y);
        if (i >= 0) { focus = i; showFocus = true; }
    }
    void move(int x, int y, long now) {
        if (!pressed) return;
        if (open != null) { int o = optionAt(x, y); if (o >= 0) option = o; return; }
        if (!dragging && Math.abs(y - downY) > 5) { dragging = true; onCross = false; if (query == null) showFocus = false; }
        if (!dragging) return;
        scroll = clamp(downScroll + (int) (downY - y));
        if (now > lastTime) { speed = 0.6f * (lastY - y) / (now - lastTime) + 0.4f * speed; lastY = y; lastTime = now; }
    }
    void up(int x, int y, long now) {
        if (!pressed) return;
        pressed = false;
        if (open != null) { int o = optionAt(x, y); if (o >= 0) choose(open, o); else open = null; return; }
        if (dragging) { if (now - lastTime > 80) speed = 0; return; }
        if (onCross) { onCross = false; if (y < HEADER + 6) listener.onPick(BACK, -1); return; }
        int i = itemAt(x, y);
        if (query == null) showFocus = false;
        if (i >= 0 && i == focus && Math.abs(x - downX) < 12) activate(items.get(i));
    }
    void cancel() { pressed = dragging = onCross = false; speed = 0; if (query == null) showFocus = false; }
    /** Carries on scrolling after the finger has gone. Returns whether there is more to come. */
    boolean glide(int ms) {
        if (pressed || Math.abs(speed) < 0.02f) { speed = 0; return false; }
        int s = clamp(scroll + Math.round(speed * ms));
        speed = s == scroll && Math.abs(speed) * ms >= 1 ? 0 : speed * 0.94f;
        scroll = s;
        return speed != 0;
    }
    private int clamp(int s) { return Math.max(0, Math.min(maxScroll(), s)); }
    private int itemAt(int x, int y) {
        if (y < head()) return -1;
        y += scroll - head();
        for (int i = 0; i < items.size(); i++) { Item t = items.get(i); if (t.active() && x >= t.x - 3 && x < t.x + t.w + 3 && y >= t.y && y < t.y + t.h) return i; }
        return -1;
    }
    private int optionAt(int x, int y) { return x >= listX && x < listX + listW && y > listY && y < listY + open.options.length * OPTION + 1 ? (y - listY - 1) / OPTION : -1; }
    private void activate(Item i) { if (i.options != null) drop(i); else listener.onPick(i.id, -1); }
    private void choose(Item i, int o) { open = null; if (i.kind == CHOICE) i.chosen = o; listener.onPick(i.id, o); }

    private static int fieldWidth(Item i) { int w = 0; for (String s : i.options) w = Math.max(w, Pixels.measure(s, false)); return w + 2 * PAD + 12; }
    private void drop(Item i) {
        open = i; option = Math.max(0, i.chosen);
        int right = i.kind == CHOICE ? Pixels.WIDTH - MARGIN : i.x + i.w, tall = i.options.length * OPTION + 2;
        listW = Math.max(i.kind == BUTTON ? i.w : 0, fieldWidth(i));
        listX = Math.max(MARGIN, i.kind == BUTTON && i.x + listW <= Pixels.WIDTH - MARGIN ? i.x : right - listW);
        int y = head() + i.y - scroll + i.h;
        listY = y + tall + 3 <= height ? y : Math.max(2, Math.min(height - tall - 3, y - i.h - tall));
    }

    // ---- drawing ----
    void draw(Pixels g) {
        g.noLimit(); g.fill(0, 0, g.width, g.height, Pixels.DARK);
        g.limit(head(), g.height);
        for (int n = 0; n < items.size(); n++) { Item i = items.get(n); int y = head() + i.y - scroll; if (y < g.height && y + i.h > head()) draw(g, i, y, n == focus && showFocus); }
        if (maxScroll() > 0) {
            int room = g.height - head() - 4, len = Math.max(12, room * room / (room + maxScroll()));
            g.fill(g.width - 4, head() + 2 + (room - len) * scroll / maxScroll(), 2, len, Pixels.DIM);
        }
        g.noLimit();
        g.fill(0, HEADER - 2, g.width, 1, Pixels.DIM);
        g.text(Pixels.fit(title, g.width - 2 * MARGIN - (closes ? 24 : 0), true), MARGIN, 11, Pixels.LIGHT, true);
        if (closes) {
            if (onCross) g.box(g.width - 28, 5, 20, 19, Pixels.LIGHT);
            g.text("" + Pixels.CROSS, g.width - MARGIN - 11, 11, onCross ? Pixels.DARK : Pixels.MID);
        }
        if (query != null) {
            g.frame(MARGIN, HEADER + 3, g.width - 2 * MARGIN, 22, Pixels.DIM);
            int x = MARGIN + PAD, y = HEADER + 11;
            if (query.isEmpty()) { g.fill(x, y - 1, 1, 9, Pixels.MID); g.text("Type to search", x + 4, y, Pixels.MID); }
            else {
                String q = query; while (Pixels.measure(q, false) > g.width - 2 * MARGIN - 2 * PAD - 8) q = q.substring(1);
                x = g.text(q, x, y, Pixels.LIGHT); g.fill(x + 1, y - 1, 5, 9, Pixels.MID);
            }
        }
        if (open != null) drawList(g);
    }
    private static int middle(int y, int h) { return y + (h - Pixels.CAPS) / 2; }
    private static void centre(Pixels g, String s, int x, int w, int y, int colour, boolean bold) { s = Pixels.fit(s, w - 6, bold); g.text(s, x + (w - Pixels.measure(s, bold)) / 2, y, colour, bold); }
    private void draw(Pixels g, Item i, int y, boolean on) {
        int ty = middle(y, i.h), text = on ? Pixels.DARK : Pixels.LIGHT;
        switch (i.kind) {
            case TEXT: g.text(i.text, i.x, ty, i.value != null ? Pixels.MID : Pixels.LIGHT, i.bold); break;
            case BUTTON:
                if (on) g.box(i.x, y, i.w, i.h, Pixels.LIGHT); else g.box(i.x, y, i.w, i.h, Pixels.DIM);
                if (i.options == null) centre(g, i.text, i.x, i.w, ty, text, true);
                else { g.text(i.text, i.x + PAD + 2, ty, text, true); g.text("" + Pixels.DOWN, i.x + i.w - PAD - 6, ty, text); }
                break;
            case CHOICE: {
                int w = fieldWidth(i), x = Pixels.WIDTH - MARGIN - w;
                g.text(i.text, MARGIN, ty, Pixels.LIGHT);
                if (on) g.box(x, y + 3, w, i.h - 6, Pixels.LIGHT); else g.frame(x, y + 3, w, i.h - 6, Pixels.DIM);
                g.text(i.options[i.chosen], x + PAD, ty, on ? Pixels.DARK : Pixels.MID);
                g.text("" + Pixels.DOWN, x + w - PAD - 5, ty, on ? Pixels.DARK : Pixels.MID);
                break;
            }
            case ROW: {
                if (on) g.box(4, y + 1, Pixels.WIDTH - 10, i.h - 2, Pixels.LIGHT);
                int w = Pixels.measure(i.value, false);
                g.text(Pixels.fit(i.text, Pixels.WIDTH - 2 * MARGIN - w - 8, false), MARGIN, ty, text);
                g.text(i.value, Pixels.WIDTH - MARGIN - w, ty, on ? Pixels.DARK : Pixels.MID);
                break;
            }
            case KEY:
                if (on) g.box(i.x, y + 2, i.w, i.h - 4, Pixels.LIGHT); else g.frame(i.x, y + 2, i.w, i.h - 4, Pixels.DIM);
                centre(g, i.text, i.x, i.w, ty, on ? Pixels.DARK : i.text.equals("-") ? Pixels.DIM : Pixels.LIGHT, false);
                break;
        }
    }
    private void drawList(Pixels g) {
        g.dim();
        int tall = open.options.length * OPTION + 2;
        g.fill(listX + 3, listY + 3, listW, tall, 0xFF000000);
        g.fill(listX, listY, listW, tall, Pixels.DARK);
        g.fill(listX, listY, listW, 1, Pixels.LIGHT); g.fill(listX, listY + tall - 1, listW, 1, Pixels.LIGHT);
        g.fill(listX, listY, 1, tall, Pixels.LIGHT); g.fill(listX + listW - 1, listY, 1, tall, Pixels.LIGHT);
        for (int i = 0; i < open.options.length; i++) {
            int y = listY + 1 + i * OPTION; boolean on = i == option;
            if (on) g.fill(listX + 1, y, listW - 2, OPTION, Pixels.LIGHT);
            g.text(open.options[i], listX + PAD, middle(y, OPTION), on ? Pixels.DARK : Pixels.LIGHT);
            if (i == open.chosen) g.text("" + Pixels.TICK, listX + listW - PAD - 7, middle(y, OPTION), on ? Pixels.DARK : Pixels.MID);
        }
    }
}
