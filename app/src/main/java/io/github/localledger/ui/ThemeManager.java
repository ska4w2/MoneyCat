package io.github.localledger.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;

/** Local-only look-and-feel preferences. No ledger data lives here. */
public final class ThemeManager {
    private static final String PREFS = "moneycat_ui";
    private static final String KEY_NIGHT = "night_mode";
    private static final String KEY_ANIMATED = "coin_cat_animated";

    private ThemeManager() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isNight(Context context) {
        return prefs(context).getBoolean(KEY_NIGHT, false);
    }

    public static void apply(Context context) {
        AppCompatDelegate.setDefaultNightMode(isNight(context)
                ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
    }

    /** Recreates the foreground screen using the already-approved night/day palette. */
    public static void setNight(AppCompatActivity activity, boolean night) {
        prefs(activity).edit().putBoolean(KEY_NIGHT, night).apply();
        AppCompatDelegate.setDefaultNightMode(night
                ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
    }

    public static boolean isCoinAnimationEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ANIMATED, true);
    }

    public static void setCoinAnimationEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ANIMATED, enabled).apply();
    }

    public static boolean systemAnimationsEnabled() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled();
    }
}
