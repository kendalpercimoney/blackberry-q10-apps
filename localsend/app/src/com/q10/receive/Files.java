package com.q10.receive;

import java.io.File;
import java.util.*;

/** Decides where a received file goes. Names come from other devices, so nothing in them is trusted. */
final class Files {
    /** Safe path parts: no way out of the folder, no hidden files, nothing the storage can't hold. */
    static List<String> parts(String name) {
        List<String> out = new ArrayList<String>();
        for (String p : name.split("[/\\\\]")) {
            p = p.replaceAll("[\\x00-\\x1f\\x7f:*?\"<>|]", "_").trim();
            while (p.startsWith(".")) p = p.substring(1);
            while (p.endsWith(".") || p.endsWith(" ")) p = p.substring(0, p.length() - 1);
            if (p.isEmpty()) continue;
            if (p.length() > 80) {
                int dot = p.lastIndexOf('.');
                String ext = dot > 0 && p.length() - dot <= 12 ? p.substring(dot) : "";
                p = p.substring(0, 80 - ext.length()) + ext;
            }
            out.add(p);
        }
        if (out.isEmpty()) out.add("file");
        if (out.size() > 8) out = new ArrayList<String>(out.subList(out.size() - 8, out.size()));
        return out;
    }
    static boolean isGame(String name) {
        String n = name.toLowerCase(Locale.US);
        return n.endsWith(".gb") || n.endsWith(".gbc");
    }
    /** Downloads, or GBC Player's folder for a single Game Boy game. storage = shared storage. */
    static File target(File storage, String name) {
        List<String> parts = parts(name);
        File dir = new File(storage, "Download");
        if (parts.size() == 1 && isGame(parts.get(0))) dir = new File(storage, "GBC/roms");
        for (String p : parts) dir = new File(dir, p);
        return dir;
    }
    /** Moves a finished file into place without ever replacing another. */
    static synchronized File place(File temp, File want) {
        String n = want.getName();
        int dot = n.lastIndexOf('.');
        String base = dot > 0 ? n.substring(0, dot) : n, ext = dot > 0 ? n.substring(dot) : "";
        File f = want;
        for (int i = 1; f.exists(); i++) f = new File(want.getParentFile(), base + " (" + i + ")" + ext);
        return temp.renameTo(f) ? f : null;
    }
    static String size(long n) {
        if (n < 1000) return n + " B";
        if (n < 1000000) return String.format(Locale.US, "%.0f KB", n / 1e3);
        return n < 1000000000 ? String.format(Locale.US, "%.1f MB", n / 1e6) : String.format(Locale.US, "%.2f GB", n / 1e9);
    }
    private Files() {}
}
