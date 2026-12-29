package com.q10.gbc;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.*;
import java.util.*;

/** Game list. Start typing to search. */
public class LibraryActivity extends Activity implements Page.Listener {
    private final List<String> all = new ArrayList<String>(), shown = new ArrayList<String>();
    private ScreenView screen;
    private Page page;
    private String query = "", hint = "";
    private int scanId;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM); // letters come here, not to the phone's typing help
        screen = new ScreenView(this);
        setContentView(screen);
        all.add(Roms.BUILTIN);
        filter();
        if (b == null && getIntent().hasExtra("rom")) open(getIntent().getStringExtra("rom"));
    }
    @Override protected void onResume() {
        super.onResume();
        PhoneBar.show(this); // in case a game was stopped before it could
        final int id = ++scanId;
        new Thread() { @Override public void run() {
            Roms.dir("roms"); Roms.dir("saves"); Roms.dir("states");
            final List<String> r = Roms.scan();
            runOnUiThread(new Runnable() { public void run() {
                if (id != scanId) return;
                r.add(Roms.BUILTIN);
                String h = r.size() == 1 ? "To add games, put .gb, .gbc or .zip files in the GBC/roms folder." : "";
                if (r.equals(all) && h.equals(hint)) return; // keep the place in the list
                all.clear(); all.addAll(r); hint = h;
                filter();
            } });
        } }.start();
    }
    private void filter() {
        String q = query.trim().toLowerCase(Locale.getDefault());
        shown.clear();
        for (String p : all) if (Roms.title(p).toLowerCase(Locale.getDefault()).contains(q)) shown.add(p);
        page = new Page("GBC Player", false, this).search(query).gap(2);
        for (int i = 0; i < shown.size(); i++) page.row(i, Roms.title(shown.get(i)), Roms.kind(shown.get(i)));
        if (shown.isEmpty()) page.gap(8).text("No game with that name.", false);
        else if (hint.length() > 0 && q.isEmpty()) page.gap(10).text(hint, false);
        page.focusFirst();
        screen.setPage(page);
    }
    public void onPick(int id, int option) { if (id >= 0 && id < shown.size()) open(shown.get(id)); }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = Keys.code(e), c = Keys.character(e);
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN || e.getAction() == KeyEvent.ACTION_MULTIPLE;
        if (code == KeyEvent.KEYCODE_BACK && query.length() > 0) { if (!down) { query = ""; filter(); } return true; }
        if (code == KeyEvent.KEYCODE_ENTER) { if (down && e.getRepeatCount() == 0) page.key(Page.OK); return true; }
        if (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN) { if (down) { page.key(code == KeyEvent.KEYCODE_DPAD_UP ? Page.UP : Page.DOWN); screen.refresh(); } return true; }
        if (code == KeyEvent.KEYCODE_DEL) { if (down && query.length() > 0) { query = query.substring(0, query.length() - 1); filter(); } return true; }
        if (c < ' ' || c == 127 || c >= 0xE000 && c < 0xF900) return super.dispatchKeyEvent(e); // not a letter; Alt and such are in the private range
        if (down && query.length() < 60 && !(c == ' ' && query.isEmpty())) { query += (char) c; filter(); }
        return true;
    }
    private void open(String path) { startActivity(new Intent(this, GameActivity.class).putExtra("rom", path)); }
}
