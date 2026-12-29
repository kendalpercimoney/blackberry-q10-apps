package com.q10.gbc;

import android.app.Activity;
import android.content.*;
import android.graphics.Color;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Game list. Start typing to search. */
public class LibraryActivity extends Activity {
    private final List<String> all = new ArrayList<String>(), shown = new ArrayList<String>();
    private ArrayAdapter<String> adapter;
    private EditText search;
    private TextView hint;
    private int scanId;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setBackgroundColor(Color.BLACK);
        search = new EditText(this);
        search.setHint("Type to search games");
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        v.addView(search, new LinearLayout.LayoutParams(-1, -2));
        ListView list = new ListView(this);
        adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, shown) {
            @Override public View getView(int i, View c, ViewGroup p) {
                TextView t = (TextView) super.getView(i, c, p);
                t.setText(Roms.title(getItem(i)));
                return t;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> a, View w, int i, long id) { open(shown.get(i)); }
        });
        v.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        hint = new TextView(this);
        hint.setPadding(16, 8, 16, 8);
        hint.setTextColor(Color.GRAY);
        v.addView(hint);
        setContentView(v);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            public void onTextChanged(CharSequence s, int a, int c, int d) { filter(); }
            public void afterTextChanged(Editable e) {}
        });
        search.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView t, int id, KeyEvent e) {
                if (e != null && (e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() > 0)) return true;
                if (!shown.isEmpty()) open(shown.get(0));
                return true;
            }
        });
        all.add(Roms.BUILTIN);
        filter();
        if (b == null && getIntent().hasExtra("rom")) open(getIntent().getStringExtra("rom"));
    }
    @Override protected void onResume() {
        super.onResume();
        final int id = ++scanId;
        hint.setText("Looking for games\u2026");
        new Thread() { @Override public void run() {
            Roms.dir("roms"); Roms.dir("saves"); Roms.dir("states");
            final List<String> r = Roms.scan();
            runOnUiThread(new Runnable() { public void run() {
                if (id != scanId) return;
                all.clear(); all.addAll(r); all.add(Roms.BUILTIN);
                filter();
                hint.setText(r.isEmpty() ? "Put .gb, .gbc or .zip games in the GBC/roms folder" : r.size() + (r.size() == 1 ? " game" : " games"));
            } });
        } }.start();
    }
    private void filter() {
        String q = search.getText().toString().trim().toLowerCase(Locale.getDefault());
        shown.clear();
        for (String p : all) if (Roms.title(p).toLowerCase(Locale.getDefault()).contains(q)) shown.add(p);
        adapter.notifyDataSetChanged();
    }
    private void open(String path) { startActivity(new Intent(this, GameActivity.class).putExtra("rom", path)); }
}
