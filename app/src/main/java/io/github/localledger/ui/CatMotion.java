package io.github.localledger.ui;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Optional, foreground-only coin spin. It never touches ledger data or starts work. */
final class CatMotion {
    private static final long SPIN_DURATION_MS = 5000L;

    private CatMotion() {
    }

    static ObjectAnimator start(View view) {
        if (!(view instanceof CoinView)) return null;
        stop(view);
        if (!ThemeManager.isCoinAnimationEnabled(view.getContext())
                || !ThemeManager.systemAnimationsEnabled()) return null;
        CoinView coin = (CoinView) view;
        ObjectAnimator animator = ObjectAnimator.ofFloat(coin, "spinAngle", 0f, 360f);
        animator.setDuration(SPIN_DURATION_MS);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setRepeatMode(ValueAnimator.RESTART);
        animator.setInterpolator(new LinearInterpolator());
        view.setTag(animator);
        animator.start();
        return animator;
    }

    static void stop(View view) {
        if (view == null) return;
        Object running = view.getTag();
        if (running instanceof ObjectAnimator) {
            ((ObjectAnimator) running).cancel();
        }
        view.setTag(null);
        view.setTranslationY(0f);
        if (view instanceof CoinView) ((CoinView) view).setSpinAngle(0f);
    }
}
