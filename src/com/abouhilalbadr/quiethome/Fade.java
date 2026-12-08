package com.abouhilalbadr.quiethome;

import android.os.SystemClock;
import android.view.Choreographer;

// A fade that always plays. Android's own animators follow the TV's "animator duration scale", and
// many people set that to 0 to make a slow TV feel faster, which turns every animation into a jump.
// This one counts real time, frame by frame.
final class Fade {
    interface Step { void at(float t); } // t goes from 0 to 1, eased

    static void run(final long ms, final Step step) {
        final long start = SystemClock.uptimeMillis();
        step.at(0f);
        Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
            @Override public void doFrame(long frameTimeNanos) {
                float t = Math.min(1f, (SystemClock.uptimeMillis() - start) / (float) ms);
                step.at(t * t * (3 - 2 * t));
                if (t < 1f) Choreographer.getInstance().postFrameCallback(this);
            }
        });
    }

    private Fade() {}
}
