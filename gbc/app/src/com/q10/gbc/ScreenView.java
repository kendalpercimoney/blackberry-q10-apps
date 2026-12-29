package com.q10.gbc;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.nio.ByteBuffer;

/** Shows the game picture, scaled on its own thread so drawing never holds up the game or its sound. */
final class ScreenView extends SurfaceView implements SurfaceHolder.Callback {
    /** Latest picture; guarded by itself. */
    private final ByteBuffer picture = ByteBuffer.allocateDirect(Core.FRAME_BYTES);
    private volatile Painter painter;
    static final int FILL = 0, SHAPE = 1, EVEN = 2;
    private volatile int mode;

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
    void setMode(int m) { mode = m; redraw(); }
    /** Takes the engine's picture if it changed. Called from the game thread. */
    void update() {
        boolean changed;
        synchronized (picture) { changed = Core.copyFrame(picture); }
        if (changed) redraw();
    }
    private void redraw() { Painter p = painter; if (p != null) p.wake(); }

    public void surfaceCreated(SurfaceHolder h) { painter = new Painter(h); painter.start(); }
    public void surfaceChanged(SurfaceHolder h, int format, int w, int hh) { redraw(); }
    public void surfaceDestroyed(SurfaceHolder h) { Painter p = painter; painter = null; if (p != null) p.end(); }

    /** Where the picture goes: the whole screen, the largest size with the right shape, or every pixel equally large. */
    static Rect place(int w, int h, int mode) {
        if (mode == FILL) return new Rect(0, 0, w, h);
        int k = Math.min(w / Core.WIDTH, h / Core.HEIGHT);
        float s = mode == SHAPE || k < 1 ? Math.min((float) w / Core.WIDTH, (float) h / Core.HEIGHT) : k;
        int dw = Math.round(Core.WIDTH * s), dh = Math.round(Core.HEIGHT * s), x = (w - dw) / 2, y = (h - dh) / 2;
        return new Rect(x, y, x + dw, y + dh);
    }

    private final class Painter extends Thread {
        private final SurfaceHolder holder;
        private final Bitmap bitmap = Bitmap.createBitmap(Core.WIDTH, Core.HEIGHT, Bitmap.Config.RGB_565);
        private final Paint sharp = new Paint(); // no smoothing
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
                synchronized (picture) { picture.rewind(); bitmap.copyPixelsFromBuffer(picture); }
                Canvas c = holder.lockCanvas();
                if (c == null) continue;
                try {
                    c.drawColor(Color.BLACK);
                    c.drawBitmap(bitmap, null, place(c.getWidth(), c.getHeight(), mode), sharp);
                } finally { holder.unlockCanvasAndPost(c); }
            }
        }
    }
}
