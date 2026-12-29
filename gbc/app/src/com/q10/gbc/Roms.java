package com.q10.gbc;

import android.content.Context;
import android.os.Environment;
import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Finds and reads game files. */
final class Roms {
    static final String BUILTIN = "asset:ucity.gbc";
    static final int MAX = 16 << 20;

    static boolean isRom(String n) {
        n = n.toLowerCase(Locale.US);
        return n.endsWith(".gb") || n.endsWith(".gbc") || n.endsWith(".sgb");
    }
    static File home() { return new File(Environment.getExternalStorageDirectory(), "GBC"); }
    static File dir(String n) { File d = new File(home(), n); d.mkdirs(); return d; }

    static String title(String path) {
        if (path.equals(BUILTIN)) return "\u00b5City";
        String n = new File(path).getName();
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }
    /** Which console a game is for, as its file name says. */
    static String kind(String path) {
        String n = path.toLowerCase(Locale.US);
        return n.endsWith(".gbc") ? "GBC" : n.endsWith(".zip") ? "ZIP" : "GB";
    }
    /** Name used for save files; matches the game's file name so saves can be swapped with other emulators. */
    static String saveName(String path) { return path.equals(BUILTIN) ? "ucity" : title(path); }

    static List<String> scan() {
        Map<String, String> found = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
        Set<String> seen = new HashSet<String>();
        File sd = Environment.getExternalStorageDirectory();
        String[] roots = { sd.getPath(), sd.getPath() + "/external_sd", "/storage/sdcard1", "/mnt/extSdCard",
            "/storage/removable/sdcard", "/mnt/sdcard/external_sd" };
        for (String r : roots) walk(new File(r), 0, seen, found);
        return new ArrayList<String>(found.values());
    }
    private static void walk(File d, int depth, Set<String> seen, Map<String, String> out) {
        String real;
        try { real = d.getCanonicalPath(); } catch (IOException e) { return; }
        if (!seen.add(real)) return;
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            String n = f.getName();
            if (n.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (depth < 5 && !(depth == 0 && n.equals("Android"))) walk(f, depth + 1, seen, out);
            } else if (isRom(n) || (n.toLowerCase(Locale.US).endsWith(".zip") && zipHasRom(f))) {
                try { if (seen.add(f.getCanonicalPath())) out.put(title(f.getPath()) + "\0" + f.getPath(), f.getPath()); }
                catch (IOException ignored) {}
            }
        }
    }
    private static boolean zipHasRom(File f) {
        if (f.length() > MAX) return false;
        try {
            ZipFile z = new ZipFile(f);
            try {
                for (Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements();) if (isRom(e.nextElement().getName())) return true;
            } finally { z.close(); }
        } catch (Exception ignored) {}
        return false;
    }
    static byte[] read(Context c, String path) throws IOException {
        if (path.equals(BUILTIN)) return all(c.getAssets().open("ucity.gbc"), 1 << 17);
        if (path.toLowerCase(Locale.US).endsWith(".zip")) {
            ZipInputStream z = new ZipInputStream(new BufferedInputStream(new FileInputStream(path)));
            try {
                for (ZipEntry e; (e = z.getNextEntry()) != null;) if (isRom(e.getName())) return drain(z, 1 << 20);
            } finally { z.close(); }
            throw new IOException("no game inside this zip");
        }
        return all(new FileInputStream(path), (int) Math.min(MAX, new File(path).length()));
    }
    private static byte[] all(InputStream in, int expect) throws IOException { try { return drain(in, expect); } finally { in.close(); } }
    private static byte[] drain(InputStream in, int expect) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream(expect);
        byte[] b = new byte[65536];
        for (int n; (n = in.read(b)) > 0;) { o.write(b, 0, n); if (o.size() > MAX) throw new IOException("file is too large"); }
        return o.toByteArray();
    }
    private Roms() {}
}
