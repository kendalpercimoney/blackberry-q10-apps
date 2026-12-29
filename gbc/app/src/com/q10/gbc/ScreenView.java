package com.q10.gbc;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.nio.ByteBuffer;
import java.util.concurrent.locks.*;

/**
 * Shows the game with small buttons under it, or a page of the app. Drawn on its own thread so it never holds up the
 * game or its sound.
 */
final class ScreenView extends SurfaceView implements SurfaceHolder.Callback {
    interface Listener { void onTap(); void onStrip(int held, int pressed); }

    /** Latest picture; guarded by pictureLock. */
    private final ByteBuffer picture = ByteBuffer.allocateDirect(Core.FRAME_BYTES);
    private final Lock pictureLock = new ReentrantLock();
    private volatile Painter painter;
    static final int FILL = 0, SHAPE = 1, EVEN = 2;
    private volatile int mode;
    // Page, buttons and message. Changed on the main thread, which then draws them into "drawn" for the painter.
    private Page page;
    private Listener listener;
    private int grid = Pixels.WIDTH;    // height of the view in big pixels
    private int held, on;               // buttons, as bits
    static final int STRIP_MS = 3000;   // how long the buttons stay after a touch
    private boolean strip = true, waking; // buttons showing; this touch only brought them back
    private final Runnable hideStrip = new Runnable() { public void run() { strip = false; refresh(); } };
    private String message;
    private final Object ui = new Object();
    private Pixels drawn; private boolean uiChanged; private int uiTop; // guarded by ui; rows above uiTop are not used
    private final Runnable clear = new Runnable() { public void run() { message = null; refresh(); } };
    private final Runnable glide = new Runnable() { public void run() { if (page != null && page.glide(16)) { refresh(); postDelayed(this, 16); } else refresh(); } };

    ScreenView(Context c) {
        super(c);
        getHolder().setFormat(PixelFormat.RGB_565);
        getHolder().addCallback(this);
    }
    /**
     * The phone shows Android's 800 x 800 screen on 720 x 720 real pixels. Drawing at the real size means the picture is
     * not scaled a second time, which blurred it.
     */
    @Override protected void onSizeChanged(final int w, final int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (w > 0) grid = Math.max(1, h * Pixels.WIDTH / w);
        refresh();
        final Point real = new Point(), used = new Point();
        getDisplay().getRealSize(used);
        try {
            Object wm = Class.forName("android.view.WindowManagerGlobal").getMethod("getWindowManagerService").invoke(null);
            Class.forName("android.view.IWindowManager").getMethod("getInitialDisplaySize", int.class, Point.class).invoke(wm, 0, real);
        } catch (Exception e) { return; } // not known: keep Android's size
        if (real.x <= 0 || real.y <= 0 || used.x <= 0 || used.y <= 0) return;
        final int rw = Math.round((float) w * real.x / used.x), rh = Math.round((float) h * real.y / used.y);
        post(new Runnable() { public void run() { getHolder().setFixedSize(rw, rh); } });
    }
    void setMode(int m) { mode = m; refresh(); }
    void setListener(Listener l) { listener = l; }
    /** Shows a page instead of the game, or the game again if null. */
    void setPage(Page p) { page = p; held = 0; removeCallbacks(glide); showStrip(); }
    /** Shows the buttons under the game, for a few seconds. */
    void showStrip() { strip = true; removeCallbacks(hideStrip); postDelayed(hideStrip, STRIP_MS); refresh(); }
    void setOn(int bits) { on = bits; refresh(); }
    /** Shows a line of text for a moment. */
    void message(String s) { message = s; removeCallbacks(clear); postDelayed(clear, 2200); refresh(); }
    String message() { return message; }

    /** First row under the game, or the last row if the game fills the screen. */
    private static int under(int grid, int mode) {
        int y = place(720, 720 * grid / Pixels.WIDTH, mode).bottom;
        return mode == FILL ? grid : Math.min(grid, (y * Pixels.WIDTH + 719) / 720);
    }
    /** Draws the page or the buttons, for the painter to show. */
    void refresh() {
        synchronized (ui) {
            if (drawn == null || drawn.height != grid) drawn = new Pixels(grid);
            int top = grid;
            if (page != null) { page.setHeight(grid); page.draw(drawn); top = 0; }
            else if (mode != FILL) { top = under(grid, mode); if (strip) Strip.draw(drawn, top, held, on); else drawn.fill(0, top, drawn.width, grid - top, 0xFF000000); }
            if (message != null) {
                int y = (page != null || mode == FILL ? grid : top) - 24;
                drawn.fill(0, y, drawn.width, 24, Pixels.MID);
                String t = Pixels.fit(message, drawn.width - 20, true);
                drawn.text(t, (drawn.width - Pixels.measure(t, true)) / 2, y + 9, Pixels.DARK, true);
                top = Math.min(top, y);
            }
            uiTop = top; uiChanged = true;
        }
        redraw();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (getWidth() == 0) return true;
        float k = (float) Pixels.WIDTH / getWidth(); int what = e.getActionMasked(), x = (int) (e.getX() * k), y = (int) (e.getY() * k); long now = e.getEventTime();
        if (page != null) {
            Page p = page;
            if (what == MotionEvent.ACTION_DOWN) { removeCallbacks(glide); p.down(x, y, now); }
            else if (what == MotionEvent.ACTION_MOVE) p.move(x, y, now);
            else if (what == MotionEvent.ACTION_UP) { p.up(x, y, now); if (p == page) post(glide); }
            else if (what == MotionEvent.ACTION_CANCEL) p.cancel();
            else return true;
            refresh();
            return true;
        }
        if (listener == null) return true;
        if (mode == FILL) { if (what == MotionEvent.ACTION_UP) listener.onTap(); return true; }
        boolean ends = what == MotionEvent.ACTION_UP || what == MotionEvent.ACTION_CANCEL;
        if (what == MotionEvent.ACTION_DOWN) { waking = !strip; showStrip(); removeCallbacks(hideStrip); } // they stay while a finger is down
        if (ends) showStrip();
        if (waking) return true;
        // Every finger counts, so a button works while another is held.
        int bits = 0, top = under(grid, mode) - 2;
        if (!ends) for (int i = 0; i < e.getPointerCount(); i++)
            if (!(what == MotionEvent.ACTION_POINTER_UP && i == e.getActionIndex()) && e.getY(i) * k >= top) bits |= 1 << Strip.at((int) (e.getX(i) * k));
        if (what == MotionEvent.ACTION_MOVE) bits &= held; // sliding onto a button does not press it
        if (bits != held) { int fresh = bits & ~held; held = bits; refresh(); listener.onStrip(bits, fresh); }
        return true;
    }
    /**
     * Takes the engine's picture if it changed. Called from the game thread, which must never wait for the painter: on a
     * busy phone that made the sound run dry. If the painter is using the picture, the next frame brings a newer one.
     */
    void update() {
        boolean changed;
        if (!pictureLock.tryLock()) return;
        try { changed = Core.copyFrame(picture); } finally { pictureLock.unlock(); }
        if (changed) redraw();
    }
    private void redraw() { Painter p = painter; if (p != null) p.wake(); }

    public void surfaceCreated(SurfaceHolder h) { synchronized (ui) { uiChanged = true; } painter = new Painter(h); painter.start(); redraw(); }
    public void surfaceChanged(SurfaceHolder h, int format, int w, int hh) { redraw(); }
    public void surfaceDestroyed(SurfaceHolder h) { Painter p = painter; painter = null; if (p != null) p.end(); }

    /**
     * Where the picture goes: the whole screen, the largest size with the right shape, or every pixel equally large. The
     * last two sit at the top and leave room for the buttons.
     */
    static Rect place(int w, int h, int mode) {
        if (mode == FILL) return new Rect(0, 0, w, h);
        int room = h - Strip.HEIGHT * w / Pixels.WIDTH, k = Math.min(w / Core.WIDTH, room / Core.HEIGHT);
        float s = mode == SHAPE || k < 1 ? Math.min((float) w / Core.WIDTH, (float) room / Core.HEIGHT) : k;
        int dw = Math.round(Core.WIDTH * s), dh = Math.round(Core.HEIGHT * s), x = (w - dw) / 2;
        return new Rect(x, 0, x + dw, dh);
    }

    private final class Painter extends Thread {
        private final SurfaceHolder holder;
        private final Bitmap bitmap = Bitmap.createBitmap(Core.WIDTH, Core.HEIGHT, Bitmap.Config.RGB_565);
        private final Paint sharp = new Paint(); // no smoothing
        private Bitmap overlay; private int overlayTop;
        private boolean fresh, stop; // guarded by this

        Painter(SurfaceHolder h) { super("gbc-screen"); holder = h; }
        synchronized void wake() { fresh = true; notify(); }
        /** The surface must not be touched once this returns. */
        void end() {
            synchronized (this) { stop = true; notify(); }
            try { join(2000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
        private synchronized boolean await() {
            while (!fresh && !stop) try { wait(); } catch (InterruptedException e) { return false; }
            fresh = false;
            return !stop;
        }
        @Override public void run() {
            while (await()) {
                pictureLock.lock();
                try { picture.rewind(); bitmap.copyPixelsFromBuffer(picture); } finally { pictureLock.unlock(); }
                synchronized (ui) {
                    if (uiChanged && drawn != null) {
                        if (overlay == null || overlay.getHeight() != drawn.height) overlay = Bitmap.createBitmap(drawn.width, drawn.height, Bitmap.Config.RGB_565);
                        overlay.setPixels(drawn.data, 0, drawn.width, 0, 0, drawn.width, drawn.height);
                        overlayTop = uiTop; uiChanged = false;
                    }
                }
                Canvas c = holder.lockCanvas();
                if (c == null) continue;
                try {
                    int w = c.getWidth(), h = c.getHeight();
                    c.drawColor(overlay != null && overlayTop == 0 ? Pixels.DARK : Color.BLACK);
                    if (overlay == null || overlayTop > 0) c.drawBitmap(bitmap, null, place(w, h, mode), sharp);
                    if (overlay != null && overlayTop < overlay.getHeight())
                        c.drawBitmap(overlay, new Rect(0, overlayTop, overlay.getWidth(), overlay.getHeight()),
                            new Rect(0, overlayTop * w / Pixels.WIDTH, w, overlay.getHeight() * w / Pixels.WIDTH), sharp);
                } finally { holder.unlockCanvasAndPost(c); }
            }
        }
    }
}
