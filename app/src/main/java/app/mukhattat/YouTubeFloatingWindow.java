package app.mukhattat;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;

/** One ordinary WebView anchored to a fixed yaw/pitch in the 360-degree room. */
final class YouTubeFloatingWindow {
  private final Activity activity;
  private final FrameLayout root;
  private final Runnable onClosed;
  private FrameLayout overlay, page;
  private FrameLayout stack;
  private LinearLayout toolbar, handleRow;
  private WebView web;
  private View customView;
  private WebChromeClient.CustomViewCallback customViewCallback;
  private ResizeArc resizeArc;
  private boolean open, landscapePage;
  private float cameraYaw, cameraPitch, anchorYaw, anchorPitch;
  private float baseScale = 1f, resizeStartScale, resizeDownX, resizeDownY;
  private float dragStartX, dragStartY, dragStartAnchorYaw, dragStartAnchorPitch;
  private boolean hasCamera, hasAnchor;
  private boolean cameraUpdatePosted;
  private int basePageWidth, basePageHeight;

  YouTubeFloatingWindow(Activity activity, FrameLayout root, Runnable onClosed) {
    this.activity = activity; this.root = root; this.onClosed = onClosed;
  }
  boolean isOpen() { return open; }

  void show() {
    if (open) return;
    open = true;
    if (hasCamera) { anchorYaw = cameraYaw; anchorPitch = cameraPitch; hasAnchor = true; }
    else hasAnchor = false;
    overlay = new FrameLayout(activity);
    overlay.setClipChildren(false); overlay.setClipToPadding(false);
    overlay.setBackgroundColor(Color.TRANSPARENT);
    stack = new FrameLayout(activity);
    stack.setClipChildren(false); stack.setClipToPadding(false);
    overlay.addView(stack, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

    page = new FrameLayout(activity);
    page.setBackground(roundRect(Color.WHITE, 22, 0x22000000, 1));
    page.setElevation(dp(16)); page.setClipToOutline(true);
    web = new WebView(activity); web.setBackgroundColor(Color.WHITE);
    WebSettings settings = web.getSettings();
    settings.setJavaScriptEnabled(true); settings.setDomStorageEnabled(true);
    settings.setDatabaseEnabled(true); settings.setLoadWithOverviewMode(true);
    settings.setUseWideViewPort(true); settings.setMediaPlaybackRequiresUserGesture(false);
    settings.setSupportZoom(true); settings.setBuiltInZoomControls(false);
    settings.setDisplayZoomControls(false);
    CookieManager.getInstance().setAcceptCookie(true);
    CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
    web.setWebViewClient(new WebViewClient());
    web.setWebChromeClient(new WebChromeClient() {
      @Override public void onShowCustomView(View view, CustomViewCallback callback) {
        if (!open) { callback.onCustomViewHidden(); return; }
        customView = view; customViewCallback = callback;
        stack.setVisibility(View.GONE);
        if (resizeArc != null) resizeArc.setVisibility(View.GONE);
        overlay.addView(view, new FrameLayout.LayoutParams(-1, -1));
      }
      @Override public void onHideCustomView() { exitFullscreen(); }
    });
    page.addView(web, new FrameLayout.LayoutParams(-1, -1));
    stack.addView(page, new FrameLayout.LayoutParams(dp(200), dp(300), Gravity.TOP | Gravity.LEFT));
    web.loadUrl("https://m.youtube.com/");

    toolbar = new LinearLayout(activity);
    toolbar.setOrientation(LinearLayout.HORIZONTAL); toolbar.setGravity(Gravity.CENTER);
    toolbar.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
    toolbar.setBackgroundColor(Color.TRANSPARENT);
    toolbar.setElevation(0f);
    FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(dp(220), dp(46), Gravity.TOP | Gravity.LEFT);
    tp.topMargin = dp(8); stack.addView(toolbar, tp);
    addTool(R.drawable.ic_yw_rotate, "تبديل طولي وعرضي", this::toggleOrientation);
    addTool(R.drawable.ic_yw_search, "بحث", this::focusSearch);
    addTool(R.drawable.ic_yw_forward, "التالي", () -> { if (web != null && web.canGoForward()) web.goForward(); });
    ImageButton recenter = iconButton(R.drawable.ic_toolbar_recenter, "توسيط النافذة");
    toolbar.addView(recenter, new LinearLayout.LayoutParams(dp(38), dp(44)));
    recenter.setOnClickListener(v -> recenterInRoom());

    handleRow = new LinearLayout(activity);
    handleRow.setGravity(Gravity.CENTER); handleRow.setOrientation(LinearLayout.HORIZONTAL);
    handleRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
    FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(-2, dp(32), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
    stack.addView(handleRow, hp);
    ImageButton close = iconButton(R.drawable.ic_yw_close, "إغلاق يوتيوب");
    close.setBackground(roundRect(0xFF343A40, 50, 0x00FFFFFF, 0));
    close.setPadding(dp(5), dp(5), dp(5), dp(5));
    handleRow.addView(close, new LinearLayout.LayoutParams(dp(28), dp(28)));
    close.setOnClickListener(v -> close());
    View grip = new View(activity);
    grip.setBackground(roundRect(0xF2FFFFFF, 50, 0x00FFFFFF, 0));
    LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(dp(92), dp(5));
    gp.leftMargin = dp(10); handleRow.addView(grip, gp);
    handleRow.setOnTouchListener(this::dragWindow);

    resizeArc = new ResizeArc();
    FrameLayout.LayoutParams rp = new FrameLayout.LayoutParams(dp(32), dp(32));
    stack.addView(resizeArc, rp);
    resizeArc.setOnTouchListener(this::resizeWindow);

    root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
    overlay.bringToFront();
    overlay.post(() -> {
      if (!open) return;
      updateBaseDimensions();
      stack.setPivotX(stack.getWidth() / 2f); stack.setPivotY(stack.getHeight() / 2f);
      baseScale = 1f; applyScale();
      if (!hasAnchor && hasCamera) { anchorYaw = cameraYaw; anchorPitch = cameraPitch; hasAnchor = true; }
      placeFromRoom();
    });
  }

  void updateCameraOrientation(float yaw, float pitch) {
    cameraYaw = yaw; cameraPitch = -pitch; hasCamera = true;
    if (!hasAnchor) { anchorYaw = yaw; anchorPitch = pitch; hasAnchor = true; }
    if (overlay == null || stack == null || !open || cameraUpdatePosted) return;
    cameraUpdatePosted = true;
    overlay.post(() -> { cameraUpdatePosted = false; placeFromRoom(); });
  }

  private void placeFromRoom() {
    if (!open || stack == null || overlay == null || stack.getWidth() == 0 || !hasAnchor) return;
    float focal = root.getWidth() * 0.5f / (float)Math.tan(Math.toRadians(37.5));
    float dx = wrapAngle(anchorYaw - cameraYaw);
    float dy = anchorPitch - cameraPitch;
    float x = Math.abs(dx) > 1.35f ? Math.signum(dx) * root.getWidth() * 4f : (float)Math.tan(dx) * focal;
    float y = Math.abs(dy) > 1.35f ? Math.signum(dy) * root.getHeight() * 4f : (float)Math.tan(dy) * focal;
    stack.setTranslationX(x);
    stack.setTranslationY(y);
    updateResizeArcPosition();
  }

  private void recenterInRoom() {
    anchorYaw = cameraYaw; anchorPitch = cameraPitch; hasAnchor = true;
    placeFromRoom();
  }

  private void updateBaseDimensions() {
    if (root.getWidth() <= 0 || root.getHeight() <= 0) return;
    float h = root.getHeight() * 0.68f;
    float w = landscapePage ? h * (16f / 9f) : h * 0.65f;
    basePageHeight = Math.max(dp(120), Math.round(h));
    basePageWidth = Math.max(dp(100), Math.round(w));
    int contentWidth = Math.max(dp(220), basePageWidth);
    int compositeWidth = contentWidth + dp(36);
    FrameLayout.LayoutParams pageLp = (FrameLayout.LayoutParams) page.getLayoutParams();
    pageLp.leftMargin = (compositeWidth - dp(36) - basePageWidth) / 2;
    pageLp.width = basePageWidth; pageLp.height = basePageHeight;
    page.setLayoutParams(pageLp);
    FrameLayout.LayoutParams toolbarLp = (FrameLayout.LayoutParams) toolbar.getLayoutParams();
    toolbarLp.width = contentWidth; toolbarLp.leftMargin = dp(18);
    toolbarLp.topMargin = basePageHeight + dp(8); toolbar.setLayoutParams(toolbarLp);
    FrameLayout.LayoutParams stackLp = (FrameLayout.LayoutParams) stack.getLayoutParams();
    stackLp.width = compositeWidth; stackLp.height = basePageHeight + dp(94);
    stack.setLayoutParams(stackLp);
    FrameLayout.LayoutParams handleLp = (FrameLayout.LayoutParams) handleRow.getLayoutParams();
    handleLp.topMargin = basePageHeight + dp(54); handleRow.setLayoutParams(handleLp);
    stack.post(() -> {
      stack.setPivotX(stack.getWidth() / 2f); stack.setPivotY(stack.getHeight() / 2f);
      placeFromRoom();
      updateResizeArcPosition();
    });
  }

  private void updateResizeArcPosition() {
    if (resizeArc == null || stack == null || root.getWidth() == 0) return;
    float pageLeft = (stack.getWidth() - dp(36) - page.getWidth()) * 0.5f;
    float left = pageLeft + page.getWidth() + dp(4);
    float top = page.getHeight() - dp(32);
    resizeArc.setX(left); resizeArc.setY(top);
  }

  private void addTool(int icon, String description, Runnable action) {
    ImageButton b = iconButton(icon, description);
    toolbar.addView(b, new LinearLayout.LayoutParams(0, dp(46), 1f));
    b.setOnClickListener(v -> action.run());
  }
  private ImageButton iconButton(int icon, String description) {
    ImageButton b = new ImageButton(activity);
    b.setImageResource(icon); b.setColorFilter(Color.WHITE);
    b.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
    b.setPadding(dp(12), dp(12), dp(12), dp(12));
    b.setBackgroundColor(Color.TRANSPARENT); b.setContentDescription(description);
    b.setFocusable(true); return b;
  }

  private void toggleOrientation() {
    landscapePage = !landscapePage;
    updateBaseDimensions();
  }
  private void applyScale() {
    if (stack == null) return;
    stack.setScaleX(baseScale); stack.setScaleY(baseScale);
    stack.setPivotX(stack.getWidth() / 2f); stack.setPivotY(stack.getHeight() / 2f);
    updateResizeArcPosition();
  }
  private void focusSearch() {
    if (web == null) return;
    web.requestFocus();
    web.evaluateJavascript("(function(){var e=document.querySelector('input[name=search_query],input[placeholder*=Search],input[type=search]');if(e){e.focus();e.click();}})();", null);
  }

  private boolean dragWindow(View v, MotionEvent e) {
    if (!open || stack == null) return false;
    float focal = Math.max(1f, root.getWidth() * 0.5f / (float)Math.tan(Math.toRadians(37.5)));
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        dragStartX = e.getRawX(); dragStartY = e.getRawY();
        dragStartAnchorYaw = anchorYaw; dragStartAnchorPitch = anchorPitch; return true;
      case MotionEvent.ACTION_MOVE:
        anchorYaw = dragStartAnchorYaw + (e.getRawX() - dragStartX) / focal;
        anchorPitch = dragStartAnchorPitch + (e.getRawY() - dragStartY) / focal;
        placeFromRoom(); return true;
      case MotionEvent.ACTION_UP:
      case MotionEvent.ACTION_CANCEL: return true;
    }
    return false;
  }

  private boolean resizeWindow(View v, MotionEvent e) {
    if (!open || stack == null) return false;
    switch (e.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        resizeStartScale = baseScale;
        resizeDownX = e.getRawX(); resizeDownY = e.getRawY();
        return true;
      case MotionEvent.ACTION_MOVE:
        float dx = e.getRawX() - resizeDownX;
        float dy = e.getRawY() - resizeDownY;
        float radialDelta = (dx + dy) * 0.70710678f;
        baseScale = Math.max(0.60f, Math.min(1.30f, resizeStartScale + radialDelta / Math.max(dp(220), basePageHeight)));
        applyScale(); updateResizeArcPosition(); return true;
      case MotionEvent.ACTION_UP:
      case MotionEvent.ACTION_CANCEL: return true;
    }
    return false;
  }

  private void exitFullscreen() {
    if (customView != null && overlay != null) {
      overlay.removeView(customView); customView = null;
      stack.setVisibility(View.VISIBLE);
      if (resizeArc != null) resizeArc.setVisibility(View.VISIBLE);
      if (customViewCallback != null) customViewCallback.onCustomViewHidden();
      customViewCallback = null;
    }
  }
  void close() {
    if (!open) return;
    open = false; exitFullscreen();
    if (web != null) {
      try { web.stopLoading(); web.onPause(); web.loadUrl("about:blank"); web.removeAllViews(); web.destroy(); }
      catch (Exception ignored) {}
      web = null;
    }
    if (overlay != null) { root.removeView(overlay); overlay = null; }
    stack = null; page = null; toolbar = null; handleRow = null; resizeArc = null;
    if (onClosed != null) onClosed.run();
  }

  private float wrapAngle(float a) {
    while (a > Math.PI) a -= (float)(Math.PI * 2);
    while (a < -Math.PI) a += (float)(Math.PI * 2);
    return a;
  }
  private GradientDrawable roundRect(int color, float radiusDp, int strokeColor, int strokeDp) {
    GradientDrawable d = new GradientDrawable(); d.setColor(color);
    d.setCornerRadius(dp(radiusDp));
    if (strokeDp > 0) d.setStroke(dp(strokeDp), strokeColor);
    return d;
  }
  private int dp(float value) {
    return (int)(value * activity.getResources().getDisplayMetrics().density + 0.5f);
  }

  private final class ResizeArc extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    ResizeArc() { super(activity); setContentDescription("سحب لتكبير أو تصغير النافذة"); setLayerType(View.LAYER_TYPE_SOFTWARE, null); }
    @Override protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      paint.setColor(Color.WHITE); paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(dp(4)); paint.setStrokeCap(Paint.Cap.ROUND);
      float pad = dp(4), r = dp(22);
      RectF oval = new RectF(pad, pad, pad + 2*r, pad + 2*r);
      canvas.drawArc(oval, 0, 90, false, paint);
    }
  }
}
