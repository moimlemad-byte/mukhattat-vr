package app.mukhattat;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.SurfaceTexture;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import android.os.Build;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.text.InputType;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.HorizontalScrollView;
import android.content.res.ColorStateList;
import android.graphics.Outline;
import android.view.ViewOutlineProvider;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.LinearLayout;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import java.io.File;
import java.io.FileOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Locale;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class MainActivity extends Activity implements SensorEventListener {
  private static final int IPD_MIN_MM = 54;
  private static final int IPD_MAX_MM = 74;
  private static final int IPD_DEFAULT_MM = 63;
  private static final int BARREL_DEFAULT_PCT = 45;

  private GLSurfaceView gl;
  private PanoramaRenderer renderer;
  private SensorManager sensors;
  private Sensor rotationSensor;
  private TextView status;
  private ProgressBar loading;

  private SeekBar ipdSeek, distortionSeek;
  private Switch invertXSwitch,invertYSwitch;
  private TextView ipdLabel, distortionLabel;
  private LinearLayout opticsPanel, settingsPanel, toolRail, environmentItems;
  private ScrollView settingsScroll;
  private HorizontalScrollView environmentScroll;
  private FrameLayout environmentsPanel;
  private boolean invertHorizontal, invertVertical;
  private LinearLayout[] toolbarButtons;
  private volatile boolean panoramaLoadStarted = false;
  private TextView fpsLabel;
  private volatile long fpsDisplayUntil;
  private String selectedEnvironment = "forest_slope";
  private boolean touchControl = false;
  private float touchLastX, touchLastY, touchYaw, touchPitch;
  private boolean hudTouching=false, youtubeBarTouching=false, youtubeBarDragging=false;
  private float youtubeBarDownX=0f,youtubeBarDownY=0f;
  private View eyeDivider;
  private SharedPreferences prefs;
  private YoutubeVirtualDisplay youtubeDisplay;
  private volatile SurfaceTexture youtubeSurfaceTexture;
  private LinearLayout youtubeControls;
  private Button youtubeBackButton, youtubeCloseButton, youtubeSearchButton;
  private long touchLatencyTotalNs = 0L, touchLatencyMaxNs = 0L;
  private int touchLatencySamples = 0;
  private boolean youtubeRequested = false, youtubeTouching = false;
  private long youtubeDownTime = 0L;
  private float youtubeLastX = 640f, youtubeLastY = 360f;

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
    prefs = getSharedPreferences("vr_settings", MODE_PRIVATE);
    touchControl = prefs.getBoolean("touch_control", false);
    invertHorizontal = prefs.getBoolean("invert_horizontal", true);
    invertVertical = prefs.getBoolean("invert_vertical", true);
    selectedEnvironment = prefs.getString("environment", "forest_slope");
    if (!isKnownEnvironment(selectedEnvironment)) selectedEnvironment = "forest_slope";
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    getWindow().getDecorView().setSystemUiVisibility(
      View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
      View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
      View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);

    FrameLayout root = new FrameLayout(this);
    gl = new GLSurfaceView(this);
    gl.setEGLContextClientVersion(2);
    renderer = new PanoramaRenderer(this);
    renderer.switchControlMode(touchControl);
    gl.setRenderer(renderer);
    gl.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
    root.addView(gl, new FrameLayout.LayoutParams(-1, -1));

    status = new TextView(this);
    status.setText("مُخطَّط VR  •  بيئة 360°\nجارٍ تجهيز مشهد الغابة...");
    status.setTextColor(0xffffffff);
    status.setTextSize(12);
    status.setGravity(Gravity.CENTER);
    status.setPadding(dp(12), dp(6), dp(12), dp(6));
    status.setBackground(createGlassPanel(10));
    FrameLayout.LayoutParams top = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
    top.topMargin = dp(10);
    root.addView(status, top);

    fpsLabel = new TextView(this);
    fpsLabel.setTextColor(0xffffffff); fpsLabel.setTextSize(11);
    fpsLabel.setPadding(dp(7), dp(3), dp(7), dp(3));
    fpsLabel.setBackground(createGlassPanel(8));
    FrameLayout.LayoutParams fp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
    fp.setMarginEnd(dp(12)); fp.topMargin = dp(10); root.addView(fpsLabel, fp);
    fpsLabel.setVisibility(View.GONE);

    loading = new ProgressBar(this);
    if (Build.VERSION.SDK_INT >= 21) loading.setIndeterminateTintList(ColorStateList.valueOf(0xffffffff));
    FrameLayout.LayoutParams loadingParams = new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.CENTER);
    root.addView(loading, loadingParams);

    DisplayMetrics dm = getResources().getDisplayMetrics();
    int landscapeWidthPx = Math.max(dm.widthPixels, dm.heightPixels);
    int panelWidth = Math.min(dp(268), Math.max(dp(220), (int)(landscapeWidthPx * 0.42f)));

    opticsPanel = new LinearLayout(this);
    opticsPanel.setOrientation(LinearLayout.VERTICAL);
    opticsPanel.setPadding(dp(12), dp(10), dp(12), dp(10));
    opticsPanel.setBackground(createGlassPanel(18));
    opticsPanel.setClipChildren(false);
    opticsPanel.setClipToPadding(false);
    FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(
      panelWidth, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL | Gravity.START);
    panelParams.setMarginStart(dp(12));
    panelParams.setMarginEnd(dp(12));
    opticsPanel.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));

    ipdLabel = new TextView(this);
    ipdLabel.setTextColor(0xffffffff);
    ipdLabel.setTextSize(13);
    opticsPanel.addView(ipdLabel, new LinearLayout.LayoutParams(-1, -2));

    ipdSeek = new SeekBar(this);
    ipdSeek.setMax(IPD_MAX_MM - IPD_MIN_MM);
    ipdSeek.setSplitTrack(false); tintSeekBarNeutral(ipdSeek);
    int savedIpd = Math.max(IPD_MIN_MM, Math.min(IPD_MAX_MM, prefs.getInt("ipd", IPD_DEFAULT_MM)));
    ipdSeek.setProgress(savedIpd - IPD_MIN_MM);
    opticsPanel.addView(createSliderRow(ipdSeek, IPD_MIN_MM + " مم", IPD_MAX_MM + " مم"),
      new LinearLayout.LayoutParams(-1, -2));
    ipdSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar b, int p, boolean user) {
        int mm = IPD_MIN_MM + p;
        ipdLabel.setText("المسافة بين العينين: " + mm + " مم");
        renderer.setIpd(mm);
        if (user) prefs.edit().putInt("ipd", mm).apply();
      }
      public void onStartTrackingTouch(SeekBar b) {}
      public void onStopTrackingTouch(SeekBar b) {}
    });
    renderer.setIpd(savedIpd);
    ipdLabel.setText("المسافة بين العينين: " + savedIpd + " مم");

    View gap = new View(this);
    opticsPanel.addView(gap, new LinearLayout.LayoutParams(-1, dp(6)));

    distortionLabel = new TextView(this);
    distortionLabel.setTextColor(0xffffffff);
    distortionLabel.setTextSize(13);
    opticsPanel.addView(distortionLabel, new LinearLayout.LayoutParams(-1, -2));

    distortionSeek = new SeekBar(this);
    distortionSeek.setMax(100);
    distortionSeek.setSplitTrack(false); tintSeekBarNeutral(distortionSeek);
    int savedDistortion = Math.max(0, Math.min(100, prefs.getInt("barrel_strength", BARREL_DEFAULT_PCT)));
    distortionSeek.setProgress(savedDistortion);
    opticsPanel.addView(createSliderRow(distortionSeek, "0%", "100%"),
      new LinearLayout.LayoutParams(-1, -2));
    distortionSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar b, int p, boolean user) {
        distortionLabel.setText("قوة تصحيح العدسات: " + p + "%");
        renderer.setBarrelStrength(p);
        if (user) prefs.edit().putInt("barrel_strength", p).apply();
      }
      public void onStartTrackingTouch(SeekBar b) {}
      public void onStopTrackingTouch(SeekBar b) {}
    });
    renderer.setBarrelStrength(savedDistortion);
    distortionLabel.setText("قوة تصحيح العدسات: " + savedDistortion + "%");

    eyeDivider = new View(this);
    eyeDivider.setBackgroundColor(0x99ffffff);
    FrameLayout.LayoutParams dividerParams = new FrameLayout.LayoutParams(dp(1), -1, Gravity.CENTER);
    root.addView(eyeDivider, dividerParams);
    eyeDivider.setVisibility(View.GONE);

    // Keep controls clear of display cutouts / rounded corners in fullscreen landscape.
    root.setOnApplyWindowInsetsListener((v, insets) -> {
      int safeLeft = 0, safeTop = 0, safeRight = 0, safeBottom = 0;
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        DisplayCutout cutout = insets.getDisplayCutout();
        if (cutout != null) {
          safeLeft = cutout.getSafeInsetLeft();
          safeTop = cutout.getSafeInsetTop();
          safeRight = cutout.getSafeInsetRight();
          safeBottom = cutout.getSafeInsetBottom();
        }
      }
      boolean isRtl = root.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
      int startInset = isRtl ? safeRight : safeLeft;
      int endInset = isRtl ? safeLeft : safeRight;

      FrameLayout.LayoutParams tp = (FrameLayout.LayoutParams) status.getLayoutParams();
      tp.topMargin = dp(10) + safeTop;
      status.setLayoutParams(tp);

      FrameLayout.LayoutParams pp = (FrameLayout.LayoutParams) settingsScroll.getLayoutParams();
      pp.topMargin = safeTop + dp(8); pp.bottomMargin = safeBottom + dp(112);
      settingsScroll.setLayoutParams(pp);
      if (environmentsPanel != null) {
        FrameLayout.LayoutParams ep = (FrameLayout.LayoutParams) environmentsPanel.getLayoutParams();
        ep.bottomMargin = safeBottom + dp(132); environmentsPanel.setLayoutParams(ep);
      }
      return insets;
    });


    settingsPanel = new LinearLayout(this);
    settingsPanel.setOrientation(LinearLayout.VERTICAL);
    settingsPanel.setPadding(dp(22), dp(18), dp(22), dp(18));
    settingsScroll = new ScrollView(this);
    settingsScroll.setFillViewport(false); settingsScroll.setVerticalScrollBarEnabled(false);
    settingsScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
    settingsScroll.setBackground(createGlassPanel(24)); settingsScroll.setClipToOutline(true);
    settingsScroll.addView(settingsPanel, new ScrollView.LayoutParams(-1, -2));
    FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(Math.min(dp(390), dm.widthPixels-dp(32)),
      Math.max(dp(240), Math.min(dp(520), dm.heightPixels-dp(150))), Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
    sp.bottomMargin=dp(112); root.addView(settingsScroll,sp);
    TextView st=new TextView(this); st.setText("الإعدادات"); st.setTextColor(0xffffffff); st.setTextSize(18);
    settingsPanel.addView(st,new LinearLayout.LayoutParams(-1,dp(38)));
    Button controlTool=makeToolButton("","تبديل طريقة التحكم");
    controlTool.setText(touchControl?"التحكم: لمس الشاشة":"التحكم: الجيروسكوب");
    controlTool.setOnClickListener(v->{setTouchControl(!touchControl);controlTool.setText(touchControl?"التحكم: لمس الشاشة":"التحكم: الجيروسكوب");});
    settingsPanel.addView(controlTool,new LinearLayout.LayoutParams(-1,dp(46)));
    Switch invX=new Switch(this);invertXSwitch=invX; invX.setText("عكس الأفقي"); invX.setTextColor(-1); invX.setTextSize(14);
    invX.setThumbTintList(ColorStateList.valueOf(0xffeeeeee)); invX.setTrackTintList(ColorStateList.valueOf(0x88ffffff));
    invX.setChecked(invertHorizontal); invX.setOnCheckedChangeListener((v,on)->{invertHorizontal=on;prefs.edit().putBoolean("invert_horizontal",on).apply();});
    settingsPanel.addView(invX,new LinearLayout.LayoutParams(-1,dp(48)));
    Switch invY=new Switch(this);invertYSwitch=invY; invY.setText("عكس الرأسي"); invY.setTextColor(-1); invY.setTextSize(14);
    invY.setThumbTintList(ColorStateList.valueOf(0xffeeeeee)); invY.setTrackTintList(ColorStateList.valueOf(0x88ffffff));
    invY.setChecked(invertVertical); invY.setOnCheckedChangeListener((v,on)->{invertVertical=on;prefs.edit().putBoolean("invert_vertical",on).apply();});
    settingsPanel.addView(invY,new LinearLayout.LayoutParams(-1,dp(48)));
    TextView lens=new TextView(this); lens.setText("العدسات والمسافة"); lens.setTextColor(-1); lens.setTextSize(15);
    lens.setPadding(0,dp(10),0,dp(6)); settingsPanel.addView(lens,new LinearLayout.LayoutParams(-1,-2));
    settingsPanel.addView(opticsPanel,new LinearLayout.LayoutParams(-1,-2)); opticsPanel.setVisibility(View.VISIBLE);
    Button reset=makeToolButton("","إعادة الضبط"); reset.setText("إعادة ضبط الإعدادات");
    reset.setOnClickListener(v->{prefs.edit().clear().apply();setTouchControl(false);invX.setChecked(true);invY.setChecked(true);
      ipdSeek.setProgress(IPD_DEFAULT_MM-IPD_MIN_MM);distortionSeek.setProgress(BARREL_DEFAULT_PCT);renderer.recenter();controlTool.setText("التحكم: الجيروسكوب");});
    settingsPanel.addView(reset,new LinearLayout.LayoutParams(-1,dp(46)));

    environmentsPanel=new FrameLayout(this); environmentsPanel.setBackground(createGlassPanel(32));
    environmentsPanel.setPadding(dp(22),dp(14),dp(22),dp(14)); environmentsPanel.setClipToOutline(true);
    environmentScroll=new HorizontalScrollView(this); environmentScroll.setHorizontalScrollBarEnabled(false);
    environmentScroll.setVerticalScrollBarEnabled(false); environmentScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
    environmentItems=new LinearLayout(this); environmentItems.setOrientation(LinearLayout.HORIZONTAL);
    environmentItems.setGravity(Gravity.CENTER_VERTICAL); environmentItems.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
    environmentScroll.addView(environmentItems,new HorizontalScrollView.LayoutParams(-2,-1));
    environmentsPanel.addView(environmentScroll,new FrameLayout.LayoutParams(-1,-1));
    FrameLayout.LayoutParams envp=new FrameLayout.LayoutParams(Math.min(dm.widthPixels-dp(24),dp(760)),dp(150),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
    envp.bottomMargin=dp(132); root.addView(environmentsPanel,envp);
    addEnvironmentThumbnail("forest_slope","الغابة"); addEnvironmentThumbnail("misty_pines","الضباب");
    addEnvironmentThumbnail("sabie_tent","المخيم"); addEnvironmentThumbnail("dikhololo_night","ليل");
    addEnvironmentThumbnail("aarfontein_night","Aarfontein");
    environmentsPanel.setVisibility(View.GONE); settingsScroll.setVisibility(View.GONE);

    toolRail=new LinearLayout(this); toolRail.setOrientation(LinearLayout.HORIZONTAL); toolRail.setGravity(Gravity.CENTER);
    toolRail.setLayoutDirection(View.LAYOUT_DIRECTION_LTR); toolRail.setPadding(dp(8),dp(8),dp(8),dp(8));
    toolRail.setBackground(createGlassPill()); toolRail.setElevation(dp(12)); toolRail.setClipToOutline(true);
    FrameLayout.LayoutParams rp=new FrameLayout.LayoutParams(-2,dp(92),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
    rp.bottomMargin=dp(20); root.addView(toolRail,rp);
    toolRail.setVisibility(View.GONE);
    LinearLayout envBtn=makeToolbarButton(R.drawable.ic_toolbar_environments,"البيئات");
    LinearLayout setBtn=makeToolbarButton(R.drawable.ic_toolbar_settings,"الإعدادات");
    LinearLayout recBtn=makeToolbarButton(R.drawable.ic_toolbar_recenter,"توسيط");
    LinearLayout vrBtn=makeToolbarButton(R.drawable.ic_toolbar_glasses,"النظارة");
    LinearLayout youtubeBtn=makeToolbarButton(R.drawable.ic_toolbar_youtube,"يوتيوب");
    toolbarButtons=new LinearLayout[]{envBtn,setBtn,recBtn,vrBtn,youtubeBtn};
    for(int i=0;i<toolbarButtons.length;i++){LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(82),dp(76));if(i>0)ip.leftMargin=dp(6);toolRail.addView(toolbarButtons[i],ip);}
    envBtn.setOnClickListener(v->{boolean show=environmentsPanel.getVisibility()!=View.VISIBLE;settingsScroll.setVisibility(View.GONE);environmentsPanel.setVisibility(show?View.VISIBLE:View.GONE);setToolbarSelection(show?envBtn:null);});
    setBtn.setOnClickListener(v->{boolean show=settingsScroll.getVisibility()!=View.VISIBLE;environmentsPanel.setVisibility(View.GONE);settingsScroll.setVisibility(show?View.VISIBLE:View.GONE);if(show)settingsScroll.post(()->settingsScroll.scrollTo(0,0));setToolbarSelection(show?setBtn:null);});
    recBtn.setOnClickListener(v->{settingsScroll.setVisibility(View.GONE);environmentsPanel.setVisibility(View.GONE);setToolbarSelection(null);recenterView();});
    vrBtn.setOnClickListener(v->setGlassesMode(true));
    youtubeBtn.setOnClickListener(v->openYoutube());
    youtubeControls=new LinearLayout(this); youtubeControls.setOrientation(LinearLayout.HORIZONTAL);
    youtubeControls.setGravity(Gravity.CENTER); youtubeControls.setPadding(dp(6),dp(5),dp(6),dp(5));
    youtubeControls.setBackground(createGlassPill()); youtubeControls.setElevation(dp(14));
    youtubeBackButton=makeToolButton("","رجوع");
    youtubeSearchButton=makeToolButton("","بحث");
    youtubeCloseButton=makeToolButton("","إغلاق");
    youtubeControls.addView(youtubeBackButton,new LinearLayout.LayoutParams(dp(82),dp(42)));
    LinearLayout.LayoutParams searchLp=new LinearLayout.LayoutParams(dp(82),dp(42));searchLp.leftMargin=dp(6);
    youtubeControls.addView(youtubeSearchButton,searchLp);
    LinearLayout.LayoutParams closeLp=new LinearLayout.LayoutParams(dp(82),dp(42));closeLp.leftMargin=dp(6);
    youtubeControls.addView(youtubeCloseButton,closeLp);
    FrameLayout.LayoutParams ycp=new FrameLayout.LayoutParams(-2,dp(58),Gravity.TOP|Gravity.END);
    ycp.topMargin=dp(12);ycp.setMarginEnd(dp(12));root.addView(youtubeControls,ycp);
    youtubeControls.setVisibility(View.GONE);
    youtubeBackButton.setOnClickListener(v->{if(youtubeDisplay!=null)youtubeDisplay.goBack();});
    youtubeSearchButton.setOnClickListener(v->showYoutubeSearchInput());
    youtubeCloseButton.setOnClickListener(v->closeYoutube());
    setToolbarSelection(envBtn);
    gl.setLongClickable(true); gl.setOnLongClickListener(v->{if(isGlassesMode()){setGlassesMode(false);return true;}return false;});
    gl.setOnTouchListener((view,event)->{
      int action=event.getActionMasked();
      if(renderer!=null && renderer.isHudVisible()) {
        float[] hud=renderer.mapHudTouch(event.getX(),event.getY(),view.getWidth(),view.getHeight());
        if(action==android.view.MotionEvent.ACTION_DOWN && hud!=null){hudTouching=true;return true;}
        if(hudTouching && (action==android.view.MotionEvent.ACTION_UP || action==android.view.MotionEvent.ACTION_CANCEL)){
          if(action==android.view.MotionEvent.ACTION_UP && hud!=null) renderer.activateHudAt(hud[0],hud[1]);
          hudTouching=false;return true;
        }
        if(hudTouching && action==android.view.MotionEvent.ACTION_MOVE)return true;
      }
      if(youtubeRequested) {
        if(isGlassesMode() && renderer.isHudVisible() && (action==android.view.MotionEvent.ACTION_DOWN||action==android.view.MotionEvent.ACTION_UP)){if(action==android.view.MotionEvent.ACTION_UP)renderer.activateGazeHud();return true;}
        float[] barHit=renderer.mapYoutubeBarTouch(event.getX(),event.getY(),view.getWidth(),view.getHeight());
        if(action==android.view.MotionEvent.ACTION_DOWN && barHit!=null){youtubeBarTouching=true;youtubeBarDownX=barHit[0];youtubeBarDownY=barHit[1];youtubeBarDragging=barHit[0]>850;touchLastX=event.getX();touchLastY=event.getY();return true;}
        if(youtubeBarTouching && action==android.view.MotionEvent.ACTION_MOVE){if(youtubeBarDragging){renderer.moveYoutubeScreen(event.getX()-touchLastX,event.getY()-touchLastY);touchLastX=event.getX();touchLastY=event.getY();}return true;}
        if(youtubeBarTouching && (action==android.view.MotionEvent.ACTION_UP||action==android.view.MotionEvent.ACTION_CANCEL)){if(action==android.view.MotionEvent.ACTION_UP && barHit!=null && !youtubeBarDragging)renderer.activateYoutubeBar(barHit[0],barHit[1]);youtubeBarTouching=false;youtubeBarDragging=false;return true;}
        if(!renderer.isHudVisible() && action==android.view.MotionEvent.ACTION_DOWN && event.getY()>view.getHeight()*0.78f){renderer.setHudVisible(true);return true;}
        if(isGlassesMode()) {
          if(renderer!=null && renderer.isHudVisible() && (action==android.view.MotionEvent.ACTION_DOWN || action==android.view.MotionEvent.ACTION_UP)){if(action==android.view.MotionEvent.ACTION_UP)renderer.activateGazeHud();return true;}
          if(youtubeDisplay!=null && (action==android.view.MotionEvent.ACTION_DOWN || action==android.view.MotionEvent.ACTION_MOVE || action==android.view.MotionEvent.ACTION_UP || action==android.view.MotionEvent.ACTION_CANCEL)) {
            if(action==android.view.MotionEvent.ACTION_DOWN) youtubeDownTime=event.getDownTime();
            dispatchYoutubeTouch(action,640f,360f,youtubeDownTime);
          }
          return true;
        }
        float[] mapped=renderer.mapYoutubeTouch(event.getX(),event.getY(),view.getWidth(),view.getHeight());
        if(action==android.view.MotionEvent.ACTION_DOWN) {
          if(mapped!=null && youtubeDisplay!=null) {
            youtubeTouching=true;youtubeDownTime=event.getDownTime();youtubeLastX=mapped[0];youtubeLastY=mapped[1];
            dispatchYoutubeTouch(action,youtubeLastX,youtubeLastY,youtubeDownTime);return true;
          }
        } else if(youtubeTouching) {
          if(mapped!=null){youtubeLastX=mapped[0];youtubeLastY=mapped[1];}
          if(youtubeDisplay!=null)youtubeDisplay.dispatchTouch(action,youtubeLastX,youtubeLastY,youtubeDownTime);
          if(action==android.view.MotionEvent.ACTION_UP||action==android.view.MotionEvent.ACTION_CANCEL)youtubeTouching=false;
          return true;
        }
      }
      if(!touchControl||isGlassesMode())return false;
      if(event.getAction()==android.view.MotionEvent.ACTION_DOWN){touchLastX=event.getX();touchLastY=event.getY();return true;}
      if(event.getAction()==android.view.MotionEvent.ACTION_MOVE){float dx=event.getX()-touchLastX,dy=event.getY()-touchLastY;touchLastX=event.getX();touchLastY=event.getY();
        float yawDelta=(invertHorizontal?dx:-dx)*0.004f;
        float pitchDelta=(invertVertical?dy:-dy)*0.004f;
        touchYaw+=yawDelta;float nextPitch=Math.max(-1.45f,Math.min(1.45f,touchPitch+pitchDelta));float appliedPitch=nextPitch-touchPitch;touchPitch=nextPitch;
        renderer.updateTouchDelta(yawDelta,appliedPitch);return true;}
      return event.getAction()==android.view.MotionEvent.ACTION_UP||event.getAction()==android.view.MotionEvent.ACTION_CANCEL;
    });
        setContentView(root);
    root.requestApplyInsets();
    status.postDelayed(() -> status.setVisibility(View.GONE), 3000L);

    sensors = (SensorManager)getSystemService(SENSOR_SERVICE);
    // Prefer the game rotation vector: responsive orientation without magnetic-north correction.
    rotationSensor = sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
    if (rotationSensor == null) rotationSensor = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
    if (rotationSensor == null) {
      status.setText("هذا الهاتف لا يوفّر مستشعر اتجاه متوافقاً.");
    } else {
      status.setText("مُخطَّط VR  •  حرّك رأسك لاستكشاف الغابة 360°");
    }
    // Panorama decoding starts after the GL context reports its actual texture limit.
  }



  private GradientDrawable createGlassPanel(float radius) {
    GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xB51C1C1E,0xA61C1C1E,0x991C1C1E});
    d.setCornerRadius(dp(radius));d.setStroke(dp(1),0x2BFFFFFF);return d;
  }
  private LinearLayout makeToolbarButton(int iconRes,String label) {
    LinearLayout b=new LinearLayout(this);b.setOrientation(LinearLayout.VERTICAL);b.setGravity(Gravity.CENTER);b.setPadding(dp(4),dp(4),dp(4),dp(4));
    android.widget.ImageView icon=new android.widget.ImageView(this);android.graphics.drawable.Drawable d=getDrawable(iconRes).mutate();d.setTint(-1);icon.setImageDrawable(d);
    b.addView(icon,new LinearLayout.LayoutParams(dp(28),dp(28)));
    TextView t=new TextView(this);t.setText(label);t.setTextColor(-1);t.setTextSize(15);t.setGravity(Gravity.CENTER);t.setSingleLine(true);
    LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2);tp.topMargin=dp(6);b.addView(t,tp);b.setTag(new Object[]{icon,t});
    b.setBackground(toolbarBg(false));b.setOnTouchListener((v,e)->{if(e.getAction()==0)v.animate().scaleX(.96f).scaleY(.96f).setDuration(75).start();else if(e.getAction()==1||e.getAction()==3)v.animate().scaleX(1).scaleY(1).setDuration(260).setInterpolator(new OvershootInterpolator(1.8f)).start();return false;});return b;
  }
  private GradientDrawable toolbarBg(boolean on){GradientDrawable d=new GradientDrawable();d.setColor(on?-1:0x001C1C1E);d.setCornerRadius(dp(38));return d;}
  private void setToolbarSelection(LinearLayout selected){if(toolbarButtons==null)return;for(LinearLayout b:toolbarButtons){Object[] p=(Object[])b.getTag();boolean on=b==selected;((android.widget.ImageView)p[0]).setColorFilter(on?0xff111111:-1);((TextView)p[1]).setTextColor(on?0xff111111:-1);b.setBackground(toolbarBg(on));}}
  private void addEnvironmentThumbnail(String name,String label){
    LinearLayout item=new LinearLayout(this);item.setOrientation(LinearLayout.VERTICAL);item.setGravity(Gravity.CENTER);
    android.widget.ImageView image=new android.widget.ImageView(this);image.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
    try(java.io.InputStream in=getAssets().open("thumb_"+name+".jpg")){image.setImageBitmap(BitmapFactory.decodeStream(in));}catch(Exception ex){image.setBackground(createGlassPanel(50));Log.w("MukhattatVR","Missing thumbnail "+name,ex);}
    image.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setOval(0,0,v.getWidth(),v.getHeight());}});image.setClipToOutline(true);
    item.addView(image,new LinearLayout.LayoutParams(dp(100),dp(100)));
    if(name.equals(selectedEnvironment)){image.setBackground(createRoundedBox(0x00000000,0xffffffff,50));image.setPadding(dp(3),dp(3),dp(3),dp(3));}
    TextView caption=new TextView(this);caption.setText(label);caption.setTextColor(-1);caption.setTextSize(13);caption.setGravity(Gravity.CENTER);caption.setSingleLine(true);
    LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(dp(108),dp(24));cp.topMargin=dp(4);item.addView(caption,cp);
    item.setOnClickListener(v->{selectEnvironment(name);for(int i=0;i<environmentItems.getChildCount();i++){LinearLayout row=(LinearLayout)environmentItems.getChildAt(i);android.widget.ImageView im=(android.widget.ImageView)row.getChildAt(0);String key=(String)row.getTag();if(name.equals(key)){im.setBackground(createRoundedBox(0x00000000,0xffffffff,50));im.setPadding(dp(3),dp(3),dp(3),dp(3));}else{im.setBackgroundColor(0x00000000);im.setPadding(0,0,0,0);}}});
    item.setTag(name);
    LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(116),-1);ip.setMargins(dp(14),0,dp(14),0);environmentItems.addView(item,ip);
  }

  private android.widget.ImageButton makeGlassIconButton(int iconRes, String description) {
    android.widget.ImageButton button = new android.widget.ImageButton(this);
    android.graphics.drawable.Drawable icon = getDrawable(iconRes).mutate();
    icon.setTint(0xffffffff);
    icon.setBounds(0, 0, dp(24), dp(24));
    button.setImageDrawable(icon);
    button.setScaleType(android.widget.ImageView.ScaleType.CENTER);
    button.setPadding(0, 0, 0, 0);
    button.setBackground(createGlassCircle());
    button.setContentDescription(description);
    button.setFocusable(true);
    button.setElevation(dp(5));
    button.setOnTouchListener((view, event) -> {
      if (event.getAction() == android.view.MotionEvent.ACTION_DOWN) {
        view.animate().scaleX(0.91f).scaleY(0.91f).setDuration(80).start();
      } else if (event.getAction() == android.view.MotionEvent.ACTION_UP ||
                 event.getAction() == android.view.MotionEvent.ACTION_CANCEL) {
        view.animate().scaleX(1f).scaleY(1f).setDuration(270)
          .setInterpolator(new OvershootInterpolator(2.2f)).start();
      }
      return false;
    });
    return button;
  }

  private GradientDrawable createGlassCircle() {
    GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
      new int[] { 0xC65A6066, 0xB52B3035, 0xC21D2227 });
    bg.setShape(GradientDrawable.OVAL);
    bg.setStroke(dp(1), 0x32ffffff);
    return bg;
  }

  private GradientDrawable createGlassPill() {
    GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
      new int[] { 0xB51C1C1E, 0xA61C1C1E, 0x991C1C1E });
    bg.setCornerRadius(dp(48));
    bg.setStroke(dp(1), 0x2Bffffff);
    return bg;
  }

  private GradientDrawable createRoundedBox(int bgColor, int strokeColor, float radiusDp) {
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(bgColor);
    bg.setCornerRadius(dp(radiusDp));
    bg.setStroke(dp(1), strokeColor);
    return bg;
  }

  private void tintSeekBarNeutral(SeekBar seek) {
    seek.setProgressTintList(ColorStateList.valueOf(0xffdddddd));
    seek.setThumbTintList(ColorStateList.valueOf(0xffffffff));
    seek.setProgressBackgroundTintList(ColorStateList.valueOf(0x66ffffff));
  }
  private LinearLayout createSliderRow(SeekBar seek, String minText, String maxText) {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    // Keep numeric sliders strictly left-to-right even under RTL Arabic locale.
    row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
    row.setClipChildren(false);
    row.setClipToPadding(false);

    TextView minView = new TextView(this);
    minView.setText(minText);
    minView.setTextColor(0xccffffff);
    minView.setTextSize(11);
    minView.setPadding(0, 0, dp(4), 0);
    row.addView(minView, new LinearLayout.LayoutParams(-2, -2));

    seek.setMinimumHeight(dp(38));
    seek.setPadding(dp(12), dp(6), dp(12), dp(6));
    LinearLayout.LayoutParams seekParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    row.addView(seek, seekParams);

    TextView maxView = new TextView(this);
    maxView.setText(maxText);
    maxView.setTextColor(0xccffffff);
    maxView.setTextSize(11);
    maxView.setPadding(dp(4), 0, 0, 0);
    row.addView(maxView, new LinearLayout.LayoutParams(-2, -2));
    return row;
  }

  // Decode the bundled CC0 panorama off the UI thread; no runtime network access.
  private boolean isKnownEnvironment(String name) {
    return "forest_slope".equals(name) || "dikhololo_night".equals(name) || "sabie_tent".equals(name) ||
      "misty_pines".equals(name) || "aarfontein_night".equals(name);
  }

  private String environmentTitle(String name) {
    if ("aarfontein_night".equals(name)) return "ليل Aarfontein";
    if ("forest_slope".equals(name)) return "Forest Slope";
    if ("dikhololo_night".equals(name)) return "Dikhololo Night";
    if ("sabie_tent".equals(name)) return "Sabie Tent";
    if ("misty_pines".equals(name)) return "Misty Pines";
    return "بيئة 360°";
  }

  private String currentEnvironmentTitle() { return environmentTitle(selectedEnvironment); }

  private void onGlContextReady(int maxTextureSize) {
    if (panoramaLoadStarted) return;
    panoramaLoadStarted = true;
    loadBundledPanorama(maxTextureSize);
  }

  private Bitmap decodePanorama(String name, int maxTextureSize) throws Exception {
    BitmapFactory.Options bounds = new BitmapFactory.Options();
    bounds.inJustDecodeBounds = true;
    try (java.io.InputStream in = getAssets().open(name + ".jpg")) {
      BitmapFactory.decodeStream(in, null, bounds);
    }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new Exception("صورة غير صالحة: " + name);
    int limit = Math.max(2048, maxTextureSize);
    int sample = 1;
    while ((bounds.outWidth + sample - 1) / sample > limit || (bounds.outHeight + sample - 1) / sample > limit) sample *= 2;
    BitmapFactory.Options opts = new BitmapFactory.Options();
    opts.inPreferredConfig = Bitmap.Config.RGB_565;
    opts.inScaled = false;
    opts.inSampleSize = sample;
    Bitmap decoded;
    try (java.io.InputStream in = getAssets().open(name + ".jpg")) {
      decoded = BitmapFactory.decodeStream(in, null, opts);
    }
    if (decoded == null) throw new Exception("فشل فك صورة البيئة: " + name);
    if (decoded.getWidth() > maxTextureSize || decoded.getHeight() > maxTextureSize) {
      int w = Math.min(maxTextureSize, decoded.getWidth());
      int h = Math.min(maxTextureSize, decoded.getHeight());
      Bitmap scaled = Bitmap.createScaledBitmap(decoded, w, h, true);
      if (scaled != decoded) decoded.recycle();
      decoded = scaled;
    }
    return decoded;
  }

  private void loadBundledPanorama(int maxTextureSize) {
    status.setText(environmentTitle(selectedEnvironment) + " • جارٍ التحميل");
    fpsDisplayUntil = System.currentTimeMillis() + 3000L;
    loading.setVisibility(View.VISIBLE);
    final String initialName = selectedEnvironment;
    new Thread(() -> {
      Bitmap bitmap = null;
      try {
        bitmap = decodePanorama(initialName, maxTextureSize);
        if (!initialName.equals(selectedEnvironment)) { bitmap.recycle(); return; }
        renderer.setPanorama(bitmap);
        bitmap = null;
      } catch (Exception e) {
        if (bitmap != null) bitmap.recycle();
        Log.e("MukhattatVR", "Panorama decode failed: " + initialName, e);
        runOnUiThread(() -> { loading.setVisibility(View.GONE); status.setText("تعذّر تحميل " + environmentTitle(initialName)); });
      }
    }, "panorama-decode-" + initialName).start();
  }

  private void selectEnvironment(String name) {
    if (!isKnownEnvironment(name) || name.equals(selectedEnvironment)) return;
    if (!renderer.isTextureLimitReady()) { gl.postDelayed(() -> selectEnvironment(name), 250L); return; }
    selectedEnvironment = name;
    prefs.edit().putString("environment", name).apply();
    status.setText(environmentTitle(name) + " • جارٍ التحميل"); status.setVisibility(View.VISIBLE); status.postDelayed(() -> status.setVisibility(View.GONE), 3000L); loading.setVisibility(View.VISIBLE);
    fpsDisplayUntil = System.currentTimeMillis() + 3000L;
    final int maxSize = renderer.getMaxTextureSize();
    new Thread(() -> {
      Bitmap bitmap = null;
      try {
        bitmap = decodePanorama(name, maxSize);
        if (!name.equals(selectedEnvironment)) { bitmap.recycle(); return; }
        renderer.setPanorama(bitmap);
        bitmap = null;
      } catch (Exception e) {
        if (bitmap != null) bitmap.recycle();
        Log.e("MukhattatVR", "Panorama switch failed: " + name, e);
        runOnUiThread(() -> { loading.setVisibility(View.GONE); status.setText("تعذّر تحميل " + environmentTitle(name)); });
      }
    }, "panorama-" + name).start();
  }

  private int dp(float value) { return (int)(value * getResources().getDisplayMetrics().density + 0.5f); }

  private void setGlassesMode(boolean enabled) {
    renderer.setStereo(enabled);
    if(youtubeControls!=null)youtubeControls.setVisibility(View.GONE);
    if(status!=null)status.setVisibility(View.GONE);
    if(fpsLabel!=null)fpsLabel.setVisibility(View.GONE);
    if(toolRail!=null)toolRail.setVisibility(View.GONE);
    if(settingsScroll!=null)settingsScroll.setVisibility(View.GONE);
    if(environmentsPanel!=null)environmentsPanel.setVisibility(View.GONE);
    if(eyeDivider!=null)eyeDivider.setVisibility(View.GONE);
    if(renderer!=null)renderer.switchControlMode(enabled);
    if(!enabled&&toolbarButtons!=null)setToolbarSelection(toolbarButtons[0]);
  }

  private boolean isGlassesMode() { return renderer != null && renderer.isStereo(); }

  private Button makeToolButton(String glyph, String description) {
    Button b = new Button(this);
    int icon = 0;
    if ("home".equals(glyph)) icon = R.drawable.ic_home;
    else if ("settings".equals(glyph)) icon = R.drawable.ic_settings;
    else if ("recenter".equals(glyph)) icon = R.drawable.ic_recenter;
    else if (description.contains("ليل") || description.contains("مخيم") || description.contains("غابة") || description.contains("Forest")) icon = R.drawable.ic_environments;
    b.setText(icon != 0 && ("home".equals(glyph) || "settings".equals(glyph) || "recenter".equals(glyph)) ? "" : description);
    b.setTextColor(0xffe6edf2); b.setTextSize(12);
    b.setAllCaps(false); b.setGravity(Gravity.CENTER); b.setPadding(dp(9),dp(6),dp(9),dp(6));
    b.setMinHeight(dp(42)); b.setMinimumHeight(dp(42));
    b.setBackground(createRoundedBox(0xB51C1C1E,0x2BFFFFFF,16));
    if (icon != 0) {
      android.graphics.drawable.Drawable d = getDrawable(icon);
      if ("home".equals(glyph) || "settings".equals(glyph) || "recenter".equals(glyph))
        b.setCompoundDrawablesRelativeWithIntrinsicBounds(null, d, null, null);
      else b.setCompoundDrawablesRelativeWithIntrinsicBounds(d, null, null, null);
    }
    b.setContentDescription(description); return b;
  }

  private void recenterView() {
    touchYaw=0f;touchPitch=0f;renderer.recenter();
  }

  private void setTouchControl(boolean enabled) {
    touchControl=enabled; prefs.edit().putBoolean("touch_control",enabled).apply();
    if(sensors!=null) sensors.unregisterListener(this);
    if(!enabled && sensors!=null && rotationSensor!=null && gl!=null && gl.isShown()) sensors.registerListener(this,rotationSensor,SensorManager.SENSOR_DELAY_GAME);
    if(enabled){touchYaw=0f;touchPitch=0f;}
    if(renderer!=null) renderer.switchControlMode(enabled);
  }

  private void handleHudAction(int action) {
    if(renderer==null)return;
    if(action==0){renderer.setHudMode(renderer.getHudMode()==1?0:1);return;}
    if(action==1){renderer.setHudMode(renderer.getHudMode()==2?0:2);return;}
    if(action==2){recenterView();return;}
    if(action==3){setGlassesMode(!isGlassesMode());return;}
    if(action==4){if(youtubeRequested)closeYoutube();else openYoutube();return;}
    if(action>=10&&action<=14){String[] names={"forest_slope","misty_pines","sabie_tent","dikhololo_night","aarfontein_night"};selectEnvironment(names[action-10]);renderer.setHudMode(0);return;}
    if(action==20){setTouchControl(!touchControl);return;}
    if(action==21){recenterView();return;}
    if(action==22&&invertXSwitch!=null){invertXSwitch.setChecked(!invertHorizontal);return;}
    if(action==23&&invertYSwitch!=null){invertYSwitch.setChecked(!invertVertical);return;}
    if(action==24&&ipdSeek!=null){ipdSeek.setProgress(Math.max(0,ipdSeek.getProgress()-1));prefs.edit().putInt("ipd",IPD_MIN_MM+ipdSeek.getProgress()).apply();return;}
    if(action==25&&ipdSeek!=null){ipdSeek.setProgress(Math.min(ipdSeek.getMax(),ipdSeek.getProgress()+1));prefs.edit().putInt("ipd",IPD_MIN_MM+ipdSeek.getProgress()).apply();return;}
    if(action==26&&distortionSeek!=null){distortionSeek.setProgress(Math.max(0,distortionSeek.getProgress()-5));prefs.edit().putInt("barrel_strength",distortionSeek.getProgress()).apply();return;}
    if(action==27&&distortionSeek!=null){distortionSeek.setProgress(Math.min(distortionSeek.getMax(),distortionSeek.getProgress()+5));prefs.edit().putInt("barrel_strength",distortionSeek.getProgress()).apply();return;}
    if(action==28){prefs.edit().clear().apply();setTouchControl(false);if(invertXSwitch!=null)invertXSwitch.setChecked(true);if(invertYSwitch!=null)invertYSwitch.setChecked(true);if(ipdSeek!=null)ipdSeek.setProgress(IPD_DEFAULT_MM-IPD_MIN_MM);if(distortionSeek!=null)distortionSeek.setProgress(BARREL_DEFAULT_PCT);return;}
  }

  private void dispatchYoutubeTouch(int action,float x,float y,long downTime) {
    if(youtubeDisplay==null)return;
    long started=System.nanoTime();
    youtubeDisplay.dispatchTouch(action,x,y,downTime);
    long elapsed=System.nanoTime()-started;
    synchronized(this){touchLatencyTotalNs+=elapsed;touchLatencyMaxNs=Math.max(touchLatencyMaxNs,elapsed);touchLatencySamples++;}
  }

  private String consumeTouchLatencyStats() {
    synchronized(this){
      if(touchLatencySamples==0)return "لمس: —";
      double avg=touchLatencyTotalNs/(double)touchLatencySamples/1_000_000.0;
      double max=touchLatencyMaxNs/1_000_000.0;
      touchLatencyTotalNs=0L;touchLatencyMaxNs=0L;touchLatencySamples=0;
      return String.format(Locale.US,"لمس dispatch %.2f/%.2f ms",avg,max);
    }
  }

  private void showYoutubeSearchInput() {
    if(!youtubeRequested||youtubeDisplay==null)return;
    final EditText query=new EditText(this);
    query.setSingleLine(true);query.setTextColor(0xff111111);query.setHintTextColor(0xff777777);
    query.setHint("ابحث في يوتيوب");query.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
    AlertDialog dialog=new AlertDialog.Builder(this).setTitle("بحث YouTube").setView(query)
      .setNegativeButton("إلغاء",null).setPositiveButton("بحث",(d,w)->{
        String value=query.getText().toString().trim();
        if(!value.isEmpty()&&youtubeDisplay!=null)youtubeDisplay.search(value);
      }).create();
    dialog.getWindow();
    dialog.setOnShowListener(d->{dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);query.requestFocus();
      query.postDelayed(()->{InputMethodManager imm=(InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);if(imm!=null)imm.showSoftInput(query,InputMethodManager.SHOW_IMPLICIT);},150L);});
    dialog.show();
  }

  private void openYoutube() {
    if (youtubeRequested) return;
    youtubeRequested=true;
    if(settingsScroll!=null)settingsScroll.setVisibility(View.GONE);
    if(environmentsPanel!=null)environmentsPanel.setVisibility(View.GONE);
    setToolbarSelection(toolbarButtons!=null?toolbarButtons[4]:null);
    if(youtubeControls!=null)youtubeControls.setVisibility(View.GONE);
    if(toolRail!=null)toolRail.setVisibility(View.GONE);
    if(settingsScroll!=null)settingsScroll.setVisibility(View.GONE);
    if(environmentsPanel!=null)environmentsPanel.setVisibility(View.GONE);
    if(fpsLabel!=null)fpsLabel.setVisibility(View.GONE);
    if(status!=null)status.setVisibility(View.GONE);
    if(renderer!=null)renderer.setHudVisible(false);
    if(renderer!=null){gl.queueEvent(()->renderer.openYoutubeScreen());gl.requestRender();}
    createYoutubeDisplayIfReady();
  }

  private void onYoutubeSurfaceReady(SurfaceTexture surfaceTexture) {
    runOnUiThread(()->{
      if(youtubeDisplay!=null){youtubeDisplay.close();youtubeDisplay=null;}
      youtubeSurfaceTexture=surfaceTexture;
      createYoutubeDisplayIfReady();
    });
  }

  private void createYoutubeDisplayIfReady() {
    if(!youtubeRequested||youtubeSurfaceTexture==null||youtubeDisplay!=null)return;
    try { youtubeDisplay=new YoutubeVirtualDisplay(this,youtubeSurfaceTexture); }
    catch(Throwable error) {
      Log.e("MukhattatVR","Unable to create YouTube virtual display",error);
      youtubeRequested=false;
      if(youtubeControls!=null)youtubeControls.setVisibility(View.GONE);
      if(renderer!=null){renderer.closeYoutubeScreen();if(gl!=null)gl.requestRender();}
      status.setText("تعذر تشغيل شاشة يوتيوب الافتراضية");status.setVisibility(View.VISIBLE);
      status.postDelayed(()->status.setVisibility(View.GONE),3500L);
    }
  }

  private void closeYoutube() {
    youtubeRequested=false;youtubeTouching=false;
    if(youtubeDisplay!=null){youtubeDisplay.close();youtubeDisplay=null;}
    if(renderer!=null){renderer.closeYoutubeScreen();renderer.setHudVisible(true);if(gl!=null)gl.requestRender();}
    if(youtubeControls!=null)youtubeControls.setVisibility(View.GONE);
    if(toolbarButtons!=null)setToolbarSelection(null);
    if(renderer!=null)renderer.setHudVisible(true);
  }

  @Override public void onBackPressed() {
    if(youtubeRequested) {
      if(youtubeDisplay!=null&&youtubeDisplay.canGoBack())youtubeDisplay.goBack();
      else closeYoutube();
      return;
    }
    if (isGlassesMode()) { setGlassesMode(false); return; }
    if (settingsScroll != null && settingsScroll.getVisibility() == View.VISIBLE) { settingsScroll.setVisibility(View.GONE); setToolbarSelection(null); return; }
    if (environmentsPanel != null && environmentsPanel.getVisibility() == View.VISIBLE) { environmentsPanel.setVisibility(View.GONE); setToolbarSelection(null); return; }
    super.onBackPressed();
  }

  @Override protected void onResume() {
    super.onResume();
    if (gl != null) gl.onResume();
    if (!touchControl && sensors != null && rotationSensor != null)
      sensors.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_GAME);
  }

  @Override protected void onPause() {
    if(youtubeRequested)closeYoutube();
    if (sensors != null) sensors.unregisterListener(this);
    if (gl != null) gl.onPause();
    super.onPause();
  }

  @Override public void onSensorChanged(SensorEvent event) {
    if (touchControl || rotationSensor == null || event.sensor.getType() != rotationSensor.getType()) return;
    float[] raw = new float[9];
    float[] remapped = new float[9];
    SensorManager.getRotationMatrixFromVector(raw, event.values);
    int rotation = getWindowManager().getDefaultDisplay().getRotation();
    // Convert device coordinates into the current display coordinates.
    // The activity is sensorLandscape; 90/270 are the two landscape orientations.
    switch (rotation) {
      case Surface.ROTATION_90:
        SensorManager.remapCoordinateSystem(raw, SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X, remapped); break;
      case Surface.ROTATION_180:
        SensorManager.remapCoordinateSystem(raw, SensorManager.AXIS_MINUS_X, SensorManager.AXIS_MINUS_Y, remapped); break;
      case Surface.ROTATION_270:
        SensorManager.remapCoordinateSystem(raw, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X, remapped); break;
      default:
        System.arraycopy(raw, 0, remapped, 0, 9);
    }
    // SensorManager returns a ROW-MAJOR 3x3 device-to-world matrix.
    // Copy it into Android/OpenGL's COLUMN-MAJOR 4x4 layout explicitly.
    float[] sensorToWorld = new float[16];
    Matrix.setIdentityM(sensorToWorld, 0);
    for (int row = 0; row < 3; row++) {
      for (int col = 0; col < 3; col++) {
        sensorToWorld[col * 4 + row] = remapped[row * 3 + col];
      }
    }

    // Convert the sensor world's Z-up convention to OpenGL's Y-up convention.
    // C maps (east, north, up) to (east, up, -north).
    float[] worldZUpToGlYUp = new float[16];
    Matrix.setIdentityM(worldZUpToGlYUp, 0);
    worldZUpToGlYUp[5] = 0f;
    worldZUpToGlYUp[6] = -1f;
    worldZUpToGlYUp[9] = 1f;
    worldZUpToGlYUp[10] = 0f;
    float[] sensorToGlWorld = new float[16];
    Matrix.multiplyMM(sensorToGlWorld, 0, worldZUpToGlYUp, 0, sensorToWorld, 0);
    renderer.updateRotation(sensorToGlWorld);
  }
  @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

  @Override protected void onDestroy() {
    closeYoutube();
    SurfaceTexture st=youtubeSurfaceTexture;
    if(st!=null){try{st.release();}catch(Throwable ignored){}youtubeSurfaceTexture=null;}
    super.onDestroy();
  }

  private static class PanoramaRenderer implements GLSurfaceView.Renderer {
    private static final String TAG = "MukhattatVR";
    private static final String SCENE_VERT =
      "attribute vec3 aPosition;" +
      "attribute vec2 aTex;" +
      "uniform mat4 uMvp;" +
      "varying vec2 vTex;" +
      "void main(){" +
      "  vTex = aTex;" +
      "  gl_Position = uMvp * vec4(aPosition, 1.0);" +
      "}";
    private static final String SCENE_FRAG =
      "precision mediump float;" +
      "varying vec2 vTex;" +
      "uniform sampler2D uTexture;" +
      "void main(){" +
      "  gl_FragColor = texture2D(uTexture, vec2(vTex.x, 1.0 - vTex.y));" +
      "}";
    private static final String YOUTUBE_VERT =
      "attribute vec3 aPosition;" +
      "attribute vec2 aTex;" +
      "uniform mat4 uMvp;" +
      "uniform mat4 uTexMatrix;" +
      "varying vec2 vTex;" +
      "void main(){" +
      "  vTex = (uTexMatrix * vec4(aTex,0.0,1.0)).xy;" +
      "  gl_Position = uMvp * vec4(aPosition,1.0);" +
      "}";
    private static final String YOUTUBE_FRAG =
      "#extension GL_OES_EGL_image_external : require\n" +
      "precision mediump float;" +
      "varying vec2 vTex;" +
      "uniform samplerExternalOES uVideo;" +
      "void main(){ vec2 q=abs(vTex-vec2(0.5))-vec2(0.47,0.44); float d=length(max(q,0.0))-0.03; if(d>0.0) discard; gl_FragColor = texture2D(uVideo,vTex); }";
    private static final String DIST_VERT =
      "attribute vec2 aQuadPos;" +
      "attribute vec2 aQuadUv;" +
      "varying vec2 vUv;" +
      "void main(){" +
      "  vUv = aQuadUv;" +
      "  gl_Position = vec4(aQuadPos, 0.0, 1.0);" +
      "}";
    // Inverse Brown-Conrady radial warp: pulls corners inward (barrel pre-distortion)
    // to counteract convex VR headset lens pincushion distortion.
    private static final String DIST_FRAG =
      "precision mediump float;" +
      "varying vec2 vUv;" +
      "uniform sampler2D uScene;" +
      "uniform float uK1;" +
      "uniform float uK2;" +
      "uniform vec2 uAspectScale;" +
      "uniform vec2 uLensCenter;" +
      "void main(){" +
      "  vec2 p = vUv - uLensCenter;" +
      "  vec2 q = (p * 2.0) * uAspectScale;" +
      "  float r2 = dot(q, q);" +
      "  float factor = 1.0 + uK1 * r2 + uK2 * r2 * r2;" +
      "  vec2 src = vec2(0.5, 0.5) + p * factor;" +
      "  float edge = min(min(src.x, 1.0 - src.x), min(src.y, 1.0 - src.y));" +
      "  if (edge <= 0.0) {" +
      "    gl_FragColor = vec4(0.0, 0.0, 0.0, 1.0);" +
      "    return;" +
      "  }" +
      "  float vignette = smoothstep(0.0, 0.015, edge);" +
      "  gl_FragColor = vec4(texture2D(uScene, src).rgb * vignette, 1.0);" +
      "}";

    private FloatBuffer vertices, uvs;
    private FloatBuffer quadVertices, quadUvs, youtubeVertices, youtubeUvs;
    private int sceneProgram, distortionProgram, youtubeProgram, texture;
    private int youtubePositionLoc, youtubeUvLoc, youtubeMvpLoc, youtubeTexMatrixLoc, youtubeSamplerLoc;
    private static final int GL_TEXTURE_EXTERNAL_OES = 0x8D65;
    private int youtubeTextureId;
    private SurfaceTexture youtubeSurfaceTexture;
    private volatile boolean youtubeFrameAvailable = false;
    private volatile boolean youtubeVisible = false;
    private float youtubeScreenScale=1f;
    private final float[] youtubeModel = new float[16], youtubeTexMatrix = new float[16];
    private final float[] youtubeTemp = new float[16], youtubeVp = new float[16], youtubeInverseVp = new float[16];
    private int hudTextureId=0, youtubeBarTextureId=0;
    private final float[] youtubeBarModel=new float[16];
    private Bitmap hudBitmap;
    private volatile boolean hudDirty=true, hudVisible=true;
    private int hudMode=0;
    private final float[] hudModel=new float[16];
    private float hudHalfWidth=.55f,hudHalfHeight=.18f;
    private boolean hudModelReady=false;
    private long gazeStartNs=0L;
    private int gazeAction=-1;
    private int scenePosLoc, sceneUvLoc, sceneMvpLoc, sceneTexLoc;
    private int distPosLoc, distUvLoc, distSceneLoc, distK1Loc, distK2Loc, distAspectLoc, distCenterLoc;
    private int eyeFbo, eyeColorTex, eyeDepthRb, fboWidth, fboHeight;
    private int vertexCount;
    private int width, height;
    private final float[] current = new float[16], center = new float[16], inverse = new float[16];
    private final float[] view = new float[16], eyeProj = new float[16], mvp = new float[16];
    private boolean hasRotation = false;
    private volatile boolean stereo = false;
    private volatile boolean touchMode=false;
    private final float[] lastSensor=new float[16], pendingView=new float[16];
    private boolean hasSensor=false,preserveOnNextSensor=false;
    private volatile int ipdMm = IPD_DEFAULT_MM;
    private volatile int barrelStrength = BARREL_DEFAULT_PCT;
    private volatile boolean needsTexture = true;
    private volatile Bitmap panoramaBitmap;
    private volatile int maxTextureSize = 4096;
    private volatile boolean textureLimitReady = false;
    private final MainActivity host;
    private long fpsWindowStartNs = 0L;
    private int fpsFrames = 0;

    PanoramaRenderer(MainActivity activity) {
      host = activity;
      Matrix.setIdentityM(current, 0);
      Matrix.setIdentityM(center, 0);
      buildSphere(72, 36);
      buildQuad();
      buildYoutubeQuad();
      Matrix.setIdentityM(youtubeTexMatrix,0);
    }

    private void buildSphere(int slices, int stacks) {
      int count = slices * stacks * 6;
      float[] p = new float[count * 3], t = new float[count * 2];
      int pi = 0, ti = 0;
      for (int y = 0; y < stacks; y++) for (int x = 0; x < slices; x++) {
        int[][] cells = {{x, y}, {x + 1, y}, {x, y + 1}, {x + 1, y}, {x + 1, y + 1}, {x, y + 1}};
        for (int[] cell : cells) {
          float u = cell[0] / (float) slices, v = cell[1] / (float) stacks;
          double lon = (u - 0.5) * Math.PI * 2, lat = (v - 0.5) * Math.PI;
          // Equirectangular panorama: increasing U must move toward screen-right,
          // not screen-left, when viewed from inside the sphere.
          p[pi++] = (float) (Math.cos(lat) * Math.sin(lon));
          p[pi++] = (float) Math.sin(lat);
          p[pi++] = (float) (-Math.cos(lat) * Math.cos(lon));
          t[ti++] = u;
          t[ti++] = v;
        }
      }
      vertexCount = count;
      vertices = ByteBuffer.allocateDirect(p.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
      vertices.put(p).position(0);
      uvs = ByteBuffer.allocateDirect(t.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
      uvs.put(t).position(0);
    }

    private void buildYoutubeQuad() {
      float[] p={-1f,-1f,0f, 1f,-1f,0f, -1f,1f,0f, 1f,-1f,0f, 1f,1f,0f, -1f,1f,0f};
      float[] t={0f,0f, 1f,0f, 0f,1f, 1f,0f, 1f,1f, 0f,1f};
      youtubeVertices=ByteBuffer.allocateDirect(p.length*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
      youtubeVertices.put(p).position(0);
      youtubeUvs=ByteBuffer.allocateDirect(t.length*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
      youtubeUvs.put(t).position(0);
    }

    private void buildQuad() {
      float[] qp = {
        -1f, -1f,  1f, -1f,  -1f,  1f,
         1f, -1f,  1f,  1f,  -1f,  1f
      };
      float[] qt = {
        0f, 0f,  1f, 0f,  0f, 1f,
        1f, 0f,  1f, 1f,  0f, 1f
      };
      quadVertices = ByteBuffer.allocateDirect(qp.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
      quadVertices.put(qp).position(0);
      quadUvs = ByteBuffer.allocateDirect(qt.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
      quadUvs.put(qt).position(0);
    }

    synchronized void updateRotation(float[] m) {
      System.arraycopy(m,0,lastSensor,0,16);hasSensor=true;
      if(touchMode)return;
      System.arraycopy(m,0,current,0,16);
      if(preserveOnNextSensor){Matrix.multiplyMM(center,0,m,0,pendingView,0);preserveOnNextSensor=false;hasRotation=true;}
      else if(!hasRotation){System.arraycopy(m,0,center,0,16);hasRotation=true;}
    }
    synchronized void switchControlMode(boolean useTouch) {
      if(touchMode==useTouch)return;
      if(useTouch){Matrix.transposeM(inverse,0,current,0);Matrix.multiplyMM(view,0,inverse,0,center,0);Matrix.setIdentityM(current,0);System.arraycopy(view,0,center,0,16);touchMode=true;}
      else{float[] preservedView=center.clone();if(hasSensor)System.arraycopy(lastSensor,0,current,0,16);else Matrix.setIdentityM(current,0);System.arraycopy(preservedView,0,pendingView,0,16);preserveOnNextSensor=true;touchMode=false;}
    }
    synchronized void updateTouchDelta(float yaw,float pitch) {
      if(!touchMode)return;Matrix.rotateM(center,0,(float)Math.toDegrees(-yaw),0f,1f,0f);Matrix.rotateM(center,0,(float)Math.toDegrees(pitch),1f,0f,0f);
    }
    private synchronized void getView(float[] out) {if(touchMode){System.arraycopy(center,0,out,0,16);return;}Matrix.transposeM(inverse,0,current,0);Matrix.multiplyMM(out,0,inverse,0,center,0);}
    int getMaxTextureSize() { return Math.max(2048, maxTextureSize); }
    boolean isTextureLimitReady() { return textureLimitReady; }
    void setStereo(boolean value) { stereo = value; }
    boolean isStereo() { return stereo; }
    void openYoutubeScreen() {
      synchronized(this) {
        getView(view);
        float[] invView=new float[16];
        if(!Matrix.invertM(invView,0,view,0))Matrix.setIdentityM(invView,0);
        float[] local=new float[16];Matrix.setIdentityM(local,0);
        Matrix.translateM(local,0,0f,0f,-3.0f);
        Matrix.scaleM(local,0,1.75f*youtubeScreenScale,0.984375f*youtubeScreenScale,1f);
        Matrix.multiplyMM(youtubeModel,0,invView,0,local,0);
        float[] barLocal=new float[16];Matrix.setIdentityM(barLocal,0);Matrix.translateM(barLocal,0,0f,-1.18f*youtubeScreenScale,-3.0f);Matrix.scaleM(barLocal,0,1.75f*youtubeScreenScale,0.19f,1f);Matrix.multiplyMM(youtubeBarModel,0,invView,0,barLocal,0);
        youtubeVisible=true;
      }
    }
    void closeYoutubeScreen() { youtubeVisible=false; }
    void releaseYoutubeSurfaceTexture() {
      SurfaceTexture st=youtubeSurfaceTexture;youtubeSurfaceTexture=null;
      if(st!=null){try{st.release();}catch(Throwable ignored){}}
    }
    synchronized float[] mapYoutubeTouch(float x,float y,int viewWidth,int viewHeight) {
      if(!youtubeVisible||viewWidth<=0||viewHeight<=0)return null;
      float[] invCurrent=new float[16],viewNow=new float[16],projection=new float[16];
      float[] vp=new float[16],modelViewProjection=new float[16],inverseMvp=new float[16];
      getView(viewNow);
      int renderWidth=stereo?Math.max(1,viewWidth/2):viewWidth;
      float touchX=stereo?(x>=renderWidth?x-renderWidth:x):x;
      Matrix.perspectiveM(projection,0,75f,renderWidth/(float)viewHeight,0.1f,100f);
      Matrix.multiplyMM(vp,0,projection,0,viewNow,0);
      Matrix.multiplyMM(modelViewProjection,0,vp,0,youtubeModel,0);
      if(!Matrix.invertM(inverseMvp,0,modelViewProjection,0))return null;
      float nx=(touchX/(float)renderWidth)*2f-1f, ny=1f-(y/(float)viewHeight)*2f;
      float[] near={nx,ny,-1f,1f},far={nx,ny,1f,1f};
      float[] a=new float[4],b=new float[4];
      Matrix.multiplyMV(a,0,inverseMvp,0,near,0);
      Matrix.multiplyMV(b,0,inverseMvp,0,far,0);
      if(Math.abs(a[3])<1e-6f||Math.abs(b[3])<1e-6f)return null;
      for(int i=0;i<3;i++){a[i]/=a[3];b[i]/=b[3];}
      float[] origin={youtubeModel[12],youtubeModel[13],youtubeModel[14]};
      float[] normal={youtubeModel[8],youtubeModel[9],youtubeModel[10]};
      float[] dir={b[0]-a[0],b[1]-a[1],b[2]-a[2]};
      float denom=dir[0]*normal[0]+dir[1]*normal[1]+dir[2]*normal[2];
      if(Math.abs(denom)<1e-6f)return null;
      float t=((origin[0]-a[0])*normal[0]+(origin[1]-a[1])*normal[1]+(origin[2]-a[2])*normal[2])/denom;
      if(t<0f)return null;
      float[] world={a[0]+t*dir[0],a[1]+t*dir[1],a[2]+t*dir[2],1f};
      float[] invModel=new float[16];if(!Matrix.invertM(invModel,0,youtubeModel,0))return null;
      float[] localHit=new float[4];Matrix.multiplyMV(localHit,0,invModel,0,world,0);
      if(Math.abs(localHit[0])>1f||Math.abs(localHit[1])>1f)return null;
      return new float[]{(localHit[0]+1f)*YoutubeVirtualDisplay.WIDTH*0.5f,
                         (1f-localHit[1])*YoutubeVirtualDisplay.HEIGHT*0.5f};
    }
    void setIpd(int value) { ipdMm = Math.max(IPD_MIN_MM, Math.min(IPD_MAX_MM, value)); }
    void setBarrelStrength(int value) { barrelStrength = Math.max(0, Math.min(100, value)); }
    synchronized void recenter() {
      System.arraycopy(current, 0, center, 0, 16);
    }
    synchronized void setPanorama(Bitmap b) {
      // Keep the decoded bitmap alive so a recreated EGL context can rebuild its GL texture.
      Bitmap previous = panoramaBitmap;
      panoramaBitmap = b;
      needsTexture = true;
      if (previous != null && previous != b) previous.recycle();
    }

    @Override public void onSurfaceCreated(GL10 unused, EGLConfig config) {
      int[] maxSize = new int[1];
      GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, maxSize, 0);
      maxTextureSize = maxSize[0] > 0 ? maxSize[0] : 4096;
      textureLimitReady = true;
      final int detectedTextureLimit = maxTextureSize;
      host.runOnUiThread(() -> host.onGlContextReady(detectedTextureLimit));
      Log.i(TAG, "GL_MAX_TEXTURE_SIZE=" + maxTextureSize);
      needsTexture = true;
      eyeFbo = 0; eyeColorTex = 0; eyeDepthRb = 0; fboWidth = 0; fboHeight = 0;
      GLES20.glClearColor(0.01f, 0.025f, 0.04f, 1f);
      GLES20.glEnable(GLES20.GL_DEPTH_TEST);
      GLES20.glDisable(GLES20.GL_CULL_FACE);

      sceneProgram = buildProgram(SCENE_VERT, SCENE_FRAG);
      if (sceneProgram != 0) {
        scenePosLoc = GLES20.glGetAttribLocation(sceneProgram, "aPosition");
        sceneUvLoc = GLES20.glGetAttribLocation(sceneProgram, "aTex");
        sceneMvpLoc = GLES20.glGetUniformLocation(sceneProgram, "uMvp");
        sceneTexLoc = GLES20.glGetUniformLocation(sceneProgram, "uTexture");
      }

      youtubeProgram = buildProgram(YOUTUBE_VERT,YOUTUBE_FRAG);
      if(youtubeProgram!=0) {
        youtubePositionLoc=GLES20.glGetAttribLocation(youtubeProgram,"aPosition");
        youtubeUvLoc=GLES20.glGetAttribLocation(youtubeProgram,"aTex");
        youtubeMvpLoc=GLES20.glGetUniformLocation(youtubeProgram,"uMvp");
        youtubeTexMatrixLoc=GLES20.glGetUniformLocation(youtubeProgram,"uTexMatrix");
        youtubeSamplerLoc=GLES20.glGetUniformLocation(youtubeProgram,"uVideo");
      }
      distortionProgram = buildProgram(DIST_VERT, DIST_FRAG);
      if (distortionProgram != 0) {
        distPosLoc = GLES20.glGetAttribLocation(distortionProgram, "aQuadPos");
        distUvLoc = GLES20.glGetAttribLocation(distortionProgram, "aQuadUv");
        distSceneLoc = GLES20.glGetUniformLocation(distortionProgram, "uScene");
        distK1Loc = GLES20.glGetUniformLocation(distortionProgram, "uK1");
        distK2Loc = GLES20.glGetUniformLocation(distortionProgram, "uK2");
        distAspectLoc = GLES20.glGetUniformLocation(distortionProgram, "uAspectScale");
        distCenterLoc = GLES20.glGetUniformLocation(distortionProgram, "uLensCenter");
      }

      int[] tex = new int[1];
      GLES20.glGenTextures(1, tex, 0);
      texture = tex[0];
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
      // The real bundled panorama is uploaded asynchronously when decoding completes.
      int[] barIds=new int[1];GLES20.glGenTextures(1,barIds,0);youtubeBarTextureId=barIds[0];GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,youtubeBarTextureId);GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
      Bitmap barBitmap=Bitmap.createBitmap(1024,256,Bitmap.Config.ARGB_8888);Canvas bc=new Canvas(barBitmap);Paint bp=new Paint(Paint.ANTI_ALIAS_FLAG);bp.setColor(0xEE101923);bc.drawRoundRect(4,8,1020,248,48,48,bp);bp.setColor(0xFF35C8E8);bp.setTextAlign(Paint.Align.CENTER);bp.setTextSize(42);String[] bt={"رجوع","بحث","+","−","إغلاق","↔"};for(int i=0;i<6;i++)bc.drawText(bt[i],85+i*170,154,bp);android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,barBitmap,0);barBitmap.recycle();
      int[] hudIds=new int[1];GLES20.glGenTextures(1,hudIds,0);hudTextureId=hudIds[0];GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,hudTextureId);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);hudDirty=true;
      createYoutubeSurfaceTexture();
    }

    private void createYoutubeSurfaceTexture() {
      if(youtubeSurfaceTexture!=null){try{youtubeSurfaceTexture.release();}catch(Throwable ignored){}youtubeSurfaceTexture=null;}
      int[] ids=new int[1];GLES20.glGenTextures(1,ids,0);youtubeTextureId=ids[0];
      GLES20.glBindTexture(GL_TEXTURE_EXTERNAL_OES,youtubeTextureId);
      GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);
      GLES20.glTexParameteri(GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
      try {
        youtubeSurfaceTexture=new SurfaceTexture(youtubeTextureId);
        youtubeSurfaceTexture.setDefaultBufferSize(YoutubeVirtualDisplay.WIDTH,YoutubeVirtualDisplay.HEIGHT);
        youtubeSurfaceTexture.setOnFrameAvailableListener(st->{youtubeFrameAvailable=true;if(host.gl!=null)host.gl.requestRender();});
        SurfaceTexture ready=youtubeSurfaceTexture;
        host.runOnUiThread(()->host.onYoutubeSurfaceReady(ready));
      } catch(Throwable error) { Log.e(TAG,"Unable to create YouTube SurfaceTexture",error); }
    }

    private int buildProgram(String vertSrc, String fragSrc) {
      int vs = compileShader(GLES20.GL_VERTEX_SHADER, vertSrc);
      int fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragSrc);
      if (vs == 0 || fs == 0) {
        if (vs != 0) GLES20.glDeleteShader(vs);
        if (fs != 0) GLES20.glDeleteShader(fs);
        return 0;
      }
      int prog = GLES20.glCreateProgram();
      GLES20.glAttachShader(prog, vs);
      GLES20.glAttachShader(prog, fs);
      GLES20.glLinkProgram(prog);
      int[] status = new int[1];
      GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0);
      GLES20.glDeleteShader(vs);
      GLES20.glDeleteShader(fs);
      if (status[0] == 0) {
        Log.e(TAG, "Program link failed: " + GLES20.glGetProgramInfoLog(prog));
        GLES20.glDeleteProgram(prog);
        return 0;
      }
      return prog;
    }

    private int compileShader(int type, String src) {
      int s = GLES20.glCreateShader(type);
      GLES20.glShaderSource(s, src);
      GLES20.glCompileShader(s);
      int[] status = new int[1];
      GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, status, 0);
      if (status[0] == 0) {
        Log.e(TAG, "Shader compile failed: " + GLES20.glGetShaderInfoLog(s));
        GLES20.glDeleteShader(s);
        return 0;
      }
      return s;
    }

    private void deleteEyeFbo() {
      if (eyeFbo != 0) {
        int[] ids = {eyeFbo};
        GLES20.glDeleteFramebuffers(1, ids, 0);
        eyeFbo = 0;
      }
      if (eyeColorTex != 0) {
        int[] ids = {eyeColorTex};
        GLES20.glDeleteTextures(1, ids, 0);
        eyeColorTex = 0;
      }
      if (eyeDepthRb != 0) {
        int[] ids = {eyeDepthRb};
        GLES20.glDeleteRenderbuffers(1, ids, 0);
        eyeDepthRb = 0;
      }
      fboWidth = 0;
      fboHeight = 0;
    }

    private boolean ensureEyeFbo(int w, int h) {
      if (w <= 0 || h <= 0) return false;
      if (eyeFbo != 0 && fboWidth == w && fboHeight == h) return true;
      deleteEyeFbo();

      int[] tex = new int[1];
      GLES20.glGenTextures(1, tex, 0);
      eyeColorTex = tex[0];
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, eyeColorTex);
      GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0,
        GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

      int[] rb = new int[1];
      GLES20.glGenRenderbuffers(1, rb, 0);
      eyeDepthRb = rb[0];
      GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, eyeDepthRb);
      GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER, GLES20.GL_DEPTH_COMPONENT16, w, h);

      int[] fb = new int[1];
      GLES20.glGenFramebuffers(1, fb, 0);
      eyeFbo = fb[0];
      GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, eyeFbo);
      GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
        GLES20.GL_TEXTURE_2D, eyeColorTex, 0);
      GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_DEPTH_ATTACHMENT,
        GLES20.GL_RENDERBUFFER, eyeDepthRb);

      int fbStatus = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER);
      GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
      if (fbStatus != GLES20.GL_FRAMEBUFFER_COMPLETE) {
        Log.e(TAG, "Eye FBO incomplete: 0x" + Integer.toHexString(fbStatus));
        deleteEyeFbo();
        return false;
      }
      fboWidth = w;
      fboHeight = h;
      return true;
    }

    private void upload(Bitmap b) {
      if (b == null || b.isRecycled()) return;
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
      android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0);
      GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
    }

    @Override public void onSurfaceChanged(GL10 unused, int w, int h) {
      width = w;
      height = h;
      GLES20.glViewport(0, 0, w, h);
    }

    private void drawYoutubeBar(int eyeW){if(!youtubeVisible||youtubeBarTextureId==0)return;getView(view);float[] tmp=new float[16];Matrix.multiplyMM(tmp,0,view,0,youtubeBarModel,0);Matrix.multiplyMM(mvp,0,eyeProj,0,tmp,0);GLES20.glDisable(GLES20.GL_DEPTH_TEST);GLES20.glUseProgram(sceneProgram);youtubeVertices.position(0);youtubeUvs.position(0);GLES20.glEnableVertexAttribArray(scenePosLoc);GLES20.glVertexAttribPointer(scenePosLoc,3,GLES20.GL_FLOAT,false,0,youtubeVertices);GLES20.glEnableVertexAttribArray(sceneUvLoc);GLES20.glVertexAttribPointer(sceneUvLoc,2,GLES20.GL_FLOAT,false,0,youtubeUvs);GLES20.glUniformMatrix4fv(sceneMvpLoc,1,false,mvp,0);GLES20.glActiveTexture(GLES20.GL_TEXTURE0);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,youtubeBarTextureId);GLES20.glUniform1i(sceneTexLoc,0);GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,6);GLES20.glDisableVertexAttribArray(scenePosLoc);GLES20.glDisableVertexAttribArray(sceneUvLoc);GLES20.glEnable(GLES20.GL_DEPTH_TEST);}
    float[] mapYoutubeBarTouch(float x,float y,int w,int h){if(!youtubeVisible)return null;return mapPlaneTouch(x,y,w,h,youtubeBarModel,1.75f*youtubeScreenScale,.19f);}
    void activateYoutubeBar(float x,float y){int index=Math.min(5,Math.max(0,(int)(x/170.7f)));if(index==0)host.runOnUiThread(()->{if(host.youtubeDisplay!=null)host.youtubeDisplay.goBack();});else if(index==1)host.runOnUiThread(()->host.showYoutubeSearchInput());else if(index==2)zoomYoutube(1.12f);else if(index==3)zoomYoutube(.89f);else if(index==4)host.runOnUiThread(()->host.closeYoutube());}
    void zoomYoutube(float factor){youtubeScreenScale=Math.max(.65f,Math.min(1.6f,youtubeScreenScale*factor));float[] v=new float[16],iv=new float[16],local=new float[16],bar=new float[16];getView(v);Matrix.invertM(iv,0,v,0);Matrix.setIdentityM(local,0);Matrix.translateM(local,0,0,0,-3f);Matrix.scaleM(local,0,1.75f*youtubeScreenScale,.984375f*youtubeScreenScale,1);Matrix.multiplyMM(youtubeModel,0,iv,0,local,0);Matrix.setIdentityM(bar,0);Matrix.translateM(bar,0,0,-1.18f*youtubeScreenScale,-3f);Matrix.scaleM(bar,0,1.75f*youtubeScreenScale,.19f,1);Matrix.multiplyMM(youtubeBarModel,0,iv,0,bar,0);}
    void moveYoutubeScreen(float dx,float dy){float sx=dx/Math.max(1,width)*3.5f,sy=-dy/Math.max(1,height)*2f;youtubeModel[12]+=sx;youtubeModel[13]+=sy;youtubeBarModel[12]+=sx;youtubeBarModel[13]+=sy;}

    private void drawHud(int eyeW) {
      if(!hudVisible||hudTextureId==0||sceneProgram==0)return;getView(view);
      float[] invView=new float[16],local=new float[16],tmp=new float[16];
      if(!hudModelReady){Matrix.invertM(invView,0,view,0);Matrix.setIdentityM(local,0);
        if(youtubeVisible){hudHalfWidth=.55f;hudHalfHeight=.15f;Matrix.translateM(local,0,0f,-1.82f,-2.25f);Matrix.scaleM(local,0,hudHalfWidth,hudHalfHeight,1f);}
        else{hudHalfWidth=.55f;hudHalfHeight=.18f;Matrix.translateM(local,0,0f,-0.72f,-2.25f);Matrix.scaleM(local,0,hudHalfWidth,hudHalfHeight,1f);}
        Matrix.multiplyMM(hudModel,0,invView,0,local,0);hudModelReady=true;
      }
      Matrix.multiplyMM(tmp,0,view,0,hudModel,0);Matrix.multiplyMM(mvp,0,eyeProj,0,tmp,0);GLES20.glDisable(GLES20.GL_DEPTH_TEST);GLES20.glUseProgram(sceneProgram);
      youtubeVertices.position(0);youtubeUvs.position(0);GLES20.glEnableVertexAttribArray(scenePosLoc);GLES20.glVertexAttribPointer(scenePosLoc,3,GLES20.GL_FLOAT,false,0,youtubeVertices);
      GLES20.glEnableVertexAttribArray(sceneUvLoc);GLES20.glVertexAttribPointer(sceneUvLoc,2,GLES20.GL_FLOAT,false,0,youtubeUvs);GLES20.glUniformMatrix4fv(sceneMvpLoc,1,false,mvp,0);
      GLES20.glActiveTexture(GLES20.GL_TEXTURE0);GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,hudTextureId);GLES20.glUniform1i(sceneTexLoc,0);GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,6);
      GLES20.glDisableVertexAttribArray(scenePosLoc);GLES20.glDisableVertexAttribArray(sceneUvLoc);GLES20.glEnable(GLES20.GL_DEPTH_TEST);updateGazeSelection();
    }
    private void uploadHud(){
      if(hudBitmap!=null)hudBitmap.recycle();hudBitmap=Bitmap.createBitmap(1024,256,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(hudBitmap);Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
      p.setColor(0xDD111C27);canvas.drawRoundRect(8,8,1016,248,42,42,p);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(3);p.setColor(0xAA35C8E8);canvas.drawRoundRect(8,8,1016,248,42,42,p);p.setStyle(Paint.Style.FILL);
      String[] icons={"◈","⚙","◎","VR","▶"};
      for(int i=0;i<5;i++){float x=102.4f+i*204.8f;p.setColor(0xFF35C8E8);canvas.drawCircle(x,196,38,p);p.setColor(-1);p.setTextAlign(Paint.Align.CENTER);p.setTextSize(44);canvas.drawText(icons[i],x,212,p);}
      if(hudMode==1||hudMode==2){p.setColor(0xEE111C27);canvas.drawRoundRect(80,12,944,135,34,34,p);p.setColor(-1);p.setTextAlign(Paint.Align.CENTER);p.setTextSize(36);if(hudMode==1){canvas.drawText("اختر البيئة",512,48,p);String[] env={"الغابة","الضباب","المخيم","ليل","Aarfontein"};for(int i=0;i<5;i++)canvas.drawText(env[i],170+i*170,112,p);}else{canvas.drawText("الإعدادات",512,38,p);p.setTextSize(22);canvas.drawText("التحكم لمس / جيروسكوب",512,64,p);canvas.drawText("عكس أفقي        عكس رأسي",512,88,p);canvas.drawText("IPD  −                  +",512,111,p);canvas.drawText("العدسات  −        +       ضبط",512,133,p);}}
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,hudTextureId);android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,hudBitmap,0);hudDirty=false;
    }
    void setHudVisible(boolean v){if(v&&!hudVisible)hudModelReady=false;hudVisible=v;hudDirty=true;if(v&&youtubeVisible&&host.gl!=null)host.gl.postDelayed(()->{if(youtubeVisible&&hudMode==0) setHudVisible(false);},4500L);} boolean isHudVisible(){return hudVisible;}
    void setHudMode(int mode){hudMode=mode;hudVisible=true;hudModelReady=false;hudDirty=true;if(youtubeVisible&&mode==0&&host.gl!=null)host.gl.postDelayed(()->{if(youtubeVisible&&hudMode==0)setHudVisible(false);},4500L);}
    int getHudMode(){return hudMode;}
    void activateGazeHud(){if(gazeAction>=0)host.handleHudAction(gazeAction);}
    synchronized float[] mapHudTouch(float x,float y,int vw,int vh){return mapPlaneTouch(x,y,vw,vh,hudModel,hudHalfWidth,hudHalfHeight);}
    private float[] mapPlaneTouch(float x,float y,int vw,int vh,float[] model,float hw,float hh){if(vw<=0||vh<=0)return null;int rw=stereo?Math.max(1,vw/2):vw;float tx=stereo?(x>=rw?x-rw:x):x;float[] v=new float[16],pr=new float[16],mv=new float[16],tmp=new float[16],inv=new float[16],a=new float[4],b=new float[4];getView(v);Matrix.perspectiveM(pr,0,75f,rw/(float)vh,.1f,100f);Matrix.multiplyMM(tmp,0,v,0,model,0);Matrix.multiplyMM(mv,0,pr,0,tmp,0);if(!Matrix.invertM(inv,0,mv,0))return null;float nx=tx/(float)rw*2-1,ny=1-y/(float)vh*2;Matrix.multiplyMV(a,0,inv,0,new float[]{nx,ny,-1,1},0);Matrix.multiplyMV(b,0,inv,0,new float[]{nx,ny,1,1},0);if(Math.abs(a[3])<1e-6||Math.abs(b[3])<1e-6)return null;for(int i=0;i<3;i++){a[i]/=a[3];b[i]/=b[3];}float[] n={model[8],model[9],model[10]},o={model[12],model[13],model[14]},d={b[0]-a[0],b[1]-a[1],b[2]-a[2]};float den=d[0]*n[0]+d[1]*n[1]+d[2]*n[2];if(Math.abs(den)<1e-6)return null;float t=((o[0]-a[0])*n[0]+(o[1]-a[1])*n[1]+(o[2]-a[2])*n[2])/den;if(t<0)return null;float[] w={a[0]+t*d[0],a[1]+t*d[1],a[2]+t*d[2],1},im=new float[16],h=new float[4];if(!Matrix.invertM(im,0,model,0))return null;Matrix.multiplyMV(h,0,im,0,w,0);if(Math.abs(h[0])>hw||Math.abs(h[1])>hh)return null;return new float[]{(h[0]/hw+1)*512,(1-h[1]/hh)*128};}
    void activateHudAt(float x,float y){int a=hitHud(x,y);if(a>=0)host.runOnUiThread(()->host.handleHudAction(a));}
    private int hitHud(float x,float y){if(y>145)return Math.min(4,Math.max(0,(int)(x/204.8f)));if(hudMode==1&&y<135)return 10+Math.min(4,Math.max(0,(int)((x-80)/172.8f)));if(hudMode==2&&y<145){if(y<55)return 20;if(y<85)return x<512?22:23;if(y<115)return x<512?24:25;return x<340?26:(x<680?27:28);}return -1;}
    private void updateGazeSelection(){if(!hudVisible)return;float[] xy=mapGazeToHud();if(xy==null){gazeAction=-1;gazeStartNs=0;return;}int a=hitHud(xy[0],xy[1]);if(a<0){gazeAction=-1;gazeStartNs=0;return;}long now=System.nanoTime();if(a!=gazeAction){gazeAction=a;gazeStartNs=now;}else if(now-gazeStartNs>900_000_000L){gazeStartNs=now+3_000_000_000L;host.runOnUiThread(()->host.handleHudAction(a));}}
    private float[] mapGazeToHud(){float[] v=new float[16],iv=new float[16],o={0,0,0,1},d={0,0,-1,0},wo=new float[4],wd=new float[4];getView(v);Matrix.invertM(iv,0,v,0);Matrix.multiplyMV(wo,0,iv,0,o,0);Matrix.multiplyMV(wd,0,iv,0,d,0);float[] n={hudModel[8],hudModel[9],hudModel[10]},p={hudModel[12],hudModel[13],hudModel[14]};float den=wd[0]*n[0]+wd[1]*n[1]+wd[2]*n[2];if(Math.abs(den)<1e-6)return null;float t=((p[0]-wo[0])*n[0]+(p[1]-wo[1])*n[1]+(p[2]-wo[2])*n[2])/den;if(t<0)return null;float[] pt={wo[0]+t*wd[0],wo[1]+t*wd[1],wo[2]+t*wd[2],1},im=new float[16],loc=new float[4];if(!Matrix.invertM(im,0,hudModel,0))return null;Matrix.multiplyMV(loc,0,im,0,pt,0);if(Math.abs(loc[0])>hudHalfWidth||Math.abs(loc[1])>hudHalfHeight)return null;return new float[]{(loc[0]/hudHalfWidth+1)*512,(1-loc[1]/hudHalfHeight)*128};}

    private void drawYoutubeScreen(int eyeW) {
      if(!youtubeVisible||youtubeProgram==0||youtubeTextureId==0||youtubeSurfaceTexture==null)return;
      getView(view);
      Matrix.multiplyMM(youtubeTemp,0,view,0,youtubeModel,0);
      Matrix.multiplyMM(mvp,0,eyeProj,0,youtubeTemp,0);
      GLES20.glDisable(GLES20.GL_DEPTH_TEST);
      GLES20.glUseProgram(youtubeProgram);
      youtubeVertices.position(0);youtubeUvs.position(0);
      GLES20.glEnableVertexAttribArray(youtubePositionLoc);
      GLES20.glVertexAttribPointer(youtubePositionLoc,3,GLES20.GL_FLOAT,false,0,youtubeVertices);
      GLES20.glEnableVertexAttribArray(youtubeUvLoc);
      GLES20.glVertexAttribPointer(youtubeUvLoc,2,GLES20.GL_FLOAT,false,0,youtubeUvs);
      GLES20.glUniformMatrix4fv(youtubeMvpLoc,1,false,mvp,0);
      GLES20.glUniformMatrix4fv(youtubeTexMatrixLoc,1,false,youtubeTexMatrix,0);
      GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
      GLES20.glBindTexture(GL_TEXTURE_EXTERNAL_OES,youtubeTextureId);
      GLES20.glUniform1i(youtubeSamplerLoc,0);
      GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,6);
      GLES20.glDisableVertexAttribArray(youtubePositionLoc);
      GLES20.glDisableVertexAttribArray(youtubeUvLoc);
      GLES20.glEnable(GLES20.GL_DEPTH_TEST);
    }

    private void drawSphere(int eyeW) {
      GLES20.glUseProgram(sceneProgram);
      vertices.position(0);
      uvs.position(0);
      GLES20.glEnableVertexAttribArray(scenePosLoc);
      GLES20.glVertexAttribPointer(scenePosLoc, 3, GLES20.GL_FLOAT, false, 0, vertices);
      GLES20.glEnableVertexAttribArray(sceneUvLoc);
      GLES20.glVertexAttribPointer(sceneUvLoc, 2, GLES20.GL_FLOAT, false, 0, uvs);
      GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
      GLES20.glUniform1i(sceneTexLoc, 0);

      // Monoscopic 360° panorama is at optical infinity: both eyes must share the
      // exact same orientation and camera position to avoid unit-sphere parallax.
      // IPD adjusts the lens optical centers (uLensCenter) in the distortion pass.
      Matrix.perspectiveM(eyeProj, 0, 75f, eyeW / (float) Math.max(1, height), 0.1f, 100f);
      Matrix.multiplyMM(mvp, 0, eyeProj, 0, view, 0);
      GLES20.glUniformMatrix4fv(sceneMvpLoc, 1, false, mvp, 0);
      GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, vertexCount);

      GLES20.glDisableVertexAttribArray(scenePosLoc);
      GLES20.glDisableVertexAttribArray(sceneUvLoc);
      drawYoutubeScreen(eyeW);
      drawYoutubeBar(eyeW);
      drawHud(eyeW);
    }

    private void drawDistortedEye(int eye, int eyeW, float k1, float k2, float shift) {
      GLES20.glUseProgram(distortionProgram);
      quadVertices.position(0);
      quadUvs.position(0);
      GLES20.glEnableVertexAttribArray(distPosLoc);
      GLES20.glVertexAttribPointer(distPosLoc, 2, GLES20.GL_FLOAT, false, 0, quadVertices);
      GLES20.glEnableVertexAttribArray(distUvLoc);
      GLES20.glVertexAttribPointer(distUvLoc, 2, GLES20.GL_FLOAT, false, 0, quadUvs);

      GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, eyeColorTex);
      GLES20.glUniform1i(distSceneLoc, 0);
      GLES20.glUniform1f(distK1Loc, k1);
      GLES20.glUniform1f(distK2Loc, k2);

      float minDim = Math.max(1f, Math.min(eyeW, height));
      GLES20.glUniform2f(distAspectLoc, eyeW / minDim, height / minDim);
      float centerX = eye == 0 ? (0.5f + shift) : (0.5f - shift);
      GLES20.glUniform2f(distCenterLoc, centerX, 0.5f);
      GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);

      GLES20.glDisableVertexAttribArray(distPosLoc);
      GLES20.glDisableVertexAttribArray(distUvLoc);
    }

    @Override public void onDrawFrame(GL10 unused) {
      long fpsNow = System.nanoTime();
      if (fpsWindowStartNs == 0L) fpsWindowStartNs = fpsNow;
      fpsFrames++;
      long fpsElapsed = fpsNow - fpsWindowStartNs;
      if (fpsElapsed >= 1_000_000_000L) {
        final int measuredFps = Math.round(fpsFrames * 1_000_000_000f / fpsElapsed);
        fpsFrames = 0; fpsWindowStartNs = fpsNow;
        final String touchStats = host.youtubeRequested ? host.consumeTouchLatencyStats() : "touch=inactive";
        if(host.youtubeRequested) Log.i(TAG,"YouTube telemetry: render_fps="+measuredFps+", "+touchStats);
        host.runOnUiThread(() -> {
          if (System.currentTimeMillis() < host.fpsDisplayUntil && !host.youtubeRequested && !host.isGlassesMode()) {
            String stats="FPS: " + measuredFps;
            if(host.youtubeRequested)stats+="  •  "+touchStats;
            host.fpsLabel.setText(stats);
            host.fpsLabel.setVisibility(View.VISIBLE);
          } else host.fpsLabel.setVisibility(View.GONE);
        });
      }
      if (needsTexture) {
        synchronized (this) {
          Bitmap image = panoramaBitmap;
          if (image != null && !image.isRecycled()) {
            upload(image);
            needsTexture = false;
            host.runOnUiThread(() -> {
              host.loading.setVisibility(View.GONE);
              host.status.setText(host.currentEnvironmentTitle() + " • Poly Haven • CC0"); host.status.setVisibility(View.VISIBLE); host.status.postDelayed(() -> host.status.setVisibility(View.GONE), 3000L);
            });
          }
        }
      }
      if (sceneProgram == 0 || width <= 0 || height <= 0) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        return;
      }

      // current and center are full 3-axis orientation matrices. Never
      // extract/clamp yaw: the matrix preserves continuous 360-degree turns.
      // Sensor-to-world is orthonormal, so transpose is its true inverse.
      // center is captured only on the first sensor sample or button press.
      getView(view);

      if(hudDirty && hudTextureId!=0) uploadHud();
      if(youtubeFrameAvailable && youtubeSurfaceTexture!=null) {
        youtubeFrameAvailable=false;
        try { youtubeSurfaceTexture.updateTexImage();youtubeSurfaceTexture.getTransformMatrix(youtubeTexMatrix); }
        catch(Throwable error){Log.w(TAG,"YouTube frame update failed",error);}
      }
      boolean useStereo = stereo;
      int eyeW = useStereo ? Math.max(1, width / 2) : width;

      if (useStereo && distortionProgram != 0 && ensureEyeFbo(eyeW, height)) {
        DisplayMetrics dm = host.getResources().getDisplayMetrics();
        float xdpi = dm.xdpi > 50f ? dm.xdpi : dm.densityDpi;
        float ipdPx = ipdMm * (xdpi / 25.4f);
        float shift = (eyeW - ipdPx) * 0.5f / Math.max(1f, eyeW);
        shift = Math.max(-0.12f, Math.min(0.12f, shift));

        float strength = barrelStrength / 100f;
        float k1 = strength * 0.36f;
        float k2 = strength * 0.14f;

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        GLES20.glViewport(0, 0, width, height);
        GLES20.glClearColor(0f, 0f, 0f, 1f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);

        for (int eye = 0; eye < 2; eye++) {
          // 1. Render undistorted eye scene into offscreen FBO.
          GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, eyeFbo);
          GLES20.glViewport(0, 0, eyeW, height);
          GLES20.glEnable(GLES20.GL_DEPTH_TEST);
          GLES20.glClearColor(0.01f, 0.025f, 0.04f, 1f);
          GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
          drawSphere(eyeW);

          // 2. Present barrel pre-distorted eye onto screen half.
          GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
          GLES20.glViewport(eye * eyeW, 0, eyeW, height);
          GLES20.glDisable(GLES20.GL_DEPTH_TEST);
          drawDistortedEye(eye, eyeW, k1, k2, shift);
        }
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        GLES20.glViewport(0, 0, width, height);
      } else {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
        GLES20.glClearColor(0.01f, 0.025f, 0.04f, 1f);
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        GLES20.glEnable(GLES20.GL_DEPTH_TEST);
        int eyes = useStereo ? 2 : 1;
        for (int eye = 0; eye < eyes; eye++) {
          GLES20.glViewport(useStereo ? eye * eyeW : 0, 0, eyeW, height);
          drawSphere(eyeW);
        }
        GLES20.glViewport(0, 0, width, height);
      }
    }
  }
}