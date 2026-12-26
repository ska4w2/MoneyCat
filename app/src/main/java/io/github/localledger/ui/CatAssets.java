package io.github.localledger.ui;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.util.LruCache;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import java.io.InputStream;

import io.github.localledger.R;

/** Loads the personal day/night cat sprites from local-only assets. */
public final class CatAssets {
    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(6 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    private CatAssets() {
    }

    public static void load(ImageView view, String name) {
        if (view == null) return;
        Context context = view.getContext();
        boolean night = ThemeManager.isNight(context);
        String theme = night ? "night" : "day";
        String asset = "cats/" + theme + "/" + CatArt.assetFile(name);
        try {
            Bitmap bitmap = CACHE.get(asset);
            if (bitmap == null) {
                AssetManager manager = context.getAssets();
                try (InputStream stream = manager.open(asset)) {
                    bitmap = BitmapFactory.decodeStream(stream);
                }
                if (bitmap != null) CACHE.put(asset, bitmap);
            }
            if (bitmap == null) return;
            BitmapDrawable drawable = new BitmapDrawable(context.getResources(), bitmap);
            drawable.setFilterBitmap(false);
            drawable.setAntiAlias(false);
            drawable.setDither(false);
            view.setImageDrawable(drawable);
            // The supplied night alert bubble is see-through; give it the
            // same small warm sticker backing approved in the static preview.
            if (night && "alert".equals(name)) {
                view.setBackgroundResource(R.drawable.bg_cat_sticker);
                view.setPadding(dp(context, 2), dp(context, 2), dp(context, 2), dp(context, 2));
            } else {
                view.setBackground(null);
                view.setPadding(0, 0, 0, 0);
            }
        } catch (Exception ignored) {
            // A missing optional local asset must never crash the ledger.
        }
    }

    public static Bitmap bitmap(Context context, String name) {
        boolean night = ThemeManager.isNight(context);
        String asset = "cats/" + (night ? "night" : "day") + "/" + CatArt.assetFile(name);
        Bitmap cached = CACHE.get(asset);
        if (cached != null) return cached;
        try (InputStream stream = context.getAssets().open(asset)) {
            Bitmap bitmap = BitmapFactory.decodeStream(stream);
            if (bitmap != null) CACHE.put(asset, bitmap);
            return bitmap;
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * Puts a small cat above an existing empty-state message. The width is
     * fixed in dp and the height follows the supplied sprite's aspect ratio.
     */
    public static void setCompoundDrawableTop(TextView view, String name) {
        if (view == null) return;
        Bitmap bitmap = bitmap(view.getContext(), name);
        if (bitmap == null || bitmap.getWidth() <= 0) return;
        int width = dp(view.getContext(), 64);
        int height = Math.round(width * (bitmap.getHeight() / (float) bitmap.getWidth()));
        BitmapDrawable drawable = new BitmapDrawable(view.getResources(), bitmap);
        drawable.setFilterBitmap(false);
        drawable.setAntiAlias(false);
        drawable.setBounds(0, 0, width, height);
        view.setCompoundDrawables(null, drawable, null, null);
        view.setCompoundDrawablePadding(dp(view.getContext(), 10));
    }

    private static int dp(Context context, int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }
}
