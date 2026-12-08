package com.abouhilalbadr.quiethome;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.service.dreams.DreamService;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.io.File;
import java.util.List;
import java.util.Random;

// The screensaver: one public-domain painting at a time, filling the screen, with no text or clock on
// top. A new painting fades in every painting_minutes. Any button wakes the TV; the home screen then
// fades in from the same painting.
public class ArtDream extends DreamService {
    private static final int FADE_MS = 1500;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private List<ArtStore.Painting> all;
    private ImageView front, back;
    private int width, height;
    private volatile boolean running;
    private Thread worker;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false); // any button ends the screensaver
        setFullscreen(true);
        setScreenBright(true);

        width = getResources().getDisplayMetrics().widthPixels;
        height = getResources().getDisplayMetrics().heightPixels;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        back = picture();
        front = picture();
        root.addView(back);
        root.addView(front);
        setContentView(root);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        all = ArtStore.list(this);
        final long every = 60_000L * Math.max(1, Math.min(60, Conf.load(this).number("painting_minutes", 3)));
        running = true;
        worker = new Thread(() -> {
            ArtStore.trim(this); // drop pictures an update took off the list
            boolean first = true;
            while (running) {
                ArtStore.Painting p = pick(first);
                java.io.File f = p == null ? null : ArtStore.file(this, p);
                final Bitmap b = f == null || !f.isFile() ? null : ArtStore.decode(f, width, height);
                if (b != null) {
                    final ArtStore.Painting shown = p;
                    final boolean fade = !first;
                    ui.post(() -> show(shown, b, fade));
                }
                first = false;
                try { Thread.sleep(every); } catch (InterruptedException e) { return; }
            }
        }, "paintings");
        worker.start();
    }

    // First the painting the screensaver showed last, so something is on screen at once. Then a new one
    // from the internet; offline, one already on the TV.
    private ArtStore.Painting pick(boolean first) {
        if (all.isEmpty()) return null;
        if (first) {
            File f = ArtStore.currentFile(this);
            if (f != null) for (ArtStore.Painting p : all) if (ArtStore.file(this, p).equals(f)) return p;
        }
        int w = width <= 1280 ? 1280 : 1920;
        for (int i = 0; i < 3 && running; i++) {
            ArtStore.Painting p = all.get(random.nextInt(all.size()));
            if (ArtStore.download(this, p, w) != null) return p;
        }
        List<ArtStore.Painting> kept = ArtStore.kept(this, all);
        return kept.isEmpty() ? null : kept.get(random.nextInt(kept.size()));
    }

    // Fades the new painting in over the old one.
    private void show(ArtStore.Painting p, Bitmap b, boolean fade) {
        if (!running) return;
        ArtStore.setCurrent(this, p);
        final ImageView incoming = back, outgoing = front;
        incoming.setImageBitmap(b);
        incoming.setAlpha(0f);
        incoming.bringToFront();
        front = incoming;
        back = outgoing;
        Fade.run(fade ? FADE_MS : 400, t -> {
            incoming.setAlpha(t);
            if (t >= 1f) outgoing.setImageDrawable(null); // only one painting held once the fade is done
        });
    }

    // The button that ends the screensaver: note the time before the home screen comes back, so it
    // knows to fade in. When the screensaver ends on its own (the TV goes to sleep), there is no fade.
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) ArtStore.markWoke(this);
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        ArtStore.markWoke(this);
        return super.dispatchGenericMotionEvent(event);
    }

    @Override
    public void onDreamingStopped() {
        running = false;
        if (worker != null) worker.interrupt();
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        running = false;
        if (worker != null) worker.interrupt();
        ui.removeCallbacksAndMessages(null);
        super.onDetachedFromWindow();
    }

    private ImageView picture() {
        ImageView v = new ImageView(this);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setLayoutParams(new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        return v;
    }
}
