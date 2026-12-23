package io.github.localledger.ui;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

/**
 * A very small, optional bob for the coin-cat companion. It only moves a
 * view; it never changes ledger data or starts any background work.
 */
final class CatMotion {
    private CatMotion() {
    }

    static ObjectAnimator start(View view) {
        if (view == null) return null;
        stop(view);
        if (!ThemeManager.isCoinAnimationEnabled(view.getContext())
                || !ThemeManager.systemAnimationsEnabled()) return null;
        float distance = view.getResources().getDisplayMetrics().density * 4f;
        ObjectAnimator animator = ObjectAnimator.ofFloat(
                view, View.TRANSLATION_Y, 0f, -distance, 0f);
        animator.setDuration(2400L);
        animator.setRepeatCount(ValueAnimator.INFINITE);
        animator.setRepeatMode(ValueAnimator.RESTART);
        animator.setInterpolator(new AccelerateDecelerateInterpolator());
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
    }
}
