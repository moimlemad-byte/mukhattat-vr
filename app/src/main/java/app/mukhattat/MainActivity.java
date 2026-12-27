package app.mukhattat;
import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.JavascriptInterface;
import android.widget.FrameLayout;
public class MainActivity extends Activity {
  private WebView web, win;
  private FrameLayout root;
  private boolean open;
  class Bridge {
    @JavascriptInterface public void open(final String url) { runOnUiThread(() -> {
      open = !url.isEmpty();
      win.loadUrl(open ? url : "about:blank");
      if (!open) win.setVisibility(View.GONE);
    }); }
    @JavascriptInterface public void dim(final float light) { runOnUiThread(() ->
      win.setForeground(new android.graphics.drawable.ColorDrawable(android.graphics.Color.argb((int) ((1 - light) * 255), 0, 0, 0)))); }
    @JavascriptInterface public void place(final boolean show, final float x, final float y, final float w, final float clip) { runOnUiThread(() -> {
      win.setVisibility(open && show ? View.VISIBLE : View.GONE);
      if (win.getWidth() == 0) { if (open && show) win.setVisibility(View.VISIBLE); return; }
      float s = w * root.getWidth() / win.getWidth();
      win.setScaleX(s); win.setScaleY(s);
      win.setTranslationX(x * root.getWidth() - win.getWidth() / 2f);
      win.setTranslationY(y * root.getHeight() - win.getHeight() / 2f);
      int bottom = (int) ((clip - y) * root.getHeight() / s + win.getHeight() / 2f);
      win.setClipBounds(new android.graphics.Rect(0, 0, win.getWidth(), Math.max(0, Math.min(win.getHeight(), bottom))));
    }); }
  }
  @Override public void onBackPressed() {
    if (!open) { super.onBackPressed(); return; }
    if (win.canGoBack()) win.goBack(); else web.evaluateJavascript("closeWin()", null);
  }
  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    web = new WebView(this);
    web.getSettings().setJavaScriptEnabled(true);
    web.addJavascriptInterface(new Bridge(), "A");
    win = new WebView(this);
    win.getSettings().setJavaScriptEnabled(true);
    win.getSettings().setDomStorageEnabled(true);
    win.setWebViewClient(new WebViewClient());
    win.setVisibility(View.GONE);
    root = new FrameLayout(this);
    root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
    root.addView(web);
    int sw = getResources().getDisplayMetrics().widthPixels, sh = getResources().getDisplayMetrics().heightPixels;
    root.addView(win, new FrameLayout.LayoutParams(Math.max(sw, sh) * 6 / 10, Math.min(sw, sh) * 7 / 10));
    setContentView(root);
    web.loadUrl("file:///android_asset/index.html");
  }
  @Override public void onWindowFocusChanged(boolean f) {
    super.onWindowFocusChanged(f);
    if (f) web.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
  }
  @Override protected void onPause() { super.onPause(); web.onPause(); web.pauseTimers(); }
  @Override protected void onResume() { super.onResume(); web.onResume(); web.resumeTimers(); }
}