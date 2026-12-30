package app.mukhattat;

import android.app.Activity;
import android.app.Presentation;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.graphics.SurfaceTexture;
import android.os.Bundle;
import android.os.SystemClock;
import android.net.Uri;
import android.util.Log;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.ViewGroup;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

/**
 * YouTube WebView hosted on an app-owned VirtualDisplay/Presentation.
 * Its output Surface is backed by the renderer's SurfaceTexture (GL_TEXTURE_EXTERNAL_OES).
 */
public final class YoutubeVirtualDisplay implements AutoCloseable {
    public static final int WIDTH = 1280;
    public static final int HEIGHT = 720;

    private final Activity activity;
    private final Surface surface;
    private final VirtualDisplay virtualDisplay;
    private final YoutubePresentation presentation;
    private boolean closed;

    public YoutubeVirtualDisplay(Activity activity, SurfaceTexture texture) {
        this.activity = activity;
        texture.setDefaultBufferSize(WIDTH, HEIGHT);
        surface = new Surface(texture);
        DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        DisplayManager manager = (DisplayManager) activity.getSystemService(Context.DISPLAY_SERVICE);
        virtualDisplay = manager.createVirtualDisplay(
            "Mukhattat-YouTube", WIDTH, HEIGHT, metrics.densityDpi, surface,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION |
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
            null, null);
        if (virtualDisplay == null) {
            surface.release();
            throw new IllegalStateException("تعذر إنشاء شاشة YouTube الافتراضية");
        }
        Log.i("MukhattatVR", "YouTube VirtualDisplay configured: " + WIDTH + "x" + HEIGHT + " @ " + metrics.densityDpi + "dpi");
        presentation = new YoutubePresentation(activity, virtualDisplay.getDisplay());
        presentation.show();
    }

    public boolean canGoBack() {
        WebView view = presentation.webView;
        return !closed && view != null && view.canGoBack();
    }

    public void goBack() {
        WebView view = presentation.webView;
        if (!closed && view != null && view.canGoBack()) view.goBack();
    }

    public void search(String query) {
        WebView view = presentation.webView;
        if (closed || view == null || query == null || query.trim().isEmpty()) return;
        view.loadUrl("https://www.youtube.com/results?search_query=" + Uri.encode(query.trim()));
    }

    public void dispatchTouch(int action, float x, float y, long downTime) {
        WebView view = presentation.webView;
        if (closed || view == null) return;
        long now = SystemClock.uptimeMillis();
        float safeX = Math.max(0f, Math.min(WIDTH - 1f, x));
        float safeY = Math.max(0f, Math.min(HEIGHT - 1f, y));
        MotionEvent event = MotionEvent.obtain(downTime, now, action, safeX, safeY, 0);
        event.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
        if (action == MotionEvent.ACTION_DOWN) {
            view.requestFocus();
            Log.d("MukhattatVR", "YouTube touch DOWN " + safeX + "," + safeY);
        }
        long dispatchStart = System.nanoTime();
        view.dispatchTouchEvent(event);
        long dispatchMs = (System.nanoTime() - dispatchStart) / 1_000_000L;
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) Log.v("MukhattatVR", "YouTube touch " + action + " dispatch=" + dispatchMs + "ms");
        event.recycle();
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        WebView view = presentation.webView;
        if (view != null) {
            try {
                view.evaluateJavascript(
                    "document.querySelectorAll('video').forEach(v=>{try{v.pause();v.currentTime=v.currentTime;}catch(e){}})",
                    null);
                view.stopLoading();
                view.onPause();
                view.loadUrl("about:blank");
                view.removeAllViews();
                view.destroy();
            } catch (Throwable ignored) { }
            presentation.webView = null;
        }
        try { presentation.dismiss(); } catch (Throwable ignored) { }
        virtualDisplay.release();
        surface.release();
    }

    private static final class YoutubePresentation extends Presentation {
        WebView webView;

        YoutubePresentation(Context context, Display display) {
            super(context, display);
        }

        @Override protected void onCreate(Bundle state) {
            super.onCreate(state);
            FrameLayout root = new FrameLayout(getContext());
            root.setBackgroundColor(0xff000000);
            webView = new WebView(getContext());
            webView.setBackgroundColor(0xff000000);
            webView.setFocusable(true);
            webView.setFocusableInTouchMode(true);
            WebSettings settings = webView.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(true);
            settings.setDatabaseEnabled(true);
            settings.setMediaPlaybackRequiresUserGesture(true);
            settings.setLoadWithOverviewMode(true);
            settings.setUseWideViewPort(true);
            settings.setSupportZoom(false);
            settings.setBuiltInZoomControls(false);
            webView.setWebViewClient(new WebViewClient());
            webView.setWebChromeClient(new WebChromeClient());
            root.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            setContentView(root);
            webView.requestFocus();
            webView.loadUrl("https://www.youtube.com/");
        }
    }
}
