package com.growup.launcher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A PDF, a page at a time, at the screen's width: ◂ ▸ turn pages, ▴ ▾ move down the page, OK zooms to twice
 * the size (and back). Where you were is kept for next time.
 */
public class PdfActivity extends Activity {
    private PdfRenderer pdf;
    private ParcelFileDescriptor fd;
    private int page, zoom = 1;
    private String key;
    private ImageView img;
    private TextView foot;
    private ScrollView scroll;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService printer = Executors.newSingleThreadExecutor();
    private volatile int wanted;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Contrast.install(this);
        String uri = getIntent().getStringExtra("uri");
        key = "pdf_" + (uri == null ? "" : Integer.toHexString(uri.hashCode()));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        TextView head = new TextView(this);
        head.setText("◂ BACK   " + (getIntent().getStringExtra("title") == null ? "" : getIntent().getStringExtra("title")));
        head.setTypeface(Fonts.mono(this));
        head.setTextColor(0xFF111111);
        head.setSingleLine(true);
        head.setPadding(24, 16, 24, 10);
        head.setOnClickListener(v -> finish());
        root.addView(head);
        scroll = new ScrollView(this);
        scroll.setFocusable(false);
        FrameLayout fr = new FrameLayout(this);
        img = new ImageView(this);
        img.setAdjustViewBounds(true);
        img.setScaleType(ImageView.ScaleType.FIT_START);
        fr.addView(img, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.addView(fr);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        foot = new TextView(this);
        foot.setTypeface(Fonts.mono(this));
        foot.setTextColor(0xFF777777);
        foot.setTextSize(11);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, 8, 0, 12);
        root.addView(foot);
        setContentView(root);
        root.setFocusable(true);
        root.requestFocus();
        try {
            fd = getContentResolver().openFileDescriptor(Uri.parse(uri), "r");
            pdf = new PdfRenderer(fd);
            page = Math.max(0, Math.min(pdf.getPageCount() - 1, getSharedPreferences("pdf", MODE_PRIVATE).getInt(key, 0)));
            show();
        } catch (Exception e) {
            foot.setText("Couldn't open this PDF.");
        }
    }

    @Override protected void onDestroy() {
        printer.shutdownNow();
        synchronized (this) {
            try { if (pdf != null) pdf.close(); } catch (Exception ignored) {}
            try { if (fd != null) fd.close(); } catch (Exception ignored) {}
            pdf = null;
        }
        super.onDestroy();
    }

    private void show() {
        if (pdf == null) return;
        getSharedPreferences("pdf", MODE_PRIVATE).edit().putInt(key, page).apply();
        foot.setText("page " + (page + 1) + " of " + pdf.getPageCount() + "  ·  ◂ ▸ turn  ·  ▴ ▾ move  ·  OK " + (zoom == 1 ? "zoom" : "fit"));
        final int want = ++wanted, pg = page, z = zoom;
        final int w = getResources().getDisplayMetrics().widthPixels * z;
        printer.execute(() -> {
            if (want != wanted) return;
            Bitmap b;
            synchronized (this) {
                if (pdf == null) return;
                PdfRenderer.Page p = pdf.openPage(pg);
                int hh = Math.max(1, Math.round(w * p.getHeight() / (float) p.getWidth()));
                b = Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888);
                b.eraseColor(Color.WHITE);
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                p.close();
            }
            final Bitmap fb = b;
            h.post(() -> {
                if (want != wanted) return;
                if (z == 1) {
                    img.setScaleType(ImageView.ScaleType.FIT_START);
                    img.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                } else {
                    img.setScaleType(ImageView.ScaleType.CENTER);
                    img.setLayoutParams(new FrameLayout.LayoutParams(fb.getWidth(), fb.getHeight()));
                }
                img.setImageBitmap(fb);
                img.setTranslationX(0);
                scroll.scrollTo(0, 0);
            });
        });
    }

    @Override public boolean onKeyDown(int k, KeyEvent e) {
        if (pdf == null) return super.onKeyDown(k, e);
        int step = scroll.getHeight() * 3 / 4;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (zoom > 1 && img.getTranslationX() > -(img.getWidth() - scroll.getWidth())) {
                    img.setTranslationX(Math.max(-(img.getWidth() - scroll.getWidth()), img.getTranslationX() - scroll.getWidth() / 2f));
                    return true;
                }
                if (page < pdf.getPageCount() - 1) { page++; show(); }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (zoom > 1 && img.getTranslationX() < 0) {
                    img.setTranslationX(Math.min(0, img.getTranslationX() + scroll.getWidth() / 2f));
                    return true;
                }
                if (page > 0) { page--; show(); }
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (scroll.getScrollY() + scroll.getHeight() >= scroll.getChildAt(0).getHeight() - 2) {
                    if (page < pdf.getPageCount() - 1) { page++; show(); }
                } else scroll.smoothScrollBy(0, step);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (scroll.getScrollY() == 0) { if (page > 0) { page--; show(); h.postDelayed(() -> scroll.fullScroll(View.FOCUS_DOWN), 300); } }
                else scroll.smoothScrollBy(0, -step);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                zoom = zoom == 1 ? 2 : 1;
                show();
                return true;
        }
        return super.onKeyDown(k, e);
    }
}
