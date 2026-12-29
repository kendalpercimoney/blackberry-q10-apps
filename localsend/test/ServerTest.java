package com.q10.receive;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Drives the real server over real sockets, on the Mac. */
public class ServerTest implements Server.Host {
    static int bad, n;
    static void check(boolean ok, String what) { n++; if (!ok) { bad++; System.out.println("FAILED: " + what); } }
    File root; String mode = "yes"; volatile String msg, end; volatile int ended, askEnded; volatile Session last;
    public JSONObject info() throws JSONException { return new JSONObject().put("alias", "Q10").put("version", "2.1").put("fingerprint", "f"); }
    public File storage() { return root; }
    public void ask(Server.Request r) { if (mode.equals("yes")) r.answer(true); else if (mode.equals("no")) r.answer(false); }
    public void askEnded(Server.Request r) { askEnded++; }
    public void message(String s, String t) { msg = s + "|" + t; }
    public void started(Session s) { last = s; }
    public void progress(Session s) {}
    public void saved(Session s, Session.Item i) {}
    public void ended(Session s, String p) { end = p == null ? "ok" : p; ended++; }

    static int port;
    static Object[] post(String host, String path, byte[] body, boolean chunked) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL("http://" + host + ":" + port + "/api/localsend/v2/" + path).openConnection();
        c.setRequestMethod("POST"); c.setDoOutput(true); c.setReadTimeout(20000);
        if (chunked) c.setChunkedStreamingMode(7777); else c.setFixedLengthStreamingMode(body.length);
        try (OutputStream o = c.getOutputStream()) { o.write(body); }
        int code = c.getResponseCode(); InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        return new Object[] { code, in == null ? "" : new String(in.readAllBytes(), "UTF-8") };
    }
    static JSONObject file(String name, long size) throws JSONException { return new JSONObject().put("id", "x").put("fileName", name).put("size", size).put("fileType", "application/octet-stream").put("sha256", JSONObject.NULL).put("preview", JSONObject.NULL); }
    static byte[] offer(Object... kv) throws Exception {
        JSONObject f = new JSONObject(); for (int i = 0; i < kv.length; i += 2) f.put((String) kv[i], kv[i + 1]);
        return new JSONObject().put("info", new JSONObject().put("alias", "Mac")).put("files", f).toString().getBytes("UTF-8");
    }
    static String up(JSONObject r, String id) throws JSONException { return "upload?sessionId=" + r.getString("sessionId") + "&fileId=" + id + "&token=" + r.getJSONObject("files").getString(id); }
    static byte[] rnd(int len) { byte[] b = new byte[len]; new Random(len).nextBytes(b); return b; }
    static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(String.format("%02x", x)); return s.toString(); }
    byte[] read(String p) throws IOException { return Files_.read(new File(root, p)); }
    static class Files_ { static byte[] read(File f) throws IOException { return f.exists() ? java.nio.file.Files.readAllBytes(f.toPath()) : null; } }
    void waitFor(Callable<Boolean> c) throws Exception { for (int i = 0; i < 100 && !c.call(); i++) Thread.sleep(50); }

    public static void main(String[] a) throws Exception { new ServerTest().run(a[0]); System.out.println(n + " checks, " + bad + " failed"); System.exit(bad == 0 ? 0 : 1); }
    void run(String lan) throws Exception {
        root = java.nio.file.Files.createTempDirectory("q10").toFile();
        final Server sv = new Server(this, 0); port = sv.port();
        String L = "127.0.0.1";
        Object[] r = post(L, "register", "{\"alias\":\"Mac\"}".getBytes(), false);
        check((int) r[0] == 200 && new JSONObject((String) r[1]).getString("alias").equals("Q10"), "register");
        check((int) post(L, "prepare-upload", "nonsense".getBytes(), false)[0] == 400, "bad body");
        check((int) post(L, "nothing", new byte[0], false)[0] == 404, "unknown path");

        // several files at once, sized and chunked, with a time, a checksum, an empty file and a folder
        byte[] A = rnd(3000001), B = rnd(70000);
        r = post(L, "prepare-upload", offer("a", file("a.bin", A.length).put("sha256", hex(MessageDigest.getInstance("SHA-256").digest(A))).put("metadata", new JSONObject().put("modified", "2021-01-01T12:34:56.789Z")),
            "b", file("album/ünï 日本.jpg", B.length), "c", file("empty.txt", 0)), true);
        final JSONObject o = new JSONObject((String) r[1]);
        ExecutorService ex = Executors.newFixedThreadPool(3);
        Future<Object[]> fa = ex.submit(() -> post(L, up(o, "a"), A, false)), fb = ex.submit(() -> post(L, up(o, "b"), B, true)), fc = ex.submit(() -> post(L, up(o, "c"), new byte[0], false));
        check((int) fa.get()[0] == 200 && (int) fb.get()[0] == 200 && (int) fc.get()[0] == 200, "three parallel uploads");
        check(Arrays.equals(read("Download/a.bin"), A) && Arrays.equals(read("Download/album/ünï 日本.jpg"), B) && read("Download/empty.txt").length == 0, "contents");
        check(new File(root, "Download/a.bin").lastModified() / 1000 == 1609504496L, "file date");
        check("ok".equals(end) && ended == 1, "ended once, ok: " + end + ended);
        check((int) post(L, up(o, "a"), A, false)[0] == 403, "session is over");

        // same name again, hostile names, a game
        r = post(L, "prepare-upload", offer("1", file("a.bin", 3), "2", file("../../../etc/evil", 3), "3", file("Zelda.GBC", 3), "4", file("..", 3), "5", file("C:\\x\\.hid?den", 3)), false);
        JSONObject p = new JSONObject((String) r[1]);
        for (String id : "1 2 3 4 5".split(" ")) check((int) post(L, up(p, id), "abc".getBytes(), false)[0] == 200, "name " + id);
        check(read("Download/a (1).bin") != null && read("Download/a.bin").length == A.length, "nothing replaced");
        check(read("Download/etc/evil") != null && read("GBC/roms/Zelda.GBC") != null && read("Download/file") != null && read("Download/C_/x/hid_den") != null, "safe places");
        StringBuilder longName = new StringBuilder(); for (int i = 0; i < 300; i++) longName.append('x');
        check(Files.parts(longName + ".jpeg").get(0).length() == 80 && Files.parts(longName + ".jpeg").get(0).endsWith(".jpeg"), "long name");

        // message, no, sender leaves while asked
        check((int) post(L, "prepare-upload", offer("m", file("t.txt", 5).put("fileType", "text/plain").put("preview", "hello")), false)[0] == 204 && "Mac|hello".equals(msg), "message");
        mode = "no"; check((int) post(L, "prepare-upload", offer("a", file("n", 1)), false)[0] == 403, "declined");
        check((int) post(L, "prepare-upload", offer("a", file("n", 1L << 60)), false)[0] == 507, "no space");
        mode = "wait";
        Socket s = new Socket(L, port); byte[] body = offer("a", file("n", 1));
        s.getOutputStream().write(("POST /api/localsend/v2/prepare-upload HTTP/1.1\r\nHost: x\r\nContent-Length: " + body.length + "\r\n\r\n").getBytes()); s.getOutputStream().write(body); Thread.sleep(500);
        check((int) post(L, "prepare-upload", body, false)[0] == 409, "busy while asking");
        s.close(); waitFor(() -> askEnded == 1); check(askEnded == 1, "sender left while asked");
        Thread.sleep(200);
        Future<Object[]> w = ex.submit(() -> post(L, "prepare-upload", offer("a", file("n", 1)), false)); Thread.sleep(500);
        post(L, "cancel", new byte[0], false); check((int) w.get()[0] == 403 && askEnded == 2, "cancel while asked");

        // errors in an upload, and trying again
        mode = "yes"; byte[] D = rnd(500000);
        final JSONObject q = new JSONObject((String) post(L, "prepare-upload", offer("d", file("d.bin", D.length), "e", file("e.bin", 4).put("sha256", "00")), false)[1]);
        s = new Socket(L, port); s.getOutputStream().write(("POST /api/localsend/v2/" + up(q, "d") + " HTTP/1.1\r\nContent-Length: " + D.length + "\r\n\r\n").getBytes()); s.getOutputStream().write(D, 0, 200000); Thread.sleep(200); s.close(); Thread.sleep(300);
        check(read("Download/d.bin") == null, "half a file is not kept");
        check((int) post(L, up(q, "d").replaceAll("token=.*", "token=zz"), D, false)[0] == 403, "wrong token");
        check((int) post(L, up(q, "d"), new byte[D.length + 5], false)[0] == 400, "too long");
        check((int) post(L, up(q, "d"), new byte[5], false)[0] == 400, "too short");
        check((int) post(L, up(q, "e"), new byte[4], false)[0] == 422, "checksum");
        if (!lan.isEmpty()) {
            check((int) post(lan, up(q, "d"), D, false)[0] == 403, "other address can't upload");
            check((int) post(lan, "prepare-upload", offer("a", file("n", 1)), false)[0] == 409, "busy for another device");
            post(lan, "cancel?sessionId=" + q.getString("sessionId"), new byte[0], false); check(!last.cancelled, "other address can't cancel");
        }
        check((int) post(L, up(q, "d"), D, false)[0] == 200 && Arrays.equals(read("Download/d.bin"), D), "retry works");
        post(L, "cancel?sessionId=" + q.getString("sessionId"), new byte[0], false); check(last.cancelled && end.startsWith("Cancelled"), "cancel: " + end);
        check(read("Download/d.bin") != null && read("Download/e.bin") == null, "arrived file kept");

        byte[] big = rnd(200 << 20); JSONObject g = new JSONObject((String) post(L, "prepare-upload", offer("g", file("g.bin", big.length)), false)[1]);
        long t = System.nanoTime(); check((int) post(L, up(g, "g"), big, false)[0] == 200, "200 MB"); System.out.printf("200 MB in %.1f s%n", (System.nanoTime() - t) / 1e9);
        List<String> left = new ArrayList<>(); java.nio.file.Files.walk(root.toPath()).forEach(x -> { if (x.getFileName().toString().startsWith(".receiving")) left.add(x.toString()); });
        check(left.isEmpty(), "no leftovers " + left);
        sv.stop(); java.nio.file.Files.walk(root.toPath()).sorted(Comparator.reverseOrder()).forEach(x -> x.toFile().delete());
    }
}
