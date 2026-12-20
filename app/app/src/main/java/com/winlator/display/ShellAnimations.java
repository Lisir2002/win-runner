package com.winlator.display;

import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** 壳层与 GL 容器共用的轻量过渡参数。 */
final class ShellAnimations {
    static final long ENTER_MS = 200;
    static final long EXIT_MS = 170;
    private static final DecelerateInterpolator DECELERATE = new DecelerateInterpolator(1.6f);

    private ShellAnimations() {}

    static void enter(View view) {
        if (view == null) return;
        view.animate().cancel();
        view.setAlpha(0f);
        view.setScaleX(0.975f);
        view.setScaleY(0.975f);
        view.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(ENTER_MS)
                .setInterpolator(DECELERATE)
                .start();
    }

    static void minimize(View view) {
        if (view == null) return;
        view.animate().cancel();
        view.animate()
                .alpha(0f)
                .scaleX(0.955f)
                .scaleY(0.955f)
                .setDuration(EXIT_MS)
                .setInterpolator(DECELERATE)
                .start();
    }

    static void reset(View view) {
        if (view == null) return;
        view.animate().cancel();
        view.setAlpha(1f);
        view.setScaleX(1f);
        view.setScaleY(1f);
    }

    static void popIn(View view) {
        if (view == null) return;
        view.animate().cancel();
        view.setAlpha(0f);
        view.setScaleX(0.96f);
        view.setScaleY(0.96f);
        view.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(ENTER_MS)
                .setInterpolator(DECELERATE)
                .start();
    }
}
