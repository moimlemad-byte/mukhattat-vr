package app.mukhattat;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;

/** A transparent, native Android overlay containing one ordinary mobile WebView. */
final class YouTubeFloatingWindow {
  private final Activity activity;
  private final FrameLayout root;
  private final Runnable onClosed;
  private FrameLayout overlay, page;
  private LinearLayout stack, toolbar, handleRow;
  private WebView web;
  private View customView;
  private WebChromeClient.CustomViewCallback customViewCallback;
  private boolean open, landscapePage;
  private int pageWidthDp = 270, pageHeightDp = 430, minWidthDp = 210;
  private float dragX, dragY, startX, startY;

  YouTubeFloatingWindow(Activity activity, FrameLayout root, Runnable onClosed) {
    this.activity = activity;
    this.root = root;
    this.onClosed = onClosed;
  }

  boolean isOpen() { return open; }

  void show() {
    if (open) return;
    open = true;
    overlay = new FrameLayout(activity);
    overlay.setClipChildren(false);
    overlay.setClipToPadding(false);
    overlay.setBackgroundColor(Color.TRANSPARENT);

    stack = new LinearLayout(activity);
    stack.setOrientation(LinearLayout.VERTICAL);
    stack.setGravity(Gravity.CENTER_HORIZONTAL);
    stack.setClipChildren(false);
    stack.setClipToPadding(false);
    overlay.addView(stack, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

    page = new FrameLayout(activity);
    page.setBackground(roundRect(Color.WHITE, 22, 0x22000000, 1));
    page.setElevation(dp(16));
    page.setClipToOutline(true);
    web = new WebView(activity);
    web.setBackgroundColor(Color.WHITE);
    WebSettings settings = web.getSettings();
    settings.setJavaScriptEnabled(true);
    settings.setDomStorageEnabled(true);
    settings.setDatabaseEnabled(true);
    settings.setLoadWithOverviewMode(true);
    settings.setUseWideViewPort(true);
    settings.setMediaPlaybackRequiresUserGesture(false);
    settings.setSupportZoom(true);
    settings.setBuiltInZoomControls(false);
    settings.setDisplayZoomControls(false);
    CookieManager.getInstance().setAcceptCookie(true);
    CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
    web.setWebViewClient(new WebViewClient());
    web.setWebChromeClient(new WebChromeClient() {
      @Override public void onShowCustomView(View view, CustomViewCallback callback) {
        if (!open) { callback.onCustomViewHidden(); return; }
        customView = view;
        customViewCallback = callback;
        stack.setVisibility(View.GONE);
        overlay.addView(view, new FrameLayout.LayoutParams(-1, -1));
      }
      @Override public void onHideCustomView() { exitFullscreen(); }
    });
    page.addView(web, new FrameLayout.LayoutParams(-1, -1));
    stack.addView(page, new LinearLayout.LayoutParams(dp(pageWidthDp), dp(pageHeightDp)));
    web.loadUrl("https://m.youtube.com/");

    toolbar = new LinearLayout(activity);
    toolbar.setOrientation(LinearLayout.HORIZONTAL);
    toolbar.setGravity(Gravity.CENTER);
    toolbar.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
    GradientDrawable glass = roundRect(0xA91A2027, 28, 0x55FFFFFF, 1);
    toolbar.setBackground(glass);
    toolbar.setElevation(dp(9));
    LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(dp(pageWidthDp), dp(48));
    tp.topMargin = dp(8);
    stack.addView(toolbar, tp);
    addTool(R.drawable.ic_yw_plus, "تكبير الصفحة", () -> { if (web != null) web.zoomIn(); });
    addTool(R.drawable.ic_yw_minus, "تصغير الصفحة", () -> { if (web != null) web.zoomOut(); });
    addTool(R.drawable.ic_yw_rotate, "تبديل طولي وعرضي", this::toggleOrientation);
    addTool(R.drawable.ic_yw_search, "بحث", this::focusSearch);
    addTool(R.drawable.ic_yw_forward, "التالي", () -> { if (web != null && web.canGoForward()) web.goForward(); });

    handleRow = new LinearLayout(activity);
    handleRow.setGravity(Gravity.CENTER);
    handleRow.setOrientation(LinearLayout.HORIZONTAL);
    handleRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
    LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-2, dp(30));
    hp.topMargin = dp(5);
    stack.addView(handleRow, hp);
    ImageButton close = iconButton(R.drawable.ic_yw_close, "إغلاق يوتيوب");
    close.setBackground(roundRect(0xBB252A30, 50, 0x55FFFFFF, 1));
    LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(dp(28), dp(28));
    cp.rightMargin = dp(12);
    handleRow.addView(close, cp);
    close.setOnClickListener(v -> close());
    View grip = new View(activity);
    GradientDrawable gripBg = roundRect(0xF2FFFFFF, 50, 0x00FFFFFF, 0);
    grip.setBackground(gripBg);
    LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(dp(92), dp(5));
    handleRow.addView(grip, gp);
    handleRow.setOnTouchListener(this::dragWindow);

    root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
    overlay.bringToFront();
    overlay.post(this::fitToScreen);
  }

  private void addTool(int icon, String description, Runnable action) {
    ImageButton b = iconButton(icon, description);
    toolbar.addView(b, new LinearLayout.LayoutParams(0, dp(46), 1f));
    b.setOnClickListener(v -> action.run());
  }

  private ImageButton iconButton(int icon, String description) {
    ImageButton b = new ImageButton(activity);
    b.setImageResource(icon);
    b.setColorFilter(Color.WHITE);
    b.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
    b.setPadding(dp(11), dp(11), dp(11), dp(11));
    b.setBackgroundColor(Color.TRANSPARENT);
    b.setContentDescription(description);
    b.setFocusable(true);
    return b;
  }

  private void toggleOrientation() {
    landscapePage = !landscapePage;
    pageWidthDp = landscapePage ? 420 : 270;
    pageHeightDp = landscapePage ? 260 : 430;
    fitToScreen();
  }

  private void fitToScreen() {
    if (!open || root == null || page == null || root.getWidth() == 0 || root.getHeight() == 0) return;
    int safeW = Math.max(dp(180), root.getWidth() - dp(32));
    int safeH = Math.max(dp(160), root.getHeight() - dp(56));
    int w = Math.min(dp(pageWidthDp), safeW);
    int h = Math.min(dp(pageHeightDp), Math.max(dp(120), safeH - dp(92)));
    ViewGroup.LayoutParams pp = page.getLayoutParams();
    pp.width = w; pp.height = h; page.setLayoutParams(pp);
    ViewGroup.LayoutParams t = toolbar.getLayoutParams();
    t.width = w; toolbar.setLayoutParams(t);
    stack.measure(View.MeasureSpec.makeMeasureSpec(safeW, View.MeasureSpec.AT_MOST),
        View.MeasureSpec.makeMeasureSpec(safeH, View.MeasureSpec.AT_MOST));
    float x = Math.max(0, Math.min(root.getWidth() - stack.getMeasuredWidth(), stack.getX()));
    float y = Math.max(0, Math.min(root.getHeight() - stack.getMeasuredHeight(), stack.getY()));
    stack.setX(x); stack.setY(y);
  }

  private void focusSearch() {
    if (web == null) return;
    web.requestFocus();
    web.evaluateJavascript("(function(){var e=document.querySelector('input[name=search_query],input[placeholder*=Search],input[type=search]');if(e){e.focus();e.click();}})();", null);
  }

  private boolean dragWindow(View v, MotionEvent e) {
    if (stack == null || root == null) return false;
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        startX = e.getRawX(); startY = e.getRawY();
        dragX = stack.getX(); dragY = stack.getY();
        return true;
      case MotionEvent.ACTION_MOVE:
        float nx = dragX + e.getRawX() - startX;
        float ny = dragY + e.getRawY() - startY;
        float minX = -stack.getLeft();
        float maxX = root.getWidth() - stack.getRight();
        float minY = -stack.getTop();
        float maxY = root.getHeight() - stack.getBottom();
        stack.setX(Math.max(minX, Math.min(maxX, nx)));
        stack.setY(Math.max(minY, Math.min(maxY, ny)));
        return true;
      case MotionEvent.ACTION_UP:
      case MotionEvent.ACTION_CANCEL:
        return true;
    }
    return false;
  }

  private void exitFullscreen() {
    if (customView != null && overlay != null) {
      overlay.removeView(customView);
      customView = null;
      stack.setVisibility(View.VISIBLE);
      if (customViewCallback != null) customViewCallback.onCustomViewHidden();
      customViewCallback = null;
      fitToScreen();
    }
  }

  void close() {
    if (!open) return;
    open = false;
    exitFullscreen();
    if (web != null) {
      try {
        web.evaluateJavascript("document.querySelectorAll('video').forEach(function(v){v.pause();v.removeAttribute('src');v.load();});", null);
        web.stopLoading();
        web.onPause();
        web.loadUrl("about:blank");
        web.removeAllViews();
        web.destroy();
      } catch (Exception ignored) {}
      web = null;
    }
    if (overlay != null) {
      root.removeView(overlay);
      overlay = null;
    }
    stack = null; page = null; toolbar = null; handleRow = null;
    if (onClosed != null) onClosed.run();
  }

  private GradientDrawable roundRect(int color, float radiusDp, int strokeColor, int strokeDp) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(radiusDp));
    if (strokeDp > 0) d.setStroke(dp(strokeDp), strokeColor);
    return d;
  }

  private int dp(float value) {
    return (int)(value * activity.getResources().getDisplayMetrics().density + 0.5f);
  }
}
