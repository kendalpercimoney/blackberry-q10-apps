package com.q10.receive;

import java.io.File;
import java.util.*;

/** One sender's batch of files. */
final class Session {
    static final int WAITING = 0, ACTIVE = 1, DONE = 2;
    static final class Item {
        String id, name, type, sha256, token;
        long size, modified;           // modified: 0 = unknown
        int state = WAITING;           // guarded by the session
        volatile long received;
        volatile File saved;
    }
    final String id, sender, ip;
    final Map<String, Item> items = new LinkedHashMap<String, Item>();
    volatile boolean cancelled;
    volatile long lastActivity = System.nanoTime();

    Session(String id, String sender, String ip) { this.id = id; this.sender = sender; this.ip = ip; }
    long size() { long n = 0; for (Item i : items.values()) n += i.size; return n; }
    long received() { long n = 0; for (Item i : items.values()) n += i.received; return n; }
    synchronized int count(int state) { int n = 0; for (Item i : items.values()) if (i.state == state) n++; return n; }
    synchronized boolean claim(Item i) { if (i.state != WAITING) return false; i.state = ACTIVE; return true; }
    synchronized void set(Item i, int state) { i.state = state; }
    boolean finished() { return count(DONE) == items.size(); }
    long idleSeconds() { return (System.nanoTime() - lastActivity) / 1000000000L; }
}
