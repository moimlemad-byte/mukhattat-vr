package app.mukhattat;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
  private TextView ipdLabel, distortionLabel;
  private LinearLayout opticsPanel, settingsPanel, toolRail, environmentItems;
  private ScrollView settingsScroll;
  private FrameLayout settingsShell;
  private FrameLayout homeScreen;
  private LinearLayout settingsSections;
  private HorizontalScrollView environmentScroll;
  private FrameLayout environmentsPanel;
  private boolean environmentOpenedFromSettings = false;
  private TextView orientationSummary;
  private boolean invertHorizontal, invertVertical;
  private LinearLayout[] toolbarButtons;
  private volatile boolean panoramaLoadStarted = false;
  private TextView fpsLabel;
  private volatile long fpsDisplayUntil;
  private String selectedEnvironment = "forest_slope";
  private boolean touchControl = false;
  private float touchLastX, touchLastY, touchYaw, touchPitch;
  private View eyeDivider;
  private SharedPreferences prefs;
  private YouTubeFloatingWindow youtubeWindow;
  private int preferredOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    prefs = getSharedPreferences("vr_settings", MODE_PRIVATE);
    preferredOrientation = prefs.getInt("preferred_orientation", ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    if (preferredOrientation != ActivityInfo.SCREEN_ORIENTATION_PORTRAIT && preferredOrientation != ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE) preferredOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
    setRequestedOrientation(preferredOrientation);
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


      if (environmentsPanel != null) {
        FrameLayout.LayoutParams ep = (FrameLayout.LayoutParams) environmentsPanel.getLayoutParams();
        ep.bottomMargin = safeBottom + dp(132); environmentsPanel.setLayoutParams(ep);
      }
      return insets;
    });


    // Three-card settings overlay based on mukhattat_settings.html.
    settingsPanel = new LinearLayout(this);
    settingsPanel.setOrientation(LinearLayout.VERTICAL);
    settingsPanel.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
    settingsPanel.setPadding(settingsDp(18), settingsDp(16), settingsDp(18), settingsDp(16));

    settingsScroll = new ScrollView(this);
    settingsScroll.setFillViewport(true);
    settingsScroll.setVerticalScrollBarEnabled(false);
    settingsScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
    settingsScroll.setClipToOutline(true);
    settingsScroll.setBackground(settingsRoundRect(0xEE171512, 26, 0x00000000, 0));
    settingsScroll.addView(settingsPanel, new ScrollView.LayoutParams(-1, -2));

    settingsShell = new FrameLayout(this);
    settingsShell.setBackgroundColor(0x00000000);
    FrameLayout.LayoutParams settingsFrame = new FrameLayout.LayoutParams(-1, -1);
    settingsFrame.setMargins(settingsDp(22), settingsDp(18), settingsDp(22), settingsDp(18));
    settingsShell.addView(settingsScroll, settingsFrame);
    settingsShell.setVisibility(View.GONE);
    root.addView(settingsShell, new FrameLayout.LayoutParams(-1, -1));

    LinearLayout settingsHeader = new LinearLayout(this);
    settingsHeader.setOrientation(LinearLayout.HORIZONTAL);
    settingsHeader.setGravity(Gravity.CENTER_VERTICAL);
    settingsHeader.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
    TextView settingsTitle = new TextView(this);
    settingsTitle.setText("ضبط مُخطَّط");
    settingsTitle.setTextColor(0xfff6efe2);
    settingsTitle.setTextSize(settingsSp(20));
    settingsTitle.setTypeface(null, android.graphics.Typeface.BOLD);
    settingsHeader.addView(settingsTitle, new LinearLayout.LayoutParams(0, settingsDp(32), 1f));
    TextView closeSettingsButton = new TextView(this);
    closeSettingsButton.setText("×");
    closeSettingsButton.setTextColor(0xfff6efe2);
    closeSettingsButton.setTextSize(settingsSp(20));
    closeSettingsButton.setGravity(Gravity.CENTER);
    closeSettingsButton.setBackground(settingsRoundRect(0x14ffffff, 16, 0x00000000, 0));
    settingsHeader.addView(closeSettingsButton, new LinearLayout.LayoutParams(settingsDp(32), settingsDp(32)));
    settingsPanel.addView(settingsHeader, new LinearLayout.LayoutParams(-1, settingsDp(32)));

    Runnable closeSettings = () -> {
      settingsScroll.setVisibility(View.GONE);
      settingsShell.setVisibility(View.GONE);
      if (homeScreen != null) homeScreen.setVisibility(View.VISIBLE);
      if (toolRail != null) toolRail.setVisibility(View.VISIBLE);
      setToolbarSelection(null);
    };
    closeSettingsButton.setOnClickListener(v -> closeSettings.run());

    LinearLayout settingsCards = new LinearLayout(this);
    settingsCards.setOrientation(LinearLayout.HORIZONTAL);
    settingsCards.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
    LinearLayout.LayoutParams cardsParams = new LinearLayout.LayoutParams(-1, -2);
    cardsParams.topMargin = settingsDp(12);
    settingsPanel.addView(settingsCards, cardsParams);

    // Right card: headset optics. Values are loaded from persisted preferences.
    LinearLayout headsetCard = createSettingsCard("النظارة", "⌑");
    LinearLayout.LayoutParams headsetParams = new LinearLayout.LayoutParams(0, -2, 1f);
    headsetParams.leftMargin = settingsDp(6);
    headsetParams.rightMargin = settingsDp(6);
    settingsCards.addView(headsetCard, headsetParams);
    int initialIpd = Math.max(IPD_MIN_MM, Math.min(IPD_MAX_MM, prefs.getInt("ipd", IPD_DEFAULT_MM)));
    int initialDistortion = Math.max(0, Math.min(100, prefs.getInt("barrel_strength", BARREL_DEFAULT_PCT)));
    addSettingsSlider(headsetCard, "المسافة بين العينين", initialIpd, IPD_MIN_MM, IPD_MAX_MM, " مم",
      value -> {
        prefs.edit().putInt("ipd", value).apply();
        if (renderer != null) renderer.setIpd(value);
        if (ipdSeek != null && ipdSeek.getProgress() != value - IPD_MIN_MM) ipdSeek.setProgress(value - IPD_MIN_MM);
      });
    addSettingsSlider(headsetCard, "تصحيح العدسات", initialDistortion, 0, 100, "%",
      value -> {
        prefs.edit().putInt("barrel_strength", value).apply();
        if (renderer != null) renderer.setBarrelStrength(value);
        if (distortionSeek != null && distortionSeek.getProgress() != value) distortionSeek.setProgress(value);
      });

    // Center card: gyro/touch selection and the two real touch inversion preferences.
    LinearLayout movementCard = createSettingsCard("الحركة", "⊕");
    LinearLayout.LayoutParams movementParams = new LinearLayout.LayoutParams(0, -2, 1f);
    movementParams.leftMargin = settingsDp(6);
    movementParams.rightMargin = settingsDp(6);
    settingsCards.addView(movementCard, movementParams);
    addSettingsSegment(movementCard, "طريقة النظر",
      new String[]{"الجيروسكوب", "اللمس"}, touchControl ? 1 : 0, selected -> {
        if (selected == 1) {
          setTouchControl(true);
        } else {
          prefs.edit().putBoolean("gyro_enabled", true).apply();
          setTouchControl(false);
        }
      });
    addSettingsToggle(movementCard, "عكس الأفقي", invertHorizontal, checked -> {
      invertHorizontal = checked;
      prefs.edit().putBoolean("invert_horizontal", checked).apply();
    });
    addSettingsToggle(movementCard, "عكس الرأسي", invertVertical, checked -> {
      invertVertical = checked;
      prefs.edit().putBoolean("invert_vertical", checked).apply();
    });

    // Left card: actual GL frame pacing and Android media-stream volume.
    LinearLayout displayAudioCard = createSettingsCard("العرض والصوت", "♫");
    LinearLayout.LayoutParams displayAudioParams = new LinearLayout.LayoutParams(0, -2, 1f);
    displayAudioParams.leftMargin = settingsDp(6);
    displayAudioParams.rightMargin = settingsDp(6);
    settingsCards.addView(displayAudioCard, displayAudioParams);
    int savedRate = prefs.getInt("display_rate", 60) == 30 ? 30 : 60;
    if (renderer != null) renderer.setTargetFps(savedRate);
    addSettingsSegment(displayAudioCard, "سرعة العرض",
      new String[]{"30", "60"}, savedRate == 30 ? 0 : 1, selected -> {
        int rate = selected == 0 ? 30 : 60;
        prefs.edit().putInt("display_rate", rate).apply();
        if (renderer != null) renderer.setTargetFps(rate);
      });
    android.media.AudioManager mediaAudio =
      (android.media.AudioManager) getSystemService(AUDIO_SERVICE);
    int mediaMax = Math.max(1, mediaAudio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC));
    int actualMediaPercent = Math.round(mediaAudio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) * 100f / mediaMax);
    prefs.edit().putInt("master_volume", actualMediaPercent).apply();
    addSettingsSlider(displayAudioCard, "صوت الفيديو", actualMediaPercent, 0, 100, "%",
      value -> {
        prefs.edit().putInt("master_volume", value).apply();
        mediaAudio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC,
          Math.round(value * mediaMax / 100f), 0);
      });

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
    LinearLayout envBtn=makeToolbarButton(R.drawable.ic_toolbar_environments,"البيئات");
    LinearLayout setBtn=makeToolbarButton(R.drawable.ic_toolbar_settings,"الإعدادات");
    LinearLayout recBtn=makeToolbarButton(R.drawable.ic_toolbar_recenter,"توسيط");
    LinearLayout vrBtn=makeToolbarButton(R.drawable.ic_toolbar_glasses,"النظارة");
    LinearLayout youtubeBtn=makeToolbarButton(R.drawable.ic_toolbar_youtube,"يوتيوب");
    toolbarButtons=new LinearLayout[]{envBtn,setBtn,recBtn,vrBtn,youtubeBtn};
    for(int i=0;i<toolbarButtons.length;i++){LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(92),dp(76));if(i>0)ip.leftMargin=dp(6);toolRail.addView(toolbarButtons[i],ip);}
    envBtn.setOnClickListener(v->{boolean show=environmentsPanel.getVisibility()!=View.VISIBLE;environmentOpenedFromSettings=false;settingsShell.setVisibility(View.GONE);settingsScroll.setVisibility(View.GONE);environmentsPanel.setVisibility(show?View.VISIBLE:View.GONE);setToolbarSelection(show?envBtn:null);});
    setBtn.setOnClickListener(v->{boolean show=settingsShell.getVisibility()!=View.VISIBLE;environmentsPanel.setVisibility(View.GONE);if(homeScreen!=null)homeScreen.setVisibility(View.GONE);settingsShell.setVisibility(show?View.VISIBLE:View.GONE);settingsScroll.setVisibility(show?View.VISIBLE:View.GONE);toolRail.setVisibility(show?View.GONE:View.VISIBLE);if(show)settingsScroll.post(()->settingsScroll.scrollTo(0,0));setToolbarSelection(show?setBtn:null);});
    recBtn.setOnClickListener(v->{settingsScroll.setVisibility(View.GONE);environmentsPanel.setVisibility(View.GONE);setToolbarSelection(null);recenterView();});
    vrBtn.setOnClickListener(v->setGlassesMode(true));
    youtubeWindow = new YouTubeFloatingWindow(this, root, () -> {
      if (toolRail != null && !isGlassesMode()) {
        toolRail.setVisibility(View.VISIBLE);
        setToolbarSelection(envBtn);
      }
    });
    youtubeBtn.setOnClickListener(v -> {
      settingsScroll.setVisibility(View.GONE);
      environmentsPanel.setVisibility(View.GONE);
      setToolbarSelection(null);
      toolRail.setVisibility(View.GONE);
      youtubeWindow.show();
    });
    setToolbarSelection(envBtn);
    gl.setLongClickable(true); gl.setOnLongClickListener(v->{if(isGlassesMode()){setGlassesMode(false);return true;}return false;});
    gl.setOnTouchListener((view,event)->{
      if(!touchControl||isGlassesMode())return false;
      if(event.getAction()==android.view.MotionEvent.ACTION_DOWN){touchLastX=event.getX();touchLastY=event.getY();return true;}
      if(event.getAction()==android.view.MotionEvent.ACTION_MOVE){float dx=event.getX()-touchLastX,dy=event.getY()-touchLastY;touchLastX=event.getX();touchLastY=event.getY();
        touchYaw+=(invertHorizontal?dx:-dx)*0.004f;
        touchPitch=Math.max(-1.45f,Math.min(1.45f,touchPitch+(invertVertical?dy:-dy)*0.004f));
        renderer.updateTouchRotation(touchYaw,touchPitch);return true;}
      return event.getAction()==android.view.MotionEvent.ACTION_UP||event.getAction()==android.view.MotionEvent.ACTION_CANCEL;
    });
        homeScreen=createHomeScreen();
    root.addView(homeScreen,new FrameLayout.LayoutParams(-1,-1));
    toolRail.setVisibility(View.GONE);
    settingsShell.setVisibility(View.GONE);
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



  private float settingsScaleFactor() {
    DisplayMetrics metrics = getResources().getDisplayMetrics();
    float scale = Math.min(metrics.widthPixels / 900f, metrics.heightPixels / 405f);
    return Math.max(0.20f, scale);
  }

  private int settingsDp(float referencePixels) {
    float density = getResources().getDisplayMetrics().density;
    return Math.max(1, Math.round(referencePixels * settingsScaleFactor() / Math.max(0.1f, density)));
  }

  private float settingsSp(float referencePixels) {
    float scaledDensity = getResources().getDisplayMetrics().scaledDensity;
    return Math.max(1f, referencePixels * settingsScaleFactor() / Math.max(0.1f, scaledDensity));
  }

  private GradientDrawable settingsRoundRect(int color, float radiusDp, int strokeColor, int strokeDp) {
    GradientDrawable shape = new GradientDrawable();
    shape.setColor(color);
    shape.setCornerRadius(settingsDp(radiusDp));
    if (strokeDp > 0) shape.setStroke(settingsDp(strokeDp), strokeColor);
    return shape;
  }

  private interface SettingsValueChanged { void onChanged(int value); }
  private interface SettingsChoiceChanged { void onChanged(int value); }
  private interface SettingsToggleChanged { void onChanged(boolean checked); }

  private LinearLayout createSettingsCard(String title, String glyph) {
    LinearLayout outer = new LinearLayout(this);
    outer.setOrientation(LinearLayout.VERTICAL);
    outer.setMinimumHeight(settingsDp(299));
    outer.setBackground(settingsRoundRect(0x14ffffff, 20, 0x00000000, 0));
    outer.setClipToOutline(true);
    View amberTop = new View(this);
    amberTop.setBackgroundColor(0xfff2b84b);
    outer.addView(amberTop, new LinearLayout.LayoutParams(-1, settingsDp(3)));
    LinearLayout body = new LinearLayout(this);
    body.setOrientation(LinearLayout.VERTICAL);
    body.setPadding(settingsDp(12), settingsDp(12), settingsDp(12), settingsDp(12));
    outer.addView(body, new LinearLayout.LayoutParams(-1, -1));
    LinearLayout heading = new LinearLayout(this);
    heading.setOrientation(LinearLayout.HORIZONTAL);
    heading.setGravity(Gravity.CENTER_VERTICAL);
    heading.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
    TextView icon = new TextView(this);
    icon.setText(glyph);
    icon.setTextColor(0xfff2b84b);
    icon.setTextSize(settingsSp(20));
    icon.setGravity(Gravity.CENTER);
    heading.addView(icon, new LinearLayout.LayoutParams(settingsDp(24), settingsDp(26)));
    TextView name = new TextView(this);
    name.setText(title);
    name.setTextColor(0xfff6efe2);
    name.setTextSize(settingsSp(14));
    name.setTypeface(null, android.graphics.Typeface.BOLD);
    LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1f);
    nameParams.rightMargin = settingsDp(6);
    heading.addView(name, nameParams);
    body.addView(heading, new LinearLayout.LayoutParams(-1, settingsDp(30)));
    View spacer = new View(this);
    body.addView(spacer, new LinearLayout.LayoutParams(-1, settingsDp(8)));
    return outer;
  }

  private LinearLayout settingsCardContent(LinearLayout card) {
    return (LinearLayout) card.getChildAt(1);
  }

  private void addSettingsSlider(LinearLayout card, String title, int value, int min, int max,
      String suffix, SettingsValueChanged changed) {
    LinearLayout group = new LinearLayout(this);
    group.setOrientation(LinearLayout.VERTICAL);
    LinearLayout labelRow = new LinearLayout(this);
    labelRow.setOrientation(LinearLayout.HORIZONTAL);
    labelRow.setGravity(Gravity.CENTER_VERTICAL);
    labelRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
    TextView label = new TextView(this);
    label.setText(title);
    label.setTextColor(0xfff6efe2);
    label.setTextSize(settingsSp(11));
    labelRow.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
    TextView amount = new TextView(this);
    amount.setText(value + suffix);
    amount.setTextColor(0xfff2b84b);
    amount.setTextSize(settingsSp(12));
    amount.setTypeface(null, android.graphics.Typeface.BOLD);
    labelRow.addView(amount);
    group.addView(labelRow, new LinearLayout.LayoutParams(-1, -2));
    SeekBar seek = new SeekBar(this);
    seek.setMax(Math.max(1, max - min));
    seek.setProgress(Math.max(0, Math.min(max - min, value - min)));
    seek.setSplitTrack(false);
    tintSeekBarNeutral(seek);
    LinearLayout.LayoutParams seekParams = new LinearLayout.LayoutParams(-1, settingsDp(38));
    seekParams.topMargin = settingsDp(2);
    group.addView(seek, seekParams);
    seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
        int current = min + progress;
        amount.setText(current + suffix);
        if (fromUser) changed.onChanged(current);
      }
      public void onStartTrackingTouch(SeekBar bar) {}
      public void onStopTrackingTouch(SeekBar bar) {}
    });
    LinearLayout.LayoutParams groupParams = new LinearLayout.LayoutParams(-1, -2);
    groupParams.bottomMargin = settingsDp(14);
    settingsCardContent(card).addView(group, groupParams);
  }

  private void addSettingsSegment(LinearLayout card, String title, String[] labels,
      int selected, SettingsChoiceChanged changed) {
    TextView caption = new TextView(this);
    caption.setText(title);
    caption.setTextColor(0xfff6efe2);
    caption.setTextSize(settingsSp(11));
    settingsCardContent(card).addView(caption, new LinearLayout.LayoutParams(-1, settingsDp(22)));
    LinearLayout choices = new LinearLayout(this);
    choices.setOrientation(LinearLayout.HORIZONTAL);
    choices.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
    choices.setPadding(settingsDp(3), settingsDp(3), settingsDp(3), settingsDp(3));
    choices.setBackground(settingsRoundRect(0x66000000, 12, 0x00000000, 0));
    TextView[] items = new TextView[labels.length];
    for (int i = 0; i < labels.length; i++) {
      final int index = i;
      TextView option = new TextView(this);
      option.setText(labels[i]);
      option.setTextSize(settingsSp(11));
      option.setGravity(Gravity.CENTER);
      option.setSingleLine(false);
      items[i] = option;
      LinearLayout.LayoutParams optionParams = new LinearLayout.LayoutParams(0, settingsDp(34), 1f);
      if (i > 0) optionParams.leftMargin = settingsDp(3);
      choices.addView(option, optionParams);
      styleSettingsChoice(option, i == selected);
      option.setOnClickListener(v -> {
        for (int n = 0; n < items.length; n++) styleSettingsChoice(items[n], n == index);
        changed.onChanged(index);
      });
    }
    LinearLayout.LayoutParams choicesParams = new LinearLayout.LayoutParams(-1, settingsDp(40));
    choicesParams.topMargin = settingsDp(5);
    choicesParams.bottomMargin = settingsDp(16);
    settingsCardContent(card).addView(choices, choicesParams);
  }

  private void styleSettingsChoice(TextView option, boolean selected) {
    option.setTextColor(selected ? 0xff171512 : 0xfff6efe2);
    option.setTypeface(null, selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
    option.setBackground(settingsRoundRect(selected ? 0xfff2b84b : 0x00000000, 10, 0x00000000, 0));
  }

  private void addSettingsToggle(LinearLayout card, String title, boolean initial,
      SettingsToggleChanged changed) {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
    TextView label = new TextView(this);
    label.setText(title);
    label.setTextColor(0xfff6efe2);
    label.setTextSize(settingsSp(11));
    row.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
    Switch toggle = new Switch(this);
    toggle.setShowText(false);
    toggle.setChecked(initial);
    toggle.setThumbTintList(ColorStateList.valueOf(0xfff6efe2));
    toggle.setTrackTintList(ColorStateList.valueOf(0x66ffffff));
    row.addView(toggle, new LinearLayout.LayoutParams(settingsDp(48), settingsDp(36)));
    toggle.setOnCheckedChangeListener((button, checked) -> {
      toggle.setTrackTintList(ColorStateList.valueOf(checked ? 0xfff2b84b : 0x66ffffff));
      toggle.setThumbTintList(ColorStateList.valueOf(checked ? 0xff171512 : 0xfff6efe2));
      changed.onChanged(checked);
    });
    settingsCardContent(card).addView(row, new LinearLayout.LayoutParams(-1, settingsDp(38)));
  }

  private TextView stitchSectionButton(String label,boolean selected){TextView t=new TextView(this);t.setText(label);t.setGravity(Gravity.CENTER);t.setTextSize(14);t.setTypeface(null,android.graphics.Typeface.BOLD);stitchSectionButtonStyle(t,selected);return t;}
  private void stitchSectionButtonStyle(TextView t,boolean selected){t.setTextColor(selected?0xff171512:0xffe8e4dc);GradientDrawable d=new GradientDrawable();d.setColor(selected?0xfff2b84b:0x00000000);d.setCornerRadius(dp(14));t.setBackground(d);}
  private GradientDrawable stitchSurfaceBackground(int radius,int fill,int stroke){GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(radius);d.setStroke(dp(1),stroke);return d;}
  private void showOrientationDialog(){
    final String[] labels={"طولي","عرضي"};
    int checked=preferredOrientation==ActivityInfo.SCREEN_ORIENTATION_PORTRAIT?0:1;
    new AlertDialog.Builder(this).setTitle("اتجاه الشاشة").setSingleChoiceItems(labels,checked,(dialog,which)->{
      preferredOrientation=which==0?ActivityInfo.SCREEN_ORIENTATION_PORTRAIT:ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
      prefs.edit().putInt("preferred_orientation",preferredOrientation).apply();
      setRequestedOrientation(preferredOrientation);
      if(orientationSummary!=null)orientationSummary.setText("اتجاه الشاشة · "+(preferredOrientation==ActivityInfo.SCREEN_ORIENTATION_PORTRAIT?"طولي":"عرضي"));
      dialog.dismiss();
    }).setNegativeButton("إلغاء",null).show();
  }
  private TextView stitchIconButton(String glyph){TextView t=new TextView(this);t.setText(glyph);t.setTextColor(0xfff5f7ff);t.setTextSize(21);t.setGravity(Gravity.CENTER);GradientDrawable d=new GradientDrawable();d.setColor(0xff1a202e);d.setCornerRadius(dp(24));d.setStroke(dp(1),0xff384154);t.setBackground(d);return t;}
  private TextView stitchPrimaryButton(String label){TextView t=new TextView(this);t.setText(label);t.setTextColor(-1);t.setTextSize(12);t.setGravity(Gravity.CENTER);GradientDrawable d=new GradientDrawable();d.setColor(0xff006ce0);d.setCornerRadius(dp(24));t.setBackground(d);return t;}
  private TextView stitchSectionTitle(String label){TextView t=new TextView(this);t.setText(label);t.setTextColor(0xffb6bac8);t.setTextSize(15);t.setTypeface(null,android.graphics.Typeface.BOLD);t.setGravity(Gravity.CENTER_VERTICAL|Gravity.RIGHT);t.setPadding(dp(4),0,dp(4),0);return t;}
  private LinearLayout stitchCard(){LinearLayout c=new LinearLayout(this);c.setOrientation(LinearLayout.VERTICAL);c.setPadding(dp(14),dp(10),dp(14),dp(10));GradientDrawable d=new GradientDrawable();d.setColor(0xe61a202e);d.setCornerRadius(dp(20));d.setStroke(dp(1),0xff384154);c.setBackground(d);return c;}
  private LinearLayout.LayoutParams stitchSectionParams(){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(12);return p;}
  private TextView stitchChoice(String label,boolean selected,boolean tall){TextView t=new TextView(this);t.setText(label);t.setTextColor(selected?-1:0xffb6bac8);t.setTextSize(14);t.setGravity(Gravity.CENTER);GradientDrawable d=new GradientDrawable();d.setColor(selected?0xff006ce0:0xff1a202e);d.setCornerRadius(dp(16));if(!selected)d.setStroke(dp(1),0xff384154);t.setBackground(d);return t;}
  private void stitchStyleChoice(TextView t,boolean selected,boolean tall){GradientDrawable d=new GradientDrawable();d.setColor(selected?0xff006ce0:0xff1a202e);d.setCornerRadius(dp(10));if(!selected)d.setStroke(dp(1),0xff384154);t.setBackground(d);t.setTextColor(selected?-1:0xffb6bac8);}
  private TextView stitchRowTitle(String title,String trailing){TextView t=new TextView(this);t.setText(title+(trailing.length()>0?"      "+trailing:""));t.setTextColor(0xfff5f7ff);t.setTextSize(15);t.setGravity(Gravity.CENTER_VERTICAL|Gravity.RIGHT);return t;}
  private void addStitchNavigationRow(LinearLayout parent,String glyph,String title,String value,Runnable action){LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);row.setGravity(Gravity.CENTER_VERTICAL);row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);row.setPadding(dp(14),0,dp(14),0);TextView icon=new TextView(this);icon.setText(glyph);icon.setTextColor(0xff409cff);icon.setTextSize(20);icon.setGravity(Gravity.CENTER);GradientDrawable ib=new GradientDrawable();ib.setColor(0xff222a3b);ib.setCornerRadius(dp(8));icon.setBackground(ib);row.addView(icon,new LinearLayout.LayoutParams(dp(32),dp(32)));TextView name=new TextView(this);name.setText(title);name.setTextColor(0xfff5f7ff);name.setTextSize(14);LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(0,dp(56),1);np.rightMargin=dp(12);row.addView(name,np);TextView val=new TextView(this);val.setText(value+(value.length()>0?"   ‹":"   ‹"));val.setTextColor(0xffb6bac8);val.setTextSize(12);row.addView(val,new LinearLayout.LayoutParams(-2,dp(56)));parent.addView(row,new LinearLayout.LayoutParams(-1,dp(56)));row.setOnClickListener(v->action.run());}

  private void addSettingsDivider(LinearLayout parent) {
    View line = new View(this);
    line.setBackgroundColor(0x14ffffff);
    parent.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
  }

  private void addComingSoonRow(LinearLayout parent, String label) {
    LinearLayout row = new LinearLayout(this);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(dp(12), 0, dp(12), 0);
    row.setBackground(createRoundedBox(0x22ffffff, 0x22ffffff, 12));
    row.setAlpha(0.4f);
    row.setEnabled(false);
    row.setClickable(false);
    row.setFocusable(false);
    TextView name = new TextView(this);
    name.setText(label);
    name.setTextColor(0xffffffff);
    name.setTextSize(14);
    row.addView(name, new LinearLayout.LayoutParams(0, -1, 1f));
    TextView soon = new TextView(this);
    soon.setText("قريبًا");
    soon.setTextColor(0xfff2b84b);
    soon.setTextSize(11);
    soon.setGravity(Gravity.CENTER);
    soon.setPadding(dp(9), dp(4), dp(9), dp(4));
    soon.setBackground(createRoundedBox(0x22f2b84b, 0x44f2b84b, 10));
    row.addView(soon, new LinearLayout.LayoutParams(-2, -2));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(44));
    lp.bottomMargin = dp(6);
    parent.addView(row, lp);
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
  private void refreshEnvironmentSelection(){
    if(environmentItems==null)return;
    for(int i=0;i<environmentItems.getChildCount();i++){
      LinearLayout item=(LinearLayout)environmentItems.getChildAt(i);
      android.widget.ImageView image=(android.widget.ImageView)item.getChildAt(0);
      boolean selected=selectedEnvironment.equals((String)item.getTag());
      image.setBackground(selected?createRoundedBox(0x00000000,0xffffffff,50):null);
      image.setPadding(selected?dp(3):0,selected?dp(3):0,selected?dp(3):0,selected?dp(3):0);
    }
  }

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


  private FrameLayout createHomeScreen() {
    FrameLayout page = new FrameLayout(this);
    page.setBackgroundColor(0xff050507);
    GradientDrawable backdrop = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
      new int[]{0xff120d0a,0xff07080b,0xff050507});
    page.setBackground(backdrop);
    LinearLayout content = new LinearLayout(this);
    content.setOrientation(LinearLayout.VERTICAL);
    content.setPadding(dp(18),dp(18),dp(18),dp(18));
    content.setGravity(Gravity.CENTER_HORIZONTAL);
    content.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
    FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER);
    cp.width = Math.min(getResources().getDisplayMetrics().widthPixels,dp(460));
    page.addView(content,cp);

    LinearLayout header = new LinearLayout(this);
    header.setOrientation(LinearLayout.HORIZONTAL);
    header.setGravity(Gravity.CENTER_VERTICAL);
    header.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
    TextView settings = homePill("⚙", "الإعدادات");
    header.addView(settings,new LinearLayout.LayoutParams(dp(42),dp(42)));
    settings.setOnClickListener(v->openHomeSettings());
    TextView brand = new TextView(this);
    brand.setText("◆  الواقع الافتراضي");
    brand.setTextColor(0xfff4f5f7); brand.setTextSize(16);
    brand.setGravity(Gravity.CENTER);
    header.addView(brand,new LinearLayout.LayoutParams(0,dp(42),1));
    TextView version = new TextView(this);
    version.setText("v2.22"); version.setTextColor(0xffa5abb8); version.setTextSize(11);
    version.setGravity(Gravity.CENTER);
    version.setPadding(dp(12),dp(7),dp(12),dp(7));
    version.setBackground(homeSurface(0xff10131a,dp(24),0xff262c3a));
    header.addView(version,new LinearLayout.LayoutParams(-2,dp(36)));
    content.addView(header,new LinearLayout.LayoutParams(-1,dp(48)));

    View spacerTop = new View(this);
    content.addView(spacerTop,new LinearLayout.LayoutParams(1,0,1f));

    FrameLayout optical = new FrameLayout(this);
    GradientDrawable aura = new GradientDrawable();
    aura.setShape(GradientDrawable.OVAL);
    aura.setGradientType(GradientDrawable.RADIAL_GRADIENT);
    aura.setGradientRadius(dp(118));
    aura.setColors(new int[]{0x55f59e0b,0x22491507,0x00050507});
    optical.setBackground(aura);
    LinearLayout lens = new LinearLayout(this);
    lens.setGravity(Gravity.CENTER);
    lens.setOrientation(LinearLayout.VERTICAL);
    GradientDrawable lensBg = new GradientDrawable();
    lensBg.setShape(GradientDrawable.OVAL);
    lensBg.setColor(0xff10131a);
    lensBg.setStroke(dp(1),0xff6e7585);
    lens.setBackground(lensBg);
    TextView vrIcon = new TextView(this);
    vrIcon.setText("◉"); vrIcon.setTextColor(0xffff914f); vrIcon.setTextSize(54);
    vrIcon.setGravity(Gravity.CENTER);
    lens.addView(vrIcon,new LinearLayout.LayoutParams(-1,dp(104)));
    TextView ready = new TextView(this);
    ready.setText("READY  ·  " + (prefs.getInt("display_rate", 60) == 30 ? "30" : "60") + " FPS"); ready.setTextColor(0xfff4f5f7); ready.setTextSize(11);
    ready.setGravity(Gravity.CENTER);
    lens.addView(ready);
    FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(176),dp(176),Gravity.CENTER);
    optical.addView(lens,lp);
    LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(dp(208),dp(208));
    op.bottomMargin=dp(20);
    content.addView(optical,op);

    TextView title = new TextView(this);
    title.setText("جاهز للدخول إلى الواقع الافتراضي");
    title.setTextColor(0xfff4f5f7); title.setTextSize(25);
    title.setTypeface(null,android.graphics.Typeface.BOLD);
    title.setGravity(Gravity.CENTER); title.setLineSpacing(dp(3),1f);
    content.addView(title,new LinearLayout.LayoutParams(-1,-2));
    TextView subtitle = new TextView(this);
    subtitle.setText("ضع الهاتف داخل النظارة واضغط دخول لبدء العرض المجسم والتحكم الكامل.");
    subtitle.setTextColor(0xffa5abb8); subtitle.setTextSize(14);
    subtitle.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams subp=new LinearLayout.LayoutParams(-1,-2);
    subp.topMargin=dp(10);subp.leftMargin=dp(12);subp.rightMargin=dp(12);
    content.addView(subtitle,subp);

    LinearLayout telemetry = new LinearLayout(this);
    telemetry.setOrientation(LinearLayout.HORIZONTAL);
    telemetry.setGravity(Gravity.CENTER);
    telemetry.setBackground(homeSurface(0xff10131a,dp(8),0xff262c3a));
    String[] labels={"النظارة","البيئة","السرعة"};
    String[] values={"VR Shinecon",currentEnvironmentTitle(),(prefs.getInt("display_rate", 60) == 30 ? "30" : "60") + " FPS"};
    for(int i=0;i<3;i++){
      LinearLayout cell=new LinearLayout(this);cell.setOrientation(LinearLayout.VERTICAL);
      cell.setGravity(Gravity.CENTER);cell.setPadding(dp(5),dp(12),dp(5),dp(12));
      TextView l=new TextView(this);l.setText(labels[i]);l.setTextColor(0xffa5abb8);l.setTextSize(11);l.setGravity(Gravity.CENTER);
      TextView val=new TextView(this);val.setText(values[i]);val.setTextColor(i==2?0xffff914f:0xfff4f5f7);val.setTextSize(11);val.setGravity(Gravity.CENTER);
      cell.addView(l);cell.addView(val);
      telemetry.addView(cell,new LinearLayout.LayoutParams(0,-2,1f));
      if(i<2){View line=new View(this);line.setBackgroundColor(0xff262c3a);telemetry.addView(line,new LinearLayout.LayoutParams(dp(1),dp(42)));}
    }
    LinearLayout.LayoutParams tlp=new LinearLayout.LayoutParams(-1,-2);
    tlp.topMargin=dp(24);content.addView(telemetry,tlp);

    View spacerBottom = new View(this);
    content.addView(spacerBottom,new LinearLayout.LayoutParams(1,0,1f));
    TextView enter = homeAction("▶   دخول",true);
    content.addView(enter,new LinearLayout.LayoutParams(-1,dp(56)));
    TextView launchStatus = new TextView(this);
    launchStatus.setText("✓   جارٍ تشغيل العرض العادي...");
    launchStatus.setTextColor(0xfff4f5f7);
    launchStatus.setTextSize(12);
    launchStatus.setGravity(Gravity.CENTER);
    launchStatus.setPadding(dp(12),dp(11),dp(12),dp(11));
    launchStatus.setBackground(homeSurface(0xff10131a,dp(8),0xffff914f));
    launchStatus.setVisibility(View.GONE);
    LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1,-2);
    statusParams.topMargin=dp(8);
    content.addView(launchStatus,statusParams);
    enter.setOnClickListener(v->{
      if (!enter.isEnabled()) return;
      enter.setEnabled(false);
      enter.setAlpha(0.72f);
      launchStatus.setText("✓   جارٍ تفعيل وضع النظارة...");
      launchStatus.setVisibility(View.VISIBLE);
      launchStatus.postDelayed(()->{
        setGlassesMode(true);
        launchStatus.setVisibility(View.GONE);
        enter.setEnabled(true);
        enter.setAlpha(1f);
      },250L);
    });
    TextView quick = homeAction("☷   تعديل الإعدادات قبل الدخول",false);
    LinearLayout.LayoutParams qlp=new LinearLayout.LayoutParams(-1,dp(50));qlp.topMargin=dp(10);
    content.addView(quick,qlp);
    quick.setOnClickListener(v->openHomeSettings());
    return page;
  }

  private GradientDrawable homeSurface(int color,int radius,int stroke) {
    GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(radius);
    d.setStroke(dp(1),stroke);return d;
  }

  private TextView homePill(String glyph,String description) {
    TextView v=new TextView(this);v.setText(glyph);v.setTextColor(0xfff4f5f7);v.setTextSize(19);
    v.setGravity(Gravity.CENTER);v.setContentDescription(description);
    v.setBackground(homeSurface(0xff10131a,dp(30),0xff262c3a));return v;
  }

  private TextView homeAction(String label,boolean primary) {
    TextView v=new TextView(this);v.setText(label);v.setTextSize(16);v.setTypeface(null,android.graphics.Typeface.BOLD);
    v.setGravity(Gravity.CENTER);v.setTextColor(primary?0xffffffff:0xfff4f5f7);
    v.setBackground(homeSurface(primary?0xffb45309:0xff10131a,dp(30),primary?0xffb45309:0xff262c3a));
    return v;
  }

  private void stitchStyleMainChoice(TextView t,boolean selected){GradientDrawable d=new GradientDrawable();d.setColor(selected?0xffb45309:0xff171b24);d.setCornerRadius(dp(6));if(!selected)d.setStroke(dp(1),0xff262c3a);t.setBackground(d);t.setTextColor(selected?0xffffffff:0xffa5abb8);}


  // Native VR settings pages: persist actual controls and keep unsupported telemetry honest.
  private View activeSettingsPage;
  private void settingsPage(String title, LinearLayout body) {
    if (settingsShell == null) return;
    if (activeSettingsPage != null) settingsShell.removeView(activeSettingsPage);
    settingsScroll.setVisibility(View.GONE);
    LinearLayout page = new LinearLayout(this);
    page.setOrientation(LinearLayout.VERTICAL);
    page.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
    page.setPadding(dp(18), dp(16), dp(18), dp(18));
    page.setBackgroundColor(0xff080b12);
    LinearLayout header = new LinearLayout(this);
    header.setGravity(Gravity.CENTER_VERTICAL);
    header.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
    TextView back = stitchIconButton("→");
    header.addView(back, new LinearLayout.LayoutParams(dp(42), dp(42)));
    TextView heading = new TextView(this);
    heading.setText(title); heading.setTextColor(0xfff4f5f7);
    heading.setTextSize(23); heading.setTypeface(null, android.graphics.Typeface.BOLD);
    LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(0, dp(48), 1f);
    hp.rightMargin = dp(12); header.addView(heading, hp);
    TextView done = stitchPrimaryButton("تم");
    header.addView(done, new LinearLayout.LayoutParams(dp(72), dp(40)));
    page.addView(header, new LinearLayout.LayoutParams(-1, dp(50)));
    View divider = new View(this); divider.setBackgroundColor(0x33262c3a);
    LinearLayout.LayoutParams dividerLp = new LinearLayout.LayoutParams(-1, dp(1));
    dividerLp.topMargin = dp(10); page.addView(divider, dividerLp);
    ScrollView content = new ScrollView(this);
    content.setFillViewport(false); content.setVerticalScrollBarEnabled(false);
    content.setClipToPadding(false); content.setPadding(0, dp(12), 0, dp(12));
    content.addView(body, new ScrollView.LayoutParams(-1, -2));
    page.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));
    Runnable backToSettings = () -> {
      if (activeSettingsPage != null) settingsShell.removeView(activeSettingsPage);
      activeSettingsPage = null;
      settingsScroll.setVisibility(View.VISIBLE);
      settingsScroll.post(() -> settingsScroll.scrollTo(0, 0));
    };
    back.setOnClickListener(v -> backToSettings.run());
    done.setOnClickListener(v -> backToSettings.run());
    activeSettingsPage = page;
    settingsShell.addView(page, new FrameLayout.LayoutParams(-1, -1));
    settingsShell.setVisibility(View.VISIBLE);
  }
  private LinearLayout settingsBody() {
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(12), dp(8), dp(12), dp(8));
    box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
    return box;
  }
  private TextView settingsText(String value) {
    TextView t = new TextView(this); t.setText(value); t.setTextColor(0xfff4f5f7);
    t.setTextSize(14); t.setPadding(dp(4),dp(8),dp(4),dp(8)); return t;
  }
  private void settingsSwitch(LinearLayout box, String title, String key, boolean def) {
    Switch sw = new Switch(this); sw.setText(title); sw.setTextColor(0xfff4f5f7);
    sw.setTextSize(14); sw.setPadding(dp(4),dp(8),dp(4),dp(8));
    sw.setChecked(prefs.getBoolean(key,def));
    boolean implemented="gyro_enabled".equals(key);
    if(!implemented){sw.setEnabled(false);sw.setAlpha(0.42f);sw.setText(title+" · قريبًا");}
    sw.setOnCheckedChangeListener((button,checked)->{prefs.edit().putBoolean(key,checked).apply();if("gyro_enabled".equals(key)){if(sensors!=null)sensors.unregisterListener(this);if(checked&&!touchControl&&sensors!=null&&rotationSensor!=null&&gl!=null&&gl.isShown())sensors.registerListener(this,rotationSensor,SensorManager.SENSOR_DELAY_GAME);}});
    box.addView(sw,new LinearLayout.LayoutParams(-1,dp(54)));
  }
  private void settingsSlider(LinearLayout box, String title, String key, int def, int max, String suffix) {
    boolean implemented="barrel_strength".equals(key)||"master_volume".equals(key);
    TextView label=settingsText(title+" · "+(implemented?prefs.getInt(key,def)+suffix:"قريبًا")); box.addView(label);
    SeekBar seek=new SeekBar(this); seek.setMax(max); seek.setProgress(Math.max(0,Math.min(max,prefs.getInt(key,def))));
    tintSeekBarNeutral(seek); seek.setEnabled(implemented); if(!implemented)seek.setAlpha(0.35f); box.addView(seek,new LinearLayout.LayoutParams(-1,dp(48)));
    seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
      public void onProgressChanged(SeekBar b,int value,boolean user){label.setText(title+" · "+value+suffix);if(user){prefs.edit().putInt(key,value).apply();if("barrel_strength".equals(key)&&renderer!=null){renderer.setBarrelStrength(value);if(distortionSeek!=null&&distortionSeek.getProgress()!=value)distortionSeek.setProgress(value);}if("master_volume".equals(key)){android.media.AudioManager audio=(android.media.AudioManager)getSystemService(AUDIO_SERVICE);int maxVolume=audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC,Math.round(value*maxVolume/100f),0);}}}
      public void onStartTrackingTouch(SeekBar b){} public void onStopTrackingTouch(SeekBar b){}
    });
  }
  private void showScreensSettings() {
    LinearLayout box=settingsBody();
    settingsSlider(box,"سطوع النوافذ","window_brightness",13,100,"%");
    settingsSwitch(box,"رؤية العمق","depth_enabled",true);
    TextView curve=settingsText("انحناء الشاشات");box.addView(curve);
    String[] modes={"مسطحة","خفيف","كبير","تلقائي"};
    int selected=prefs.getInt("screen_curve",0);
    android.widget.RadioGroup group=new android.widget.RadioGroup(this);group.setOrientation(android.widget.RadioGroup.VERTICAL);
    for(int i=0;i<modes.length;i++){android.widget.RadioButton r=new android.widget.RadioButton(this);r.setText(modes[i]);r.setTextColor(0xfff4f5f7);r.setId(100+i);group.addView(r);if(i==selected)r.setChecked(true);}
    group.setOnCheckedChangeListener((g,id)->prefs.edit().putInt("screen_curve",id-100).apply());box.addView(group);
    settingsSwitch(box,"إيقاف النوافذ خلفك","hide_behind_windows",true);
    settingsSwitch(box,"ضوء النوافذ على الأرض","window_floor_light",true);
    settingsSwitch(box,"مطر وثلج ورمل على الشاشة","screen_particles",true);
    settingsPage("الشاشات",box);
  }
  private void showHeadsetSettings() {
    LinearLayout box=settingsBody();
    box.addView(settingsText("VR Shinecon · إعداد العدسات"));
    TextView ipdValue=settingsText("المسافة بين العينين · "+prefs.getInt("ipd",IPD_DEFAULT_MM)+" مم"); box.addView(ipdValue);
    SeekBar ipdControl=new SeekBar(this); ipdControl.setMax(IPD_MAX_MM-IPD_MIN_MM); ipdControl.setProgress(Math.max(0,Math.min(IPD_MAX_MM-IPD_MIN_MM,prefs.getInt("ipd",IPD_DEFAULT_MM)-IPD_MIN_MM))); tintSeekBarNeutral(ipdControl); box.addView(ipdControl);
    ipdControl.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int p,boolean user){int mm=IPD_MIN_MM+p;ipdValue.setText("المسافة بين العينين · "+mm+" مم");if(user){prefs.edit().putInt("ipd",mm).apply();renderer.setIpd(mm);if(ipdSeek!=null)ipdSeek.setProgress(p);}}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
    settingsSlider(box,"قوة تصحيح العدسات","barrel_strength",prefs.getInt("barrel_strength",BARREL_DEFAULT_PCT),100,"%");
    settingsSlider(box,"حجم الصورة","lens_image_size",110,200,"%");
    settingsSlider(box,"ارتفاع الصورة","lens_image_height",100,200,"%");
    settingsSlider(box,"انحناء العدسة","lens_curve",25,200,"%");
    settingsSlider(box,"انحناء الأطراف","lens_edge_curve",0,200,"%");
    settingsSlider(box,"مجال الرؤية","lens_fov",100,200,"%");
    settingsSlider(box,"ألوان الأطراف","lens_edge_color",0,200,"%");
    settingsSlider(box,"الحدّة","lens_sharpness",0,200,"%");
    TextView note=settingsText("ملاحظة: IPD الفعلي يبقى ضمن 54–74 مم؛ شريط العدسة لا يغيّر هذا النطاق."); note.setTextColor(0xffa5abb8); box.addView(note);
    TextView reset=settingsText("إعادة ضبط قيم العدسة"); reset.setOnClickListener(v->{
      prefs.edit().remove("lens_image_size").remove("lens_image_height").remove("lens_curve")
        .remove("lens_edge_curve").remove("lens_fov").remove("lens_edge_color").remove("lens_sharpness")
        .putInt("ipd",IPD_DEFAULT_MM).putInt("barrel_strength",BARREL_DEFAULT_PCT).apply();
      if(ipdSeek!=null)ipdSeek.setProgress(IPD_DEFAULT_MM-IPD_MIN_MM);
      if(distortionSeek!=null)distortionSeek.setProgress(BARREL_DEFAULT_PCT);
      ipdControl.setProgress(IPD_DEFAULT_MM-IPD_MIN_MM);ipdValue.setText("المسافة بين العينين · "+IPD_DEFAULT_MM+" مم");
    }); box.addView(reset);
    settingsPage("النظارة",box);
  }
  private void showControlsPage() {
    LinearLayout box=settingsBody();
    String[] labels={"الرأس","اللمس","الأجهزة الموصولة","اليد"};
    int mode=Math.max(0,Math.min(1,prefs.getInt("control_mode",touchControl?1:0)));
    android.widget.RadioGroup group=new android.widget.RadioGroup(this);group.setOrientation(android.widget.RadioGroup.VERTICAL);
    for(int i=0;i<labels.length;i++){android.widget.RadioButton r=new android.widget.RadioButton(this);r.setId(200+i);r.setText(labels[i]);r.setTextColor(0xfff4f5f7);group.addView(r);if(i==mode)r.setChecked(true);}
    for(int i=2;i<labels.length;i++)group.getChildAt(i).setEnabled(false);
     group.setOnCheckedChangeListener((g,id)->{int m=id-200;if(m<0||m>1)return;prefs.edit().putInt("control_mode",m).apply();setTouchControl(m==1);});
    box.addView(group);
    box.addView(settingsText("وضعا الرأس واللمس متاحان حاليًا. دعم الأجهزة الموصولة وتتبع اليد غير مفعّل بعد."));
    settingsSwitch(box,"الجيروسكوب","gyro_enabled",true);
    settingsSwitch(box,"تتبع الحركة","motion_tracking",true);
    settingsSwitch(box,"اليد فوق الشاشات","hand_over_windows",false);
    settingsSwitch(box,"صورة اليد كاملة","full_hand_visual",true);
    settingsPage("التحكم",box);
  }
  private void showAudioPage() {
    LinearLayout box=settingsBody();
    android.media.AudioManager audio=(android.media.AudioManager)getSystemService(AUDIO_SERVICE);int maxVolume=audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC);int actualVolume=Math.round(audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)*100f/Math.max(1,maxVolume));prefs.edit().putInt("master_volume",actualVolume).apply();
    settingsSlider(box,"مستوى الصوت","master_volume",actualVolume,100,"%");
    settingsSlider(box,"صوت المكان","ambient_volume",60,100,"%");
    settingsSwitch(box,"الصوت المحيطي ثلاثي الأبعاد","spatial_audio",true);
    settingsSwitch(box,"كتم صوت المكان عند الخروج","mute_ambient_on_exit",true);
    box.addView(settingsText("مستوى الصوت العام يضبط صوت الوسائط في Android. مستوى صوت المكان والصوت المحيطي يحتاجان مصدر صوت بيئيًا غير مضاف بعد."));
    settingsPage("الصوت",box);
  }
  private void showShortcutsPage() {
    LinearLayout box=settingsBody();
    settingsSwitch(box,"تفعيل اختصارات المفاتيح ويد التحكم","shortcuts_enabled",true);
    String[][] rows={{"العودة إلى الغرفة","ضغط مطوّل · Esc / PS"},{"رتّب أمامي","Ctrl + R"},{"لوحة التحكم العائمة","Space"},{"تقريب وإبعاد النوافذ","L1 / R1"},{"كتم الصوت سريعاً","M"}};
    for(String[] row:rows){box.addView(settingsText(row[0]+"\n"+row[1]));addSettingsDivider(box);}
    box.addView(settingsText("تنبيه: عرض خريطة الاختصارات لا يعني أن جميع المفاتيح مفعّلة بعد؛ لا تُربط إلا الأوامر التي يدعمها التطبيق."));
    settingsPage("الاختصارات",box);
  }
  private void showThermalPage() {
    LinearLayout box=settingsBody();
    android.content.Intent battery=getApplicationContext().registerReceiver(null,new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
    int level=battery==null?-1:battery.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL,-1);
    int scale=battery==null?100:battery.getIntExtra(android.os.BatteryManager.EXTRA_SCALE,100);
    int percent=level<0?-1:Math.round(level*100f/Math.max(1,scale));
    box.addView(settingsText("البطارية: "+(percent<0?"غير متاحة":percent+"%")));
    int batteryTemp=battery==null?-1:battery.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE,-1);
    box.addView(settingsText("حرارة البطارية: "+(batteryTemp<0?"غير متاحة":String.format(Locale.US,"%.1f°C",batteryTemp/10f))));
    box.addView(settingsText("حرارة CPU غير متاحة بشكل موثوق عبر واجهة Android العامة على هذا الجهاز؛ لن أعرض قيمة تقديرية."));
    settingsSwitch(box,"التخفيف التلقائي عند السخونة","thermal_throttle",true);
    settingsSwitch(box,"إيقاف التأثيرات عند انخفاض البطارية","low_battery_effects",true);
    settingsSwitch(box,"تنبيه البطارية داخل النظارة","vr_battery_alert",true);
    settingsPage("الحرارة والبطارية",box);
  }
  private void showDeviceInfoPage() {
    android.util.DisplayMetrics dm=new android.util.DisplayMetrics();
    getWindowManager().getDefaultDisplay().getRealMetrics(dm);
    float refresh=getWindowManager().getDefaultDisplay().getRefreshRate();
    LinearLayout box=settingsBody();
    box.addView(settingsText("طراز الجهاز: "+Build.MODEL));
    box.addView(settingsText("إصدار النظام: Android "+Build.VERSION.RELEASE));
    box.addView(settingsText("دقة الشاشة: "+dm.widthPixels+" × "+dm.heightPixels));
    box.addView(settingsText("معدل التحديث الحالي: "+String.format(Locale.US,"%.0f Hz",refresh)));
    box.addView(settingsText("مستشعرات الحركة: "+(sensors!=null&&sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)!=null?"جيروسكوب":"غير متاح")+" + "+(sensors!=null&&sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)!=null?"تسارع":"غير متاح")));
    box.addView(settingsText("إصدار التطبيق: 2.21"));
    settingsPage("معلومات الجهاز",box);
  }

  private void showTouchControlDialog(){
    String[] labels={"اللمس","الجيروسكوب"};
    new AlertDialog.Builder(this).setTitle("طريقة التحكم").setSingleChoiceItems(labels,touchControl?0:1,(dialog,which)->{setTouchControl(which==0);dialog.dismiss();openHomeSettings();}).setNegativeButton("إلغاء",null).show();
  }
  private void showAudioSettingsDialog(){
    android.media.AudioManager audio=(android.media.AudioManager)getSystemService(AUDIO_SERVICE);
    int max=audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC), current=audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC);
    LinearLayout box=new LinearLayout(this);box.setPadding(dp(20),dp(12),dp(20),dp(8));box.setOrientation(LinearLayout.VERTICAL);
    TextView label=new TextView(this);label.setText("مستوى صوت الوسائط: "+Math.round(current*100f/Math.max(1,max))+"%");label.setTextColor(0xfff4f5f7);box.addView(label);
    SeekBar seek=new SeekBar(this);seek.setMax(max);seek.setProgress(current);box.addView(seek);
    AlertDialog dialog=new AlertDialog.Builder(this).setTitle("الصوت").setView(box).setPositiveButton("تم",null).create();
    seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int p,boolean u){audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC,p,0);label.setText("مستوى صوت الوسائط: "+Math.round(p*100f/Math.max(1,max))+"%");}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
    dialog.show();
  }
  private void showDeviceInfoDialog(boolean thermal){
    String details=thermal?"مراقبة حرارة الجهاز والطاقة التفصيلية غير متاحة في هذه النسخة.\nيمكن عرض مستوى البطارية من شريط النظام.":"الجهاز: "+Build.MANUFACTURER+" "+Build.MODEL+"\nإصدار Android: "+Build.VERSION.RELEASE+"\nSDK: "+Build.VERSION.SDK_INT;
    new AlertDialog.Builder(this).setTitle(thermal?"الحرارة والطاقة":"معلومات الجهاز").setMessage(details).setPositiveButton("حسنًا",null).show();
  }
  private void showShortcutsDialog(){
    new AlertDialog.Builder(this).setTitle("الاختصارات").setMessage("إعادة توسيط المشهد: زر إعادة التوسيط.\nإظهار الأدوات: الشريط الجانبي.\nالخروج من وضع النظارة: الضغط المطوّل على المشهد أو زر الرجوع.").setPositiveButton("حسنًا",null).show();
  }

  private void openHomeSettings() {
    if(homeScreen!=null)homeScreen.setVisibility(View.GONE);
    if(environmentsPanel!=null)environmentsPanel.setVisibility(View.GONE);
    if(activeSettingsPage!=null && settingsShell!=null)settingsShell.removeView(activeSettingsPage);
    activeSettingsPage=null;
    if(settingsShell!=null)settingsShell.setVisibility(View.VISIBLE);
    if(settingsScroll!=null){settingsScroll.setVisibility(View.VISIBLE);settingsScroll.post(()->settingsScroll.scrollTo(0,0));}
    if(toolRail!=null)toolRail.setVisibility(View.GONE);
    setToolbarSelection(null);
  }

  private void setGlassesMode(boolean enabled) {
    if (enabled) {
      preferredOrientation = prefs.getInt("preferred_orientation", preferredOrientation);
      setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
    } else {
      setRequestedOrientation(preferredOrientation);
    }
    if (enabled && youtubeWindow != null && youtubeWindow.isOpen()) youtubeWindow.close();
    renderer.setStereo(enabled);
    if(status!=null)status.setVisibility(View.GONE);
    if(fpsLabel!=null)fpsLabel.setVisibility(View.GONE);
    if(toolRail!=null)toolRail.setVisibility(enabled?View.GONE:View.VISIBLE);
    if(settingsScroll!=null)settingsScroll.setVisibility(View.GONE);
    if(environmentsPanel!=null)environmentsPanel.setVisibility(View.GONE);
    if(eyeDivider!=null)eyeDivider.setVisibility(View.GONE);
    if(homeScreen!=null)homeScreen.setVisibility(enabled?View.GONE:View.VISIBLE);
    if(settingsShell!=null)settingsShell.setVisibility(View.GONE);
    if(!enabled&&toolRail!=null)toolRail.setVisibility(View.GONE);
    if(!enabled&&toolbarButtons!=null)setToolbarSelection(null);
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
    if (touchControl) { touchYaw=0f; touchPitch=0f; renderer.updateTouchRotation(0f,0f); }
    else renderer.recenter();
  }

  private void setTouchControl(boolean enabled) {
    touchControl=enabled; prefs.edit().putBoolean("touch_control",enabled).apply();
    if(sensors!=null) sensors.unregisterListener(this);
    if(!enabled && prefs.getBoolean("gyro_enabled",true) && sensors!=null && rotationSensor!=null && gl!=null && gl.isShown()) sensors.registerListener(this,rotationSensor,SensorManager.SENSOR_DELAY_GAME);
    if(enabled && renderer!=null) renderer.updateTouchRotation(touchYaw,touchPitch);
  }

  @Override public void onBackPressed() {
    if (youtubeWindow != null && youtubeWindow.isOpen()) { youtubeWindow.close(); return; }
    if (isGlassesMode()) { setGlassesMode(false); return; }
    if (activeSettingsPage != null) {
      settingsShell.removeView(activeSettingsPage);
      activeSettingsPage = null;
      settingsScroll.setVisibility(View.VISIBLE);
      settingsScroll.post(() -> settingsScroll.scrollTo(0, 0));
      return;
    }
    if (settingsShell != null && settingsShell.getVisibility() == View.VISIBLE) {
      settingsShell.setVisibility(View.GONE);
      settingsScroll.setVisibility(View.GONE);
      if (homeScreen != null) homeScreen.setVisibility(View.VISIBLE);
      if (toolRail != null) toolRail.setVisibility(View.VISIBLE);
      setToolbarSelection(null);
      return;
    }
    if (environmentsPanel != null && environmentsPanel.getVisibility() == View.VISIBLE) {
      environmentsPanel.setVisibility(View.GONE);
      if (environmentOpenedFromSettings) {
        environmentOpenedFromSettings=false;
        settingsShell.setVisibility(View.VISIBLE);
        settingsScroll.setVisibility(View.VISIBLE);
        if (toolRail != null) toolRail.setVisibility(View.GONE);
        if (homeScreen != null) homeScreen.setVisibility(View.GONE);
      } else if (homeScreen != null) {
        homeScreen.setVisibility(View.VISIBLE);
      }
      setToolbarSelection(null);
      return;
    }
    super.onBackPressed();
  }

  @Override protected void onResume() {
    super.onResume();
    if (gl != null) gl.onResume();
    if (!touchControl && prefs.getBoolean("gyro_enabled",true) && sensors != null && rotationSensor != null)
      sensors.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_GAME);
  }

  @Override protected void onPause() {
    if (youtubeWindow != null && youtubeWindow.isOpen()) youtubeWindow.close();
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
    private FloatBuffer quadVertices, quadUvs;
    private int sceneProgram, distortionProgram, texture;
    private int scenePosLoc, sceneUvLoc, sceneMvpLoc, sceneTexLoc;
    private int distPosLoc, distUvLoc, distSceneLoc, distK1Loc, distK2Loc, distAspectLoc, distCenterLoc;
    private int eyeFbo, eyeColorTex, eyeDepthRb, fboWidth, fboHeight;
    private int vertexCount;
    private int width, height;
    private final float[] current = new float[16], center = new float[16], inverse = new float[16];
    private final float[] view = new float[16], eyeProj = new float[16], mvp = new float[16];
    private boolean hasRotation = false;
    private volatile boolean stereo = false;
    private volatile int ipdMm = IPD_DEFAULT_MM;
    private volatile int targetFps = 60;
    private long nextFrameDeadlineNs = 0L;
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

    void setTargetFps(int fps) {
      targetFps = fps == 30 ? 30 : 60;
      nextFrameDeadlineNs = 0L;
    }

    private void paceFrame() {
      long interval = 1_000_000_000L / Math.max(1, targetFps);
      long now = System.nanoTime();
      if (nextFrameDeadlineNs == 0L) nextFrameDeadlineNs = now;
      long remaining = nextFrameDeadlineNs - now;
      if (remaining > 0L) {
        try {
          Thread.sleep(remaining / 1_000_000L, (int)(remaining % 1_000_000L));
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
        }
        now = System.nanoTime();
      }
      nextFrameDeadlineNs = Math.max(nextFrameDeadlineNs + interval, now);
    }

    synchronized void updateRotation(float[] m) {
      System.arraycopy(m, 0, current, 0, 16);
      if (!hasRotation) { System.arraycopy(m, 0, center, 0, 16); hasRotation = true; }
    }
    synchronized void updateTouchRotation(float yaw, float pitch) {
      float[] m=new float[16]; Matrix.setIdentityM(m,0);
      Matrix.rotateM(m,0,(float)Math.toDegrees(-yaw),0f,1f,0f);
      Matrix.rotateM(m,0,(float)Math.toDegrees(pitch),1f,0f,0f);
      System.arraycopy(m,0,current,0,16);
      Matrix.setIdentityM(center,0);
      if(!hasRotation) hasRotation=true;
    }
    int getMaxTextureSize() { return Math.max(2048, maxTextureSize); }
    boolean isTextureLimitReady() { return textureLimitReady; }
    void setStereo(boolean value) { stereo = value; }
    boolean isStereo() { return stereo; }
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
      paceFrame();
      long fpsNow = System.nanoTime();
      if (fpsWindowStartNs == 0L) fpsWindowStartNs = fpsNow;
      fpsFrames++;
      long fpsElapsed = fpsNow - fpsWindowStartNs;
      if (fpsElapsed >= 1_000_000_000L) {
        final int measuredFps = Math.round(fpsFrames * 1_000_000_000f / fpsElapsed);
        fpsFrames = 0; fpsWindowStartNs = fpsNow;
        host.runOnUiThread(() -> {
          if (System.currentTimeMillis() < host.fpsDisplayUntil && !host.isGlassesMode()) {
            host.fpsLabel.setText("FPS: " + measuredFps);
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
      Matrix.transposeM(inverse, 0, current, 0);
      Matrix.multiplyMM(view, 0, inverse, 0, center, 0);
      // Share the camera's room-relative yaw/pitch with the anchored YouTube overlay.
      if (host.youtubeWindow != null && host.youtubeWindow.isOpen()) {
        float cameraYaw = (float)Math.atan2(view[8], view[10]);
        float cameraPitch = (float)Math.asin(Math.max(-1f, Math.min(1f, -view[9])));
        host.youtubeWindow.updateCameraOrientation(cameraYaw, cameraPitch);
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