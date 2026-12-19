package com.glossy.launcher;

import android.annotation.TargetApi;
import android.app.Activity;
import android.app.Application;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;

/** Snow GIF behind the engine's own screens + glass panels, and the Glossy UI overlay on top. */
public final class GlossyLook implements Application.ActivityLifecycleCallbacks {
    private static final String TAG_BG = "glossy_bg";
    private static final String TAG_DIM = "glossy_dim";
    private static final int PANEL_ALPHA = 120;
    private final Handler handler = new Handler(Looper.getMainLooper());

    public static void install(Application app) {
        app.registerActivityLifecycleCallbacks(new GlossyLook());
    }

    private static boolean wanted(Activity a) {
        return a.getClass().getSimpleName().equals("LauncherActivity");
    }

    @Override public void onActivityResumed(Activity a) {
        if (!wanted(a) || Build.VERSION.SDK_INT < 28) return;
        ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
        if (decor.findViewWithTag(TAG_BG) == null) addBackground(a, decor);
        glassify(decor);
        try { GlossyUi.attach(a, decor); } catch (Throwable ignored) { }
    }

    @TargetApi(28)
    private void addBackground(Activity a, final ViewGroup decor) {
        try {
            ImageView iv = new ImageView(a);
            iv.setTag(TAG_BG);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Drawable d = ImageDecoder.decodeDrawable(ImageDecoder.createSource(a.getAssets(), "glossy_bg.gif"), (dec, info, src) -> { if (info.getSize().getWidth() > 720) dec.setTargetSampleSize(2); });
            iv.setImageDrawable(d);
            if (d instanceof AnimatedImageDrawable) {
                AnimatedImageDrawable ad = (AnimatedImageDrawable) d;
                ad.setRepeatCount(AnimatedImageDrawable.REPEAT_INFINITE);
                ad.start();
            }
            View dim = new View(a);
            dim.setTag(TAG_DIM);
            dim.setBackgroundColor(0x55000000);
            decor.addView(iv, 0, new FrameLayout.LayoutParams(-1, -1));
            decor.addView(dim, 1, new FrameLayout.LayoutParams(-1, -1));
            decor.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
                private boolean pending;
                @Override public void onGlobalLayout() {
                    if (pending) return;
                    pending = true;
                    handler.postDelayed(new Runnable() {
                        @Override public void run() { pending = false; glassify(decor); }
                    }, 200);
                }
            });
        } catch (Throwable ignored) { }
    }

    private static void glassify(View v) {
        if (v instanceof SurfaceView || v instanceof TextureView) return;
        Object tag = v.getTag();
        if (TAG_BG.equals(tag) || TAG_DIM.equals(tag)
                || GlossyUi.TAG.equals(tag) || GlossyUi.TAG_FAB.equals(tag)) return;
        Drawable bg = v.getBackground();
        if (bg != null) {
            try { bg.mutate().setAlpha(PANEL_ALPHA); } catch (Throwable ignored) { }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) glassify(g.getChildAt(i));
        }
    }

    @Override public void onActivityCreated(Activity a, Bundle b) { }
    @Override public void onActivityStarted(Activity a) { }
    @Override public void onActivityPaused(Activity a) { }
    @Override public void onActivityStopped(Activity a) { }
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
    @Override public void onActivityDestroyed(Activity a) { }
}
