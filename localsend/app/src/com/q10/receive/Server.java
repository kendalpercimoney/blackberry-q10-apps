package com.q10.receive;

import java.io.*;
import java.net.*;
import java.security.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** The receiving side of the LocalSend protocol v2 over plain HTTP. Knows nothing about the screen. */
final class Server {
    static final int PORT = 53317;
    /** Calls arrive on the server's threads. */
    interface Host {
        JSONObject info() throws JSONException;
        File storage();
        /** Starts asking the user. Answer with Request.answer(). */
        void ask(Request r);
        /** The sender gave up before there was an answer. */
        void askEnded(Request r);
        void message(String sender, String text);
        void started(Session s);
        void progress(Session s);
        void saved(Session s, Session.Item i);
        void ended(Session s, String problem); // null = everything arrived
    }
    /** An offer waiting for yes or no. */
    static final class Request {
        final Session session;
        private volatile Boolean answer;
        Request(Session s) { session = s; }
        synchronized void answer(boolean yes) { if (answer == null) answer = yes; notifyAll(); }
        private synchronized Boolean await(long ms) throws InterruptedException { if (answer == null) wait(ms); return answer; }
    }
    private static final class Fail extends Exception { final int code; Fail(int code, String m) { super(m); this.code = code; } }

    private static final int MAX_JSON = 4 << 20, MAX_HEADERS = 64 << 10, MAX_FILES = 5000, IDLE_LIMIT = 30, ASK_SECONDS = 180;
    private final Host host;
    private final SecureRandom random = new SecureRandom();
    private final Set<Socket> open = Collections.newSetFromMap(new ConcurrentHashMap<Socket, Boolean>());
    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(0, 24, 20, TimeUnit.SECONDS, new SynchronousQueue<Runnable>());
    private final ServerSocket listener;
    private Request asking;            // guarded by this
    private Session session;           // guarded by this
    private volatile boolean stopped;

    Server(Host h, int port) throws IOException {
        host = h;
        listener = new ServerSocket();
        listener.setReuseAddress(true);
        listener.bind(new InetSocketAddress(port), 50);
        new Thread("receive-accept") { @Override public void run() { accept(); } }.start();
    }
    int port() { return listener.getLocalPort(); }
    void stop() {
        stopped = true;
        try { listener.close(); } catch (IOException ignored) {}
        for (Socket s : open) close(s);
        pool.shutdown();
    }
    private static void close(Socket s) { try { s.close(); } catch (IOException ignored) {} }

    private void accept() {
        while (!stopped) {
            final Socket s;
            try { s = listener.accept(); }
            catch (IOException e) { if (!stopped) try { Thread.sleep(200); } catch (InterruptedException x) { return; } continue; }
            open.add(s);
            try { pool.execute(new Runnable() { public void run() { try { serve(s); } finally { open.remove(s); close(s); } } }); }
            catch (RejectedExecutionException e) { open.remove(s); close(s); } // too many at once
        }
    }

    // ---- HTTP ----
    private static final class Http {
        final Socket socket; final BufferedInputStream in; final OutputStream out;
        String method, path; Map<String, String> query, headers; InputStream body; long length;
        Http(Socket s) throws IOException { socket = s; in = new BufferedInputStream(s.getInputStream(), 65536); out = s.getOutputStream(); }
    }
    private void serve(Socket s) {
        try {
            s.setTcpNoDelay(true);
            Http h = new Http(s);
            while (!stopped) {
                s.setSoTimeout(60000);
                if (!readHead(h)) return;
                int code = 200; String reply = "{}";
                try {
                    if ("100-continue".equalsIgnoreCase(h.headers.get("expect"))) { h.out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes("US-ASCII")); h.out.flush(); }
                    JSONObject o = handle(h);
                    if (o == null) { code = 204; reply = ""; } else reply = o.toString();
                } catch (Fail f) { code = f.code; reply = "{\"message\":" + JSONObject.quote(f.getMessage()) + "}"; }
                catch (JSONException e) { code = 400; reply = "{\"message\":\"Invalid body\"}"; }
                boolean keep = h.body.read() < 0 && !"close".equalsIgnoreCase(h.headers.get("connection"));
                byte[] b = reply.getBytes("UTF-8");
                String head = "HTTP/1.1 " + code + " " + (code < 300 ? "OK" : "Error") + "\r\n" + (code == 204 ? "" : "Content-Type: application/json; charset=utf-8\r\nContent-Length: " + b.length + "\r\n")
                    + "Connection: " + (keep ? "keep-alive" : "close") + "\r\n\r\n";
                ByteArrayOutputStream all = new ByteArrayOutputStream();
                all.write(head.getBytes("US-ASCII")); all.write(b);
                h.out.write(all.toByteArray()); h.out.flush();
                if (!keep) { linger(h); return; }
            }
        } catch (IOException ignored) { // the other side went away
        } catch (InterruptedException ignored) {}
    }
    /** Reads a little of what is still coming, or the sender may see a broken connection instead of our answer. */
    private static void linger(Http h) throws IOException {
        h.socket.shutdownOutput();
        h.socket.setSoTimeout(1000);
        byte[] b = new byte[65536]; long end = System.nanoTime() + 2000000000L;
        while (System.nanoTime() < end && h.in.read(b) >= 0) {}
    }
    private static String line(InputStream in, int[] budget) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream(128);
        for (int c; (c = in.read()) != '\n';) {
            if (c < 0) { if (o.size() == 0) return null; throw new EOFException(); }
            if (--budget[0] < 0) throw new IOException("headers too long");
            if (c != '\r') o.write(c);
        }
        return o.toString("UTF-8");
    }
    private static boolean readHead(Http h) throws IOException {
        int[] budget = { MAX_HEADERS };
        String first = line(h.in, budget);
        if (first == null) return false;
        String[] p = first.split(" ");
        if (p.length < 3) throw new IOException("not HTTP");
        h.method = p[0]; h.query = new HashMap<String, String>(); h.headers = new HashMap<String, String>();
        int q = p[1].indexOf('?');
        h.path = q < 0 ? p[1] : p[1].substring(0, q);
        if (q >= 0) for (String kv : p[1].substring(q + 1).split("&")) {
            int e = kv.indexOf('=');
            try { if (e > 0) h.query.put(kv.substring(0, e), URLDecoder.decode(kv.substring(e + 1), "UTF-8")); } catch (IllegalArgumentException x) { throw new IOException("bad query"); }
        }
        for (String l; (l = line(h.in, budget)) != null && !l.isEmpty();) {
            int c = l.indexOf(':');
            if (c > 0) h.headers.put(l.substring(0, c).trim().toLowerCase(Locale.US), l.substring(c + 1).trim());
        }
        String te = h.headers.get("transfer-encoding"), cl = h.headers.get("content-length");
        if (te != null && te.toLowerCase(Locale.US).contains("chunked")) { h.length = -1; h.body = new Chunked(h.in); }
        else {
            try { h.length = cl == null ? 0 : Long.parseLong(cl); } catch (NumberFormatException e) { throw new IOException("bad length"); }
            if (h.length < 0) throw new IOException("bad length");
            h.body = new Sized(h.in, h.length);
        }
        return true;
    }
    /** Exactly n bytes; ending early is an error, so a cut-off file is never taken for a whole one. */
    private static final class Sized extends InputStream {
        private final InputStream in; private long left;
        Sized(InputStream i, long n) { in = i; left = n; }
        @Override public int read() throws IOException { byte[] b = new byte[1]; return read(b, 0, 1) < 0 ? -1 : b[0] & 255; }
        @Override public int read(byte[] b, int o, int n) throws IOException {
            if (left <= 0) return -1;
            int r = in.read(b, o, (int) Math.min(n, left));
            if (r < 0) throw new EOFException("connection lost");
            left -= r; return r;
        }
    }
    private static final class Chunked extends InputStream {
        private final InputStream in; private long left; private boolean first = true, end;
        Chunked(InputStream i) { in = i; }
        @Override public int read() throws IOException { byte[] b = new byte[1]; return read(b, 0, 1) < 0 ? -1 : b[0] & 255; }
        @Override public int read(byte[] b, int o, int n) throws IOException {
            if (end) return -1;
            int[] budget = { 8192 };
            if (left == 0) {
                if (!first) line(in, budget);
                first = false;
                String l = line(in, budget);
                if (l == null) throw new EOFException("connection lost");
                int semi = l.indexOf(';');
                try { left = Long.parseLong((semi < 0 ? l : l.substring(0, semi)).trim(), 16); } catch (NumberFormatException e) { throw new IOException("bad chunk"); }
                if (left < 0) throw new IOException("bad chunk");
                if (left == 0) { end = true; for (String t; (t = line(in, budget)) != null && !t.isEmpty();) {} return -1; }
            }
            int r = in.read(b, o, (int) Math.min(n, left));
            if (r < 0) throw new EOFException("connection lost");
            left -= r; return r;
        }
    }

    // ---- LocalSend ----
    private JSONObject handle(Http h) throws Fail, IOException, JSONException, InterruptedException {
        String p = h.path;
        if (p.equals("/api/localsend/v2/info") || p.equals("/api/localsend/v1/info")) return host.info();
        if (!p.startsWith("/api/localsend/v2/")) throw new Fail(404, "Not found");
        if (!h.method.equals("POST")) throw new Fail(405, "Use POST");
        p = p.substring(18);
        if (p.equals("register")) { json(h); return host.info(); }
        if (p.equals("prepare-upload")) return prepare(h);
        if (p.equals("upload")) { upload(h); return new JSONObject(); }
        if (p.equals("cancel")) { cancel(h); return new JSONObject(); }
        throw new Fail(404, "Not found");
    }
    private static String ip(Http h) { return h.socket.getInetAddress().getHostAddress(); }
    private static JSONObject json(Http h) throws IOException, JSONException, Fail {
        ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[16384];
        for (int n; (n = h.body.read(b, 0, b.length)) >= 0;) { o.write(b, 0, n); if (o.size() > MAX_JSON) throw new Fail(413, "Request too large"); }
        return new JSONObject(o.toString("UTF-8"));
    }
    private String token() { byte[] b = new byte[16]; random.nextBytes(b); return hex(b); }
    private static String hex(byte[] b) { StringBuilder s = new StringBuilder(); for (byte x : b) s.append(String.format("%02x", x)); return s.toString(); }
    private static String text(JSONObject o, String k) { return o.isNull(k) ? null : o.optString(k, null); }

    private JSONObject prepare(Http h) throws Fail, IOException, JSONException, InterruptedException {
        JSONObject in = json(h), files = in.getJSONObject("files"), info = in.optJSONObject("info");
        String alias = info == null ? null : text(info, "alias");
        alias = alias == null || alias.trim().isEmpty() ? ip(h) : alias.trim();
        Session s = new Session(token(), alias.length() > 60 ? alias.substring(0, 60) : alias, ip(h));
        if (files.length() == 0) throw new Fail(400, "No files");
        if (files.length() > MAX_FILES) throw new Fail(413, "Too many files at once");
        String message = null;
        for (Iterator<?> k = files.keys(); k.hasNext();) {
            String id = (String) k.next(); JSONObject f = files.getJSONObject(id);
            Session.Item i = new Session.Item();
            i.id = id; i.token = token(); i.name = f.getString("fileName"); i.size = Math.max(0, f.getLong("size"));
            i.type = text(f, "fileType"); i.sha256 = text(f, "sha256");
            JSONObject meta = f.optJSONObject("metadata");
            if (meta != null) i.modified = time(text(meta, "modified"));
            // A typed message arrives as a single text file with its content right here.
            if (files.length() == 1 && i.type != null && i.type.startsWith("text")) message = text(f, "preview");
            s.items.put(id, i);
        }
        if (message != null) { host.message(s.sender, message); return null; }
        if (s.size() > host.storage().getUsableSpace() - (20 << 20)) throw new Fail(507, "Not enough free space on the phone");

        Request r = new Request(s);
        synchronized (this) {
            if (asking != null || session != null && session.idleSeconds() < IDLE_LIMIT && !session.ip.equals(s.ip)) throw new Fail(409, "Busy with another transfer");
            asking = r;
        }
        boolean yes = false;
        try { host.ask(r); yes = answer(h, r); }
        finally {
            Session old = null;
            synchronized (this) { asking = null; if (yes) { old = session; session = s; } }
            if (old != null) { old.cancelled = true; host.ended(old, "Replaced by a new transfer"); }
        }
        if (!yes) throw new Fail(403, "Rejected");
        s.lastActivity = System.nanoTime();
        host.started(s);
        JSONObject tokens = new JSONObject();
        for (Session.Item i : s.items.values()) tokens.put(i.id, i.token);
        return new JSONObject().put("sessionId", s.id).put("files", tokens);
    }
    /** Waits for the user while watching whether the sender is still there. */
    private boolean answer(Http h, Request r) throws IOException, InterruptedException {
        long end = System.nanoTime() + ASK_SECONDS * 1000000000L;
        try {
            while (System.nanoTime() < end && !stopped) {
                Boolean a = r.await(300);
                if (a != null) return a;
                h.socket.setSoTimeout(20);
                h.in.mark(1);
                try { if (h.in.read() < 0) throw new EOFException("sender left"); h.in.reset(); } catch (SocketTimeoutException quiet) {}
            }
            host.askEnded(r);
            return false;
        } catch (IOException e) { host.askEnded(r); throw e; }
        finally { h.socket.setSoTimeout(60000); }
    }
    private static long time(String iso) {
        if (iso == null || iso.length() < 19) return 0;
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        try { return Math.max(0, f.parse(iso.substring(0, 19)).getTime()); } catch (java.text.ParseException e) { return 0; }
    }

    private void upload(Http h) throws Fail, IOException {
        String sid = h.query.get("sessionId"), fid = h.query.get("fileId"), token = h.query.get("token");
        if (sid == null || fid == null || token == null) throw new Fail(400, "Missing parameters");
        Session s; synchronized (this) { s = session; }
        Session.Item i = s == null || !s.id.equals(sid) || !s.ip.equals(ip(h)) ? null : s.items.get(fid);
        if (i == null || !i.token.equals(token)) throw new Fail(403, "Invalid token or IP address");
        if (!s.claim(i)) throw new Fail(409, "Already received");
        boolean ok = false;
        try { store(h, s, i); ok = true; }
        finally {
            s.lastActivity = System.nanoTime();
            if (!ok) i.received = 0;
            s.set(i, ok ? Session.DONE : Session.WAITING); // the sender may try a failed file again
            if (ok) {
                host.saved(s, i);
                if (s.finished() && drop(s)) host.ended(s, null);
            } else if (!s.cancelled && s.count(Session.ACTIVE) == 0) host.progress(s);
        }
    }
    private void store(Http h, Session s, Session.Item i) throws Fail, IOException {
        File want = Files.target(host.storage(), i.name), dir = want.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) throw new Fail(500, "Could not create a folder on the phone");
        File temp = new File(dir, ".receiving-" + i.token);
        try {
            MessageDigest sha = null;
            if (i.sha256 != null) try { sha = MessageDigest.getInstance("SHA-256"); } catch (NoSuchAlgorithmException impossible) {}
            FileOutputStream out;
            try { out = new FileOutputStream(temp); } catch (IOException e) { throw new Fail(500, "Could not write on the phone"); }
            try {
                byte[] b = new byte[65536]; long next = 0;
                for (int n; (n = h.body.read(b, 0, b.length)) >= 0;) {
                    if (s.cancelled) throw new Fail(403, "Cancelled");
                    if (i.received + n > i.size) throw new Fail(400, "File is larger than announced");
                    try { out.write(b, 0, n); } catch (IOException e) { throw new Fail(500, "Could not write on the phone. Is it full?"); }
                    if (sha != null) sha.update(b, 0, n);
                    i.received += n;
                    long now = System.nanoTime(); s.lastActivity = now;
                    if (now >= next) { host.progress(s); next = now + 200000000L; }
                }
                if (i.received != i.size) throw new Fail(400, "File is smaller than announced");
                try { out.getFD().sync(); } catch (IOException ignored) {}
            } finally { out.close(); }
            if (sha != null && !hex(sha.digest()).equalsIgnoreCase(i.sha256)) throw new Fail(422, "Checksum mismatch");
            i.saved = Files.place(temp, want);
            if (i.saved == null) throw new Fail(500, "Could not save on the phone");
            if (i.modified > 0) i.saved.setLastModified(i.modified);
        } finally { temp.delete(); }
    }
    private synchronized boolean drop(Session s) { if (session != s) return false; session = null; return true; }

    private void cancel(Http h) throws Fail {
        String sid = h.query.get("sessionId");
        Session s; Request r;
        synchronized (this) { s = session; r = asking; }
        if (s != null && s.ip.equals(ip(h)) && s.id.equals(sid)) cancel(s, "Cancelled by " + s.sender);
        else if (r != null && r.session.ip.equals(ip(h)) && sid == null) { host.askEnded(r); r.answer(false); }
    }
    /** Stops a transfer. Files that already arrived are kept. */
    void cancel(Session s, String why) { if (drop(s)) { s.cancelled = true; host.ended(s, why); } }
    /** Ends a transfer whose sender disappeared. Call now and then. */
    void tidy() {
        Session s; synchronized (this) { s = session; }
        if (s != null && s.idleSeconds() >= IDLE_LIMIT) cancel(s, "Connection to " + s.sender + " was lost");
    }
}
