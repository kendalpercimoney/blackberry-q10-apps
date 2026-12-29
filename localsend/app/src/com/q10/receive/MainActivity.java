package com.q10.receive;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.format.DateUtils;
import android.view.*;
import android.webkit.MimeTypeMap;
import android.widget.*;
import java.io.File;
import java.util.Locale;

/** Status, the question before a transfer, progress, and what has arrived. */
public class MainActivity extends Activity implements Hub.Listener {
    private static final int GREY = 0xFFAAAAAA, TEAL = 0xFF26A69A;
    private Hub hub;
    private TextView name, status, line;
    private ProgressBar bar;
    private Button stop, always, power;
    private BaseAdapter list;
    private AlertDialog question;
    private Server.Request asked;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        hub = Hub.get(this);
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL); v.setBackgroundColor(Color.BLACK); v.setPadding(20, 14, 20, 0);
        name = text(26, Color.WHITE); status = text(16, TEAL); line = text(15, GREY);
        name.setOnClickListener(new View.OnClickListener() { public void onClick(View w) { rename(); } });
        v.addView(name); v.addView(status); v.addView(line);
        LinearLayout moving = new LinearLayout(this);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal); bar.setMax(1000);
        stop = button("Stop", new View.OnClickListener() { public void onClick(View w) { cancel(); } });
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, -2, 1); wide.gravity = Gravity.CENTER_VERTICAL;
        moving.addView(bar, wide); moving.addView(stop);
        v.addView(moving);
        ListView l = new ListView(this);
        list = new Received(); l.setAdapter(list);
        TextView empty = text(16, GREY);
        empty.setText("Open LocalSend on your computer or phone, on the same Wi-Fi, and choose this phone.\n\nFiles are saved in Downloads. Game Boy games go to GBC Player.\n\nTransfers aren't encrypted, so use a Wi-Fi you trust.");
        empty.setPadding(0, 24, 0, 0);
        l.setEmptyView(empty);
        l.setOnItemClickListener(new AdapterView.OnItemClickListener() { public void onItemClick(AdapterView<?> a, View w, int i, long id) { open(hub.history.get(i)); } });
        FrameLayout middle = new FrameLayout(this); middle.addView(l); middle.addView(empty);
        v.addView(middle, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout row = new LinearLayout(this);
        always = button("", new View.OnClickListener() { public void onClick(View w) { toggleAlways(); } });
        power = button("", new View.OnClickListener() { public void onClick(View w) { power(!hub.running); } });
        row.addView(always, new LinearLayout.LayoutParams(0, -2, 1)); row.addView(power, new LinearLayout.LayoutParams(0, -2, 1));
        v.addView(row);
        setContentView(v);
        power(true);
    }
    private TextView text(int size, int color) { TextView t = new TextView(this); t.setTextSize(size); t.setTextColor(color); return t; }
    private Button button(String s, View.OnClickListener l) { Button b = new Button(this); b.setText(s); b.setOnClickListener(l); return b; }
    private void power(boolean on) {
        Intent i = new Intent(this, ReceiveService.class);
        if (on) startService(i); else stopService(i);
    }
    @Override protected void onResume() {
        super.onResume();
        hub.screen = this;
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(2);
        changed();
    }
    @Override protected void onPause() { hub.screen = null; super.onPause(); }
    @Override protected void onDestroy() { if (question != null) question.dismiss(); super.onDestroy(); }

    public void changed() {
        name.setText(hub.name());
        boolean ready = hub.running && hub.address != null && hub.problem == null;
        status.setText(!hub.running ? "Off" : hub.problem != null ? hub.problem : hub.address == null ? "Not connected to Wi-Fi" : "Ready to receive  \u00b7  " + hub.address);
        status.setTextColor(ready ? TEAL : 0xFFFF8A65);
        Session s = hub.active;
        bar.setVisibility(s == null ? View.GONE : View.VISIBLE); stop.setVisibility(bar.getVisibility());
        if (s != null) {
            long all = s.size(), got = s.received();
            bar.setProgress(all == 0 ? 0 : (int) (got * 1000 / all));
            line.setText("From " + s.sender + ": " + s.count(Session.DONE) + " of " + ReceiveService.files(s.items.size()) + ", " + Files.size(got) + " of " + Files.size(all));
        } else line.setText(hub.last == null ? "" : hub.last);
        line.setVisibility(line.getText().length() == 0 ? View.GONE : View.VISIBLE);
        always.setText(hub.always() ? "Accept: always" : "Accept: ask first");
        power.setText(hub.running ? "Turn off" : "Turn on");
        list.notifyDataSetChanged();
        question();
        while (!hub.messages.isEmpty()) message(hub.messages.removeFirst());
    }
    private void question() {
        final Server.Request r = hub.asking;
        if (r == asked) return;
        asked = r;
        if (question != null) { question.dismiss(); question = null; }
        if (r == null) return;
        question = new AlertDialog.Builder(this).setTitle(r.session.sender + " wants to send").setMessage(ReceiveService.describe(r.session)).setCancelable(false)
            .setPositiveButton("Accept", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int i) { reply(r, true); } })
            .setNegativeButton("Decline", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int i) { reply(r, false); } }).show();
    }
    private void reply(Server.Request r, boolean yes) { if (hub.asking == r) hub.asking = null; asked = null; question = null; r.answer(yes); }
    private void message(final String[] m) {
        new AlertDialog.Builder(this).setTitle("Message from " + m[0]).setMessage(m[1]).setNegativeButton("Close", null)
            .setPositiveButton("Copy", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int i) {
                ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("LocalSend", m[1])); toast("Copied"); } }).show();
    }
    private void cancel() { startService(new Intent(this, ReceiveService.class).setAction("cancel")); }
    private void toggleAlways() {
        if (hub.always()) { setAlways(false); return; }
        new AlertDialog.Builder(this).setTitle("Always accept?").setMessage("Anyone on your Wi-Fi could then put files on this phone without asking.")
            .setPositiveButton("Always accept", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int i) { setAlways(true); } }).setNegativeButton("Cancel", null).show();
    }
    private void setAlways(boolean on) { hub.prefs.edit().putBoolean("always", on).apply(); changed(); }
    private void rename() {
        final EditText e = new EditText(this);
        e.setSingleLine(true); e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); e.setText(hub.name()); e.selectAll();
        new AlertDialog.Builder(this).setTitle("Name shown to others").setView(e).setNegativeButton("Cancel", null)
            .setPositiveButton("Save", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int i) {
                String n = e.getText().toString().trim();
                if (!n.isEmpty()) hub.prefs.edit().putString("name", n.length() > 40 ? n.substring(0, 40) : n).apply();
                changed(); } }).show();
    }
    private void open(Hub.Entry x) {
        File f = new File(x.path);
        if (!f.exists()) { toast("This file was moved or deleted"); return; }
        int dot = x.path.lastIndexOf('.');
        String type = dot < 0 ? null : MimeTypeMap.getSingleton().getMimeTypeFromExtension(x.path.substring(dot + 1).toLowerCase(Locale.US));
        if (Files.isGame(x.path)) { toast("Open GBC Player to play this"); return; }
        try { startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.fromFile(f), type == null ? "*/*" : type)); }
        catch (ActivityNotFoundException e) { toast("No app here opens this. It's in " + f.getParentFile().getName()); }
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private final class Received extends BaseAdapter {
        public int getCount() { return hub.history.size(); }
        public Object getItem(int i) { return hub.history.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View old, ViewGroup p) {
            View v = old != null ? old : getLayoutInflater().inflate(android.R.layout.simple_list_item_2, p, false);
            Hub.Entry e = hub.history.get(i);
            ((TextView) v.findViewById(android.R.id.text1)).setText(new File(e.path).getName());
            ((TextView) v.findViewById(android.R.id.text2)).setText(Files.size(e.size) + "  \u00b7  " + e.from + "  \u00b7  " + DateUtils.getRelativeTimeSpanString(e.when));
            return v;
        }
    }
}
