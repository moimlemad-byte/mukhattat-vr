package app.mukhattat;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.media.MediaPlayer;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.graphics.SurfaceTexture;
import android.opengl.GLES11Ext;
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
import android.text.InputType;
import android.view.inputmethod.InputMethodManager;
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
  private View eyeDivider;
  private SharedPreferences prefs;
  private static final int REQUEST_VIDEO = 7412;
  private Uri selectedVideoUri;
  private MediaPlayer videoPlayer;
  private android.view.Surface videoSurface;
  private SurfaceTexture videoSurfaceTexture;
  private LinearLayout videoControlsPanel;
  private android.widget.ImageButton videoPlayButton;
  private LinearLayout videoButton;
  private YoutubeVirtualDisplay youtubeDisplay;
  private volatile SurfaceTexture youtubeSurfaceTexture;
  private LinearLayout youtubeControls;
  private android.widget.ImageButton youtubeBackButton,youtubeSearchButton,youtubeCloseButton;
  private boolean youtubeRequested=false,youtubeTouching=false;
  private long youtubeDownTime=0L;
  private float youtubeLastX=640f,youtubeLastY=360f;
  private SeekBar videoSizeSeek;
  private float videoScreenSize = 1.0f;

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
    prefs = getSharedPreferences("vr_settings", MODE_PRIVATE);
    touchControl = prefs.getBoolean("touch_control", false);
    invertHorizontal = prefs.getBoolean("invert_horizontal", true);
    invertVertical = prefs.getBoolean("invert_vertical", true);
    selectedEnvironment = prefs.getString("environment", "forest_slope");
    String savedVideoUri = prefs.getString("video_uri", null);
    if (savedVideoUri != null) { try { selectedVideoUri = Uri.parse(savedVideoUri); } catch (Exception ignored) {} }
    videoScreenSize = Math.max(0.65f, Math.min(1.55f, prefs.getFloat("video_screen_size", 1.0f)));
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
    Switch invX=new Switch(this); invX.setText("عكس الأفقي"); invX.setTextColor(-1); invX.setTextSize(14);
    invX.setThumbTintList(ColorStateList.valueOf(0xffeeeeee)); invX.setTrackTintList(ColorStateList.valueOf(0x88ffffff));
    invX.setChecked(invertHorizontal); invX.setOnCheckedChangeListener((v,on)->{invertHorizontal=on;prefs.edit().putBoolean("invert_horizontal",on).apply();});
    settingsPanel.addView(invX,new LinearLayout.LayoutParams(-1,dp(48)));
    Switch invY=new Switch(this); invY.setText("عكس الرأسي"); invY.setTextColor(-1); invY.setTextSize(14);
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
    toolRail.setLayoutDirection(View.LAYOUT_DIRECTION_LTR); toolRail.setPadding(dp(4),dp(8),dp(4),dp(8));
    toolRail.setBackground(createGlassPill()); toolRail.setElevation(dp(12)); toolRail.setClipToOutline(true);
    FrameLayout.LayoutParams rp=new FrameLayout.LayoutParams(-1,dp(92),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
    rp.leftMargin=dp(12);rp.rightMargin=dp(12);rp.bottomMargin=dp(20);root.addView(toolRail,rp);
    LinearLayout envBtn=makeToolbarButton(R.drawable.ic_toolbar_environments,"البيئات");
    LinearLayout setBtn=makeToolbarButton(R.drawable.ic_toolbar_settings,"الإعدادات");
    LinearLayout recBtn=makeToolbarButton(R.drawable.ic_toolbar_recenter,"توسيط");
    LinearLayout vrBtn=makeToolbarButton(R.drawable.ic_toolbar_glasses,"النظارة");
    LinearLayout youtubeBtn=makeToolbarButton(R.drawable.ic_toolbar_youtube,"يوتيوب");
    videoButton=makeToolbarButton(R.drawable.ic_toolbar_video,"فيديو");
    toolbarButtons=new LinearLayout[]{envBtn,setBtn,recBtn,vrBtn,youtubeBtn,videoButton};
    for(int i=0;i<toolbarButtons.length;i++){LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(0,dp(76),1f);toolRail.addView(toolbarButtons[i],ip);}
    envBtn.setOnClickListener(v->{boolean show=environmentsPanel.getVisibility()!=View.VISIBLE;settingsScroll.setVisibility(View.GONE);videoControlsPanel.setVisibility(View.GONE);environmentsPanel.setVisibility(show?View.VISIBLE:View.GONE);setToolbarSelection(show?envBtn:null);});
    setBtn.setOnClickListener(v->{boolean show=settingsScroll.getVisibility()!=View.VISIBLE;environmentsPanel.setVisibility(View.GONE);videoControlsPanel.setVisibility(View.GONE);settingsScroll.setVisibility(show?View.VISIBLE:View.GONE);if(show)settingsScroll.post(()->settingsScroll.scrollTo(0,0));setToolbarSelection(show?setBtn:null);});
    recBtn.setOnClickListener(v->{settingsScroll.setVisibility(View.GONE);environmentsPanel.setVisibility(View.GONE);videoControlsPanel.setVisibility(View.GONE);setToolbarSelection(null);recenterView();});
    vrBtn.setOnClickListener(v->setGlassesMode(true));
    youtubeBtn.setOnClickListener(v->openYoutube());
    videoButton.setOnClickListener(v->{boolean show=videoControlsPanel.getVisibility()!=View.VISIBLE;settingsScroll.setVisibility(View.GONE);environmentsPanel.setVisibility(View.GONE);videoControlsPanel.setVisibility(show?View.VISIBLE:View.GONE);if(show&&selectedVideoUri==null)openVideoPicker();setToolbarSelection(show?videoButton:null);});
    youtubeControls=new LinearLayout(this);youtubeControls.setOrientation(LinearLayout.HORIZONTAL);youtubeControls.setGravity(Gravity.CENTER);youtubeControls.setPadding(dp(7),dp(6),dp(7),dp(6));youtubeControls.setBackground(createGlassPill());youtubeControls.setElevation(dp(14));
    youtubeBackButton=makeIconButton(R.drawable.ic_action_back,"رجوع");youtubeSearchButton=makeIconButton(R.drawable.ic_action_search,"بحث");youtubeCloseButton=makeIconButton(R.drawable.ic_action_close,"إغلاق");
    youtubeControls.addView(youtubeBackButton,new LinearLayout.LayoutParams(dp(48),dp(48)));
    LinearLayout.LayoutParams ys=new LinearLayout.LayoutParams(dp(48),dp(48));ys.leftMargin=dp(6);youtubeControls.addView(youtubeSearchButton,ys);
    LinearLayout.LayoutParams yc=new LinearLayout.LayoutParams(dp(48),dp(48));yc.leftMargin=dp(6);youtubeControls.addView(youtubeCloseButton,yc);
    FrameLayout.LayoutParams yp=new FrameLayout.LayoutParams(-2,dp(60),Gravity.TOP|Gravity.CENTER_HORIZONTAL);yp.topMargin=dp(10);root.addView(youtubeControls,yp);youtubeControls.setVisibility(View.GONE);
    youtubeBackButton.setOnClickListener(v->{if(youtubeDisplay!=null)youtubeDisplay.goBack();});youtubeSearchButton.setOnClickListener(v->showYoutubeSearchInput());youtubeCloseButton.setOnClickListener(v->closeYoutube());
    setToolbarSelection(envBtn);
    gl.setLongClickable(true); gl.setOnLongClickListener(v->{if(isGlassesMode()){setGlassesMode(false);return true;}return false;});
    gl.setOnTouchListener((view,event)->{
      if(youtubeRequested&&renderer!=null&&!isGlassesMode()){
        int a=event.getActionMasked();float[] p=renderer.mapYoutubeTouch(event.getX(),event.getY(),view.getWidth(),view.getHeight());
        if(a==android.view.MotionEvent.ACTION_DOWN&&p!=null&&youtubeDisplay!=null){youtubeTouching=true;youtubeDownTime=event.getDownTime();youtubeLastX=p[0];youtubeLastY=p[1];youtubeDisplay.dispatchTouch(a,youtubeLastX,youtubeLastY,youtubeDownTime);return true;}
        if(youtubeTouching){if(p!=null){youtubeLastX=p[0];youtubeLastY=p[1];}if(youtubeDisplay!=null)youtubeDisplay.dispatchTouch(a,youtubeLastX,youtubeLastY,youtubeDownTime);if(a==android.view.MotionEvent.ACTION_UP||a==android.view.MotionEvent.ACTION_CANCEL)youtubeTouching=false;return true;}
      }
      if(!touchControl||isGlassesMode())return false;
      if(event.getAction()==android.view.MotionEvent.ACTION_DOWN){touchLastX=event.getX();touchLastY=event.getY();return true;}
      if(event.getAction()==android.view.MotionEvent.ACTION_MOVE){float dx=event.getX()-touchLastX,dy=event.getY()-touchLastY;touchLastX=event.getX();touchLastY=event.getY();touchYaw+=(invertHorizontal?dx:-dx)*0.004f;touchPitch=Math.max(-1.45f,Math.min(1.45f,touchPitch+(invertVertical?dy:-dy)*0.004f));renderer.updateTouchRotation(touchYaw,touchPitch);return true;}
      return event.getAction()==android.view.MotionEvent.ACTION_UP||event.getAction()==android.view.MotionEvent.ACTION_CANCEL;
    });;
    
    // Local video theatre controls. Playback is rendered as a curved GL surface inside the panorama.
    videoControlsPanel = new LinearLayout(this);
    videoControlsPanel.setOrientation(LinearLayout.HORIZONTAL);
    videoControlsPanel.setGravity(Gravity.CENTER_VERTICAL);
    videoControlsPanel.setPadding(dp(8), dp(6), dp(8), dp(6));
    videoControlsPanel.setBackground(createGlassPill());
    android.widget.ImageButton chooseVideoButton=makeIconButton(R.drawable.ic_action_folder,"اختيار فيديو");chooseVideoButton.setOnClickListener(v->openVideoPicker());videoControlsPanel.addView(chooseVideoButton,new LinearLayout.LayoutParams(dp(48),dp(48)));
    videoPlayButton=makeIconButton(R.drawable.ic_action_play,"تشغيل الفيديو");videoPlayButton.setEnabled(false);videoPlayButton.setOnClickListener(v->toggleVideoPlayback());LinearLayout.LayoutParams playParams=new LinearLayout.LayoutParams(dp(48),dp(48));playParams.leftMargin=dp(6);videoControlsPanel.addView(videoPlayButton,playParams);
    TextView sizeLabel = new TextView(this);
    sizeLabel.setText("حجم الشاشة");
    sizeLabel.setTextColor(0xffffffff);
    sizeLabel.setTextSize(11);
    sizeLabel.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams sizeLabelParams = new LinearLayout.LayoutParams(dp(74), -1);
    sizeLabelParams.leftMargin = dp(6);
    videoControlsPanel.addView(sizeLabel, sizeLabelParams);
    videoSizeSeek = new SeekBar(this);
    videoSizeSeek.setMax(100);
    int initialVideoSizeProgress = Math.round((videoScreenSize - 0.65f) / 0.9f * 100f);
    videoSizeSeek.setProgress(Math.max(0, Math.min(100, initialVideoSizeProgress)));
    tintSeekBarNeutral(videoSizeSeek);
    videoSizeSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar seek, int progress, boolean fromUser) {
        videoScreenSize = 0.65f + progress / 100f * 0.9f;
        if (renderer != null) renderer.setVideoSize(videoScreenSize);
        if (fromUser) prefs.edit().putFloat("video_screen_size", videoScreenSize).apply();
      }
      public void onStartTrackingTouch(SeekBar seek) {}
      public void onStopTrackingTouch(SeekBar seek) {}
    });
    LinearLayout.LayoutParams videoSizeParams = new LinearLayout.LayoutParams(0, dp(44), 1f);
    videoSizeParams.leftMargin = dp(4);
    videoControlsPanel.addView(videoSizeSeek, videoSizeParams);
    FrameLayout.LayoutParams videoPanelParams = new FrameLayout.LayoutParams(-1, dp(62), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    videoPanelParams.leftMargin = dp(12); videoPanelParams.rightMargin = dp(12); videoPanelParams.bottomMargin = dp(122);
    root.addView(videoControlsPanel, videoPanelParams);
    videoControlsPanel.setVisibility(View.GONE);

    // Video is opened from the shared bottom toolbar.
    if (renderer != null) renderer.setVideoSize(videoScreenSize);

    setContentView(root);
    if(selectedVideoUri!=null){Uri restoredVideo=selectedVideoUri;new Thread(()->applyVideoMetadata(restoredVideo),"saved-video-metadata").start();}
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



  private android.widget.ImageButton makeIconButton(int icon,String description){android.widget.ImageButton b=new android.widget.ImageButton(this);b.setImageResource(icon);b.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);b.setPadding(dp(11),dp(11),dp(11),dp(11));b.setBackground(createRoundedBox(0xA61C1C1E,0x2BFFFFFF,24));b.setColorFilter(0xffffffff);b.setContentDescription(description);return b;}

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
    if(status!=null)status.setVisibility(View.GONE);
    if(fpsLabel!=null)fpsLabel.setVisibility(View.GONE);
    if(toolRail!=null)toolRail.setVisibility(enabled?View.GONE:View.VISIBLE);
    if(settingsScroll!=null)settingsScroll.setVisibility(View.GONE);
    if(environmentsPanel!=null)environmentsPanel.setVisibility(View.GONE);
    if(eyeDivider!=null)eyeDivider.setVisibility(View.GONE);
    if(videoControlsPanel!=null)videoControlsPanel.setVisibility(View.GONE);
    if(youtubeControls!=null)youtubeControls.setVisibility(enabled?View.GONE:(youtubeRequested?View.VISIBLE:View.GONE));
    if(videoButton!=null)videoButton.setVisibility(enabled?View.GONE:View.VISIBLE);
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

  private void openVideoPicker() {
    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
    intent.addCategory(Intent.CATEGORY_OPENABLE);
    intent.setType("video/*");
    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
    try { startActivityForResult(intent, REQUEST_VIDEO); }
    catch (Exception e) { status.setText("تعذّر فتح ملفات الفيديو"); status.setVisibility(View.VISIBLE); }
  }

  @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
    super.onActivityResult(requestCode, resultCode, data);
    if (requestCode != REQUEST_VIDEO || resultCode != RESULT_OK || data == null || data.getData() == null) return;
    Uri uri = data.getData();
    try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
    catch (Exception ignored) {}
    selectedVideoUri = uri;
    prefs.edit().putString("video_uri", uri.toString()).apply();
    videoControlsPanel.setVisibility(View.VISIBLE);
    applyVideoMetadata(uri);
    startSelectedVideo();
  }

  private void applyVideoMetadata(Uri uri){MediaMetadataRetriever r=new MediaMetadataRetriever();try{r.setDataSource(this,uri);int w=Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));int h=Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));int rot=0;try{rot=Integer.parseInt(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));}catch(Exception ignored){}if(rot==90||rot==270){int z=w;w=h;h=z;}if(w>0&&h>0&&gl!=null){final float ar=w/(float)h;final int rd=((rot%360)+360)%360;gl.queueEvent(()->renderer.setVideoFormat(ar,rd));}}catch(Exception e){Log.w("MukhattatVR","Video metadata unavailable",e);}finally{try{r.release();}catch(Exception ignored){}}}

  private void onVideoSurfaceAvailable(SurfaceTexture texture) {
    if (videoSurfaceTexture != null && videoSurfaceTexture != texture) videoSurfaceTexture.release();
    releaseVideoPlayer();
    videoSurfaceTexture = texture;
    if (selectedVideoUri != null) startSelectedVideo();
  }

  private void startSelectedVideo() {
    if (selectedVideoUri == null || videoSurfaceTexture == null) return;
    releaseVideoPlayer();
    try {
      videoSurface = new android.view.Surface(videoSurfaceTexture);
      videoPlayer = new MediaPlayer();
      videoPlayer.setDataSource(this, selectedVideoUri);
      videoPlayer.setSurface(videoSurface);
      videoPlayer.setOnPreparedListener(player -> {
        player.setLooping(true);
        player.start();
        if (videoPlayButton != null) { videoPlayButton.setImageResource(R.drawable.ic_action_pause); videoPlayButton.setEnabled(true); }
        if (status != null) { status.setText("يُعرض الفيديو على شاشة المسرح"); status.setVisibility(View.VISIBLE); status.postDelayed(() -> status.setVisibility(View.GONE), 2500L); }
      });
      videoPlayer.setOnErrorListener((player, what, extra) -> {
        if (videoPlayButton != null) { videoPlayButton.setImageResource(R.drawable.ic_action_play); videoPlayButton.setEnabled(false); }
        return true;
      });
      videoPlayer.prepareAsync();
      if (videoPlayButton != null) { videoPlayButton.setImageResource(R.drawable.ic_action_play); videoPlayButton.setEnabled(false); }
    } catch (Exception e) {
      Log.e("MukhattatVR", "Unable to play selected video", e);
      releaseVideoPlayer();
      if (status != null) { status.setText("تعذّر تشغيل هذا الفيديو"); status.setVisibility(View.VISIBLE); }
    }
  }

  private void toggleVideoPlayback() {
    if (videoPlayer == null) return;
    try {
      if (videoPlayer.isPlaying()) { videoPlayer.pause(); videoPlayButton.setImageResource(R.drawable.ic_action_play); }
      else { videoPlayer.start(); videoPlayButton.setImageResource(R.drawable.ic_action_pause); }
    } catch (IllegalStateException ignored) {}
  }

  private void releaseVideoPlayer() {
    if (videoPlayer != null) { try { videoPlayer.setOnPreparedListener(null); videoPlayer.setOnErrorListener(null); videoPlayer.release(); } catch (Exception ignored) {} videoPlayer = null; }
    if (videoSurface != null) { try { videoSurface.release(); } catch (Exception ignored) {} videoSurface = null; }
    if (videoPlayButton != null) { videoPlayButton.setImageResource(R.drawable.ic_action_play); videoPlayButton.setEnabled(selectedVideoUri != null); }
  }

  private void recenterView() {
    if (touchControl) { touchYaw=0f; touchPitch=0f; renderer.updateTouchRotation(0f,0f); }
    else renderer.recenter();
  }

  private void setTouchControl(boolean enabled) {
    touchControl=enabled; prefs.edit().putBoolean("touch_control",enabled).apply();
    if(sensors!=null) sensors.unregisterListener(this);
    if(!enabled && sensors!=null && rotationSensor!=null && gl!=null && gl.isShown()) sensors.registerListener(this,rotationSensor,SensorManager.SENSOR_DELAY_GAME);
    if(enabled && renderer!=null) renderer.updateTouchRotation(touchYaw,touchPitch);
  }

  private void showYoutubeSearchInput(){if(!youtubeRequested||youtubeDisplay==null)return;EditText q=new EditText(this);q.setSingleLine(true);q.setTextColor(0xff111111);q.setHintTextColor(0xff777777);q.setHint("ابحث في يوتيوب");q.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);AlertDialog d=new AlertDialog.Builder(this).setTitle("بحث YouTube").setView(q).setNegativeButton("إلغاء",null).setPositiveButton("بحث",(x,w)->{String v=q.getText().toString().trim();if(!v.isEmpty()&&youtubeDisplay!=null)youtubeDisplay.search(v);}).create();d.setOnShowListener(x->{d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);q.requestFocus();q.postDelayed(()->{InputMethodManager m=(InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);if(m!=null)m.showSoftInput(q,InputMethodManager.SHOW_IMPLICIT);},150L);});d.show();}
  private void openYoutube(){if(youtubeRequested)return;youtubeRequested=true;youtubeTouching=false;settingsScroll.setVisibility(View.GONE);environmentsPanel.setVisibility(View.GONE);videoControlsPanel.setVisibility(View.GONE);setToolbarSelection(toolbarButtons[4]);youtubeControls.setVisibility(View.VISIBLE);if(gl!=null){gl.queueEvent(()->renderer.openYoutubeScreen());gl.requestRender();}createYoutubeDisplayIfReady();}
  private void onYoutubeSurfaceReady(SurfaceTexture st){runOnUiThread(()->{if(youtubeDisplay!=null){youtubeDisplay.close();youtubeDisplay=null;}youtubeSurfaceTexture=st;createYoutubeDisplayIfReady();});}
  private void createYoutubeDisplayIfReady(){if(!youtubeRequested||youtubeSurfaceTexture==null||youtubeDisplay!=null)return;try{youtubeDisplay=new YoutubeVirtualDisplay(this,youtubeSurfaceTexture);}catch(Throwable e){Log.e("MukhattatVR","YouTube display failed",e);youtubeRequested=false;youtubeControls.setVisibility(View.GONE);renderer.closeYoutubeScreen();status.setText("تعذر تشغيل شاشة يوتيوب");status.setVisibility(View.VISIBLE);}}
  private void closeYoutube(){youtubeRequested=false;youtubeTouching=false;if(youtubeDisplay!=null){youtubeDisplay.close();youtubeDisplay=null;}if(renderer!=null){renderer.closeYoutubeScreen();if(gl!=null)gl.requestRender();}if(youtubeControls!=null)youtubeControls.setVisibility(View.GONE);if(toolbarButtons!=null)setToolbarSelection(null);}

  @Override public void onBackPressed() {
    if(youtubeRequested){if(youtubeDisplay!=null&&youtubeDisplay.canGoBack())youtubeDisplay.goBack();else closeYoutube();return;}
    if (isGlassesMode()) { setGlassesMode(false); return; }
    if (settingsScroll != null && settingsScroll.getVisibility() == View.VISIBLE) { settingsScroll.setVisibility(View.GONE); setToolbarSelection(null); return; }
    if (environmentsPanel != null && environmentsPanel.getVisibility() == View.VISIBLE) { environmentsPanel.setVisibility(View.GONE); setToolbarSelection(null); return; }
    if (videoControlsPanel != null && videoControlsPanel.getVisibility() == View.VISIBLE) { videoControlsPanel.setVisibility(View.GONE); return; }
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
    if (videoPlayer != null) { try { if (videoPlayer.isPlaying()) videoPlayer.pause(); } catch (Exception ignored) {} }
    releaseVideoPlayer();
    super.onPause();
  }

  @Override protected void onDestroy() {
    closeYoutube();
    releaseVideoPlayer();
    if(renderer!=null)renderer.releaseYoutubeSurfaceTexture();
    if (videoSurfaceTexture != null) { try { videoSurfaceTexture.release(); } catch (Exception ignored) {} videoSurfaceTexture = null; }
    super.onDestroy();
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
    private static final String VIDEO_VERT =
      "attribute vec3 aPosition;" +
      "attribute vec2 aTex;" +
      "uniform mat4 uMvp;" +
      "varying vec2 vTex;" +
      "void main(){ vTex=aTex; gl_Position=uMvp*vec4(aPosition,1.0); }";
    private static final String VIDEO_FRAG =
      "#extension GL_OES_EGL_image_external : require\n" +
      "precision mediump float; varying vec2 vTex;" +
      "uniform samplerExternalOES uVideo; uniform mat4 uTexMatrix; uniform float uRotation;" +
      "void main(){float c=cos(uRotation),s=sin(uRotation);vec2 p=vTex-vec2(0.5);vec2 r=mat2(c,-s,s,c)*p+vec2(0.5);vec2 uv=(uTexMatrix*vec4(r,0.0,1.0)).xy;gl_FragColor=texture2D(uVideo,uv);}";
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
    private int videoProgram, videoPosLoc, videoUvLoc, videoMvpLoc, videoSamplerLoc, videoMatrixLoc, videoTexture;
    private FloatBuffer videoVertices, videoUvs;
    private int videoVertexCount;
    private FloatBuffer youtubeVertices,youtubeUvs;private int youtubeVertexCount,youtubeTexture;
    private volatile SurfaceTexture youtubeSurfaceTexture;private volatile boolean youtubeFrameAvailable,youtubeVisible;
    private final float[] youtubeTexMatrix=new float[16],youtubeModel=new float[16],youtubeModelView=new float[16];
    private volatile float videoAspect=16f/9f;private volatile int videoRotationDegrees=0;private int videoRotationLoc;
    private volatile SurfaceTexture videoSurfaceTexture;
    private volatile boolean videoFrameAvailable;
    private volatile float videoSize = 1.0f;
    private final float[] videoTexMatrix = new float[16], videoModel = new float[16], videoModelView = new float[16];
    private int distPosLoc, distUvLoc, distSceneLoc, distK1Loc, distK2Loc, distAspectLoc, distCenterLoc;
    private int eyeFbo, eyeColorTex, eyeDepthRb, fboWidth, fboHeight;
    private int vertexCount;
    private int width, height;
    private final float[] current = new float[16], center = new float[16], inverse = new float[16];
    private final float[] view = new float[16], eyeProj = new float[16], mvp = new float[16];
    private boolean hasRotation = false;
    private volatile boolean stereo = false;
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
      buildCurvedVideoScreen(64,16f/9f);buildCurvedYoutubeScreen(64,16f/9f);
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

    private void buildCurvedVideoScreen(int segments,float aspect) {
      float radius=4.8f,halfHeight=1.42f,halfAngle=Math.min(0.9f,Math.max(0.25f,aspect*halfHeight/radius));
      float[] p = new float[segments * 6 * 3];
      float[] t = new float[segments * 6 * 2];
      int pi = 0, ti = 0;
      for (int i = 0; i < segments; i++) {
        float a0 = -halfAngle + (2f * halfAngle * i / segments);
        float a1 = -halfAngle + (2f * halfAngle * (i + 1) / segments);
        float x0 = radius * (float)Math.sin(a0), z0 = -radius * (float)Math.cos(a0);
        float x1 = radius * (float)Math.sin(a1), z1 = -radius * (float)Math.cos(a1);
        float u0 = i / (float)segments, u1 = (i + 1) / (float)segments;
        float[][] pos = {{x0,-halfHeight,z0},{x1,-halfHeight,z1},{x0,halfHeight,z0},
                         {x1,-halfHeight,z1},{x1,halfHeight,z1},{x0,halfHeight,z0}};
        float[][] uv = {{u0,1f},{u1,1f},{u0,0f},{u1,1f},{u1,0f},{u0,0f}};
        for (int k=0;k<6;k++) { p[pi++]=pos[k][0];p[pi++]=pos[k][1];p[pi++]=pos[k][2];t[ti++]=uv[k][0];t[ti++]=uv[k][1]; }
      }
      videoVertexCount = segments * 6;
      videoVertices = ByteBuffer.allocateDirect(p.length*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
      videoVertices.put(p).position(0);
      videoUvs = ByteBuffer.allocateDirect(t.length*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
      videoUvs.put(t).position(0);
    }
    private void buildCurvedYoutubeScreen(int segments,float aspect){float radius=4.8f,hh=1.42f,ha=aspect*hh/radius;float[] p=new float[segments*18],t=new float[segments*12];int pi=0,ti=0;for(int i=0;i<segments;i++){float a0=-ha+2f*ha*i/segments,a1=-ha+2f*ha*(i+1)/segments,x0=radius*(float)Math.sin(a0),z0=-radius*(float)Math.cos(a0),x1=radius*(float)Math.sin(a1),z1=-radius*(float)Math.cos(a1),u0=i/(float)segments,u1=(i+1)/(float)segments;float[][] ps={{x0,-hh,z0},{x1,-hh,z1},{x0,hh,z0},{x1,-hh,z1},{x1,hh,z1},{x0,hh,z0}},uv={{u0,1},{u1,1},{u0,0},{u1,1},{u1,0},{u0,0}};for(int k=0;k<6;k++){p[pi++]=ps[k][0];p[pi++]=ps[k][1];p[pi++]=ps[k][2];t[ti++]=uv[k][0];t[ti++]=uv[k][1];}}youtubeVertexCount=segments*6;youtubeVertices=ByteBuffer.allocateDirect(p.length*4).order(ByteOrder.nativeOrder()).asFloatBuffer();youtubeVertices.put(p).position(0);youtubeUvs=ByteBuffer.allocateDirect(t.length*4).order(ByteOrder.nativeOrder()).asFloatBuffer();youtubeUvs.put(t).position(0);}
    void setVideoFormat(float aspect,int rotation){videoAspect=Math.max(.5f,Math.min(3.5f,aspect));videoRotationDegrees=rotation;buildCurvedVideoScreen(64,videoAspect);}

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
    void setVideoSize(float value) { videoSize = Math.max(0.65f, Math.min(1.55f, value)); }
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

      videoProgram = buildProgram(VIDEO_VERT, VIDEO_FRAG);
      if (videoProgram != 0) {
        videoPosLoc = GLES20.glGetAttribLocation(videoProgram, "aPosition");
        videoUvLoc = GLES20.glGetAttribLocation(videoProgram, "aTex");
        videoMvpLoc = GLES20.glGetUniformLocation(videoProgram, "uMvp");
        videoSamplerLoc = GLES20.glGetUniformLocation(videoProgram, "uVideo");
        videoMatrixLoc = GLES20.glGetUniformLocation(videoProgram, "uTexMatrix");videoRotationLoc=GLES20.glGetUniformLocation(videoProgram,"uRotation");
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

      createYoutubeSurfaceTexture();
      int[] external = new int[1];
      GLES20.glGenTextures(1, external, 0);
      videoTexture = external[0];
      GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTexture);
      GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
      GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
      SurfaceTexture newVideoTexture = new SurfaceTexture(videoTexture);
      newVideoTexture.setOnFrameAvailableListener(st -> { videoFrameAvailable = true; if (host.gl != null) host.gl.requestRender(); });
      videoSurfaceTexture = newVideoTexture;
      Matrix.setIdentityM(videoTexMatrix, 0);
      host.runOnUiThread(() -> host.onVideoSurfaceAvailable(newVideoTexture));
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

    private void drawVideoScreen(int eyeW) {
      SurfaceTexture st = videoSurfaceTexture;
      if (st == null || videoProgram == 0 || videoTexture == 0) return;
      if (videoFrameAvailable) {
        try { st.updateTexImage(); st.getTransformMatrix(videoTexMatrix); videoFrameAvailable = false; }
        catch (Exception e) { Log.w(TAG, "Video frame update failed", e); return; }
      }
      Matrix.setIdentityM(videoModel, 0);
      Matrix.scaleM(videoModel, 0, videoSize, videoSize, 1f);
      Matrix.multiplyMM(videoModelView, 0, view, 0, videoModel, 0);
      Matrix.multiplyMM(mvp, 0, eyeProj, 0, videoModelView, 0);
      GLES20.glUseProgram(videoProgram);
      videoVertices.position(0); videoUvs.position(0);
      GLES20.glEnableVertexAttribArray(videoPosLoc);
      GLES20.glVertexAttribPointer(videoPosLoc, 3, GLES20.GL_FLOAT, false, 0, videoVertices);
      GLES20.glEnableVertexAttribArray(videoUvLoc);
      GLES20.glVertexAttribPointer(videoUvLoc, 2, GLES20.GL_FLOAT, false, 0, videoUvs);
      GLES20.glUniformMatrix4fv(videoMvpLoc, 1, false, mvp, 0);
      GLES20.glUniformMatrix4fv(videoMatrixLoc, 1, false, videoTexMatrix, 0);GLES20.glUniform1f(videoRotationLoc,(float)Math.toRadians(videoRotationDegrees));
      GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
      GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTexture);
      GLES20.glUniform1i(videoSamplerLoc, 0);
      GLES20.glDisable(GLES20.GL_DEPTH_TEST);
      GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, videoVertexCount);
      GLES20.glEnable(GLES20.GL_DEPTH_TEST);
      GLES20.glDisableVertexAttribArray(videoPosLoc);
      GLES20.glDisableVertexAttribArray(videoUvLoc);
    }

    private synchronized void getView(float[] out){Matrix.transposeM(inverse,0,current,0);Matrix.multiplyMM(out,0,inverse,0,center,0);}
    void openYoutubeScreen(){getView(view);if(!Matrix.invertM(youtubeModel,0,view,0))Matrix.setIdentityM(youtubeModel,0);youtubeVisible=true;}
    void closeYoutubeScreen(){youtubeVisible=false;}
    void releaseYoutubeSurfaceTexture(){SurfaceTexture st=youtubeSurfaceTexture;youtubeSurfaceTexture=null;if(st!=null){try{st.release();}catch(Throwable ignored){}}}
    private void createYoutubeSurfaceTexture(){if(youtubeSurfaceTexture!=null){try{youtubeSurfaceTexture.release();}catch(Throwable ignored){}}int[] ids=new int[1];GLES20.glGenTextures(1,ids,0);youtubeTexture=ids[0];GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,youtubeTexture);GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_CLAMP_TO_EDGE);GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);youtubeSurfaceTexture=new SurfaceTexture(youtubeTexture);youtubeSurfaceTexture.setDefaultBufferSize(1280,720);youtubeSurfaceTexture.setOnFrameAvailableListener(st->{youtubeFrameAvailable=true;if(host.gl!=null)host.gl.requestRender();});Matrix.setIdentityM(youtubeTexMatrix,0);SurfaceTexture ready=youtubeSurfaceTexture;host.runOnUiThread(()->host.onYoutubeSurfaceReady(ready));}
    synchronized float[] mapYoutubeTouch(float x,float y,int vw,int vh){if(!youtubeVisible||vw<=0||vh<=0)return null;int rw=stereo?Math.max(1,vw/2):vw,tx=stereo&&x>=rw?(int)x-rw:(int)x;float[] v=new float[16],pr=new float[16],vp=new float[16],ivp=new float[16],im=new float[16];getView(v);Matrix.perspectiveM(pr,0,75f,rw/(float)vh,.1f,100f);Matrix.multiplyMM(vp,0,pr,0,v,0);if(!Matrix.invertM(ivp,0,vp,0)||!Matrix.invertM(im,0,youtubeModel,0))return null;float nx=tx/(float)rw*2-1,ny=1-y/(float)vh*2;float[] a=new float[4],b=new float[4];Matrix.multiplyMV(a,0,ivp,0,new float[]{nx,ny,-1,1},0);Matrix.multiplyMV(b,0,ivp,0,new float[]{nx,ny,1,1},0);for(int i=0;i<3;i++){a[i]/=a[3];b[i]/=b[3];}float[] d={b[0]-a[0],b[1]-a[1],b[2]-a[2]},o=new float[4],ld=new float[4];Matrix.multiplyMV(o,0,im,0,a,0);Matrix.multiplyMV(ld,0,im,0,new float[]{d[0],d[1],d[2],0},0);float A=ld[0]*ld[0]+ld[2]*ld[2],B=2*(o[0]*ld[0]+o[2]*ld[2]),C=o[0]*o[0]+o[2]*o[2]-4.8f*4.8f,disc=B*B-4*A*C;if(disc<0||A<1e-7)return null;float root=(float)Math.sqrt(disc),t0=(-B-root)/(2*A),t1=(-B+root)/(2*A),tt=t0>0?t0:t1;if(tt<=0)return null;float hx=o[0]+tt*ld[0],hy=o[1]+tt*ld[1],hz=o[2]+tt*ld[2],ang=(float)Math.atan2(hx,-hz),ha=(16f/9f)*1.42f/4.8f;if(Math.abs(ang)>ha||Math.abs(hy)>1.42f)return null;return new float[]{(ang+ha)/(2*ha)*1280f,(1-(hy+1.42f)/2.84f)*720f};}
    private void drawYoutubeScreen(int eyeW){if(!youtubeVisible||youtubeSurfaceTexture==null||videoProgram==0||youtubeTexture==0)return;Matrix.multiplyMM(videoModelView,0,view,0,youtubeModel,0);Matrix.multiplyMM(mvp,0,eyeProj,0,videoModelView,0);GLES20.glUseProgram(videoProgram);youtubeVertices.position(0);youtubeUvs.position(0);GLES20.glEnableVertexAttribArray(videoPosLoc);GLES20.glVertexAttribPointer(videoPosLoc,3,GLES20.GL_FLOAT,false,0,youtubeVertices);GLES20.glEnableVertexAttribArray(videoUvLoc);GLES20.glVertexAttribPointer(videoUvLoc,2,GLES20.GL_FLOAT,false,0,youtubeUvs);GLES20.glUniformMatrix4fv(videoMvpLoc,1,false,mvp,0);GLES20.glUniformMatrix4fv(videoMatrixLoc,1,false,youtubeTexMatrix,0);GLES20.glUniform1f(videoRotationLoc,0f);GLES20.glActiveTexture(GLES20.GL_TEXTURE0);GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES,youtubeTexture);GLES20.glUniform1i(videoSamplerLoc,0);GLES20.glDisable(GLES20.GL_DEPTH_TEST);GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,youtubeVertexCount);GLES20.glEnable(GLES20.GL_DEPTH_TEST);GLES20.glDisableVertexAttribArray(videoPosLoc);GLES20.glDisableVertexAttribArray(videoUvLoc);}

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
      if(youtubeFrameAvailable&&youtubeSurfaceTexture!=null){try{youtubeSurfaceTexture.updateTexImage();youtubeSurfaceTexture.getTransformMatrix(youtubeTexMatrix);youtubeFrameAvailable=false;}catch(Exception e){Log.w(TAG,"YouTube frame update failed",e);}}
      if (videoFrameAvailable && videoSurfaceTexture != null) {
        try { videoSurfaceTexture.updateTexImage(); videoSurfaceTexture.getTransformMatrix(videoTexMatrix); videoFrameAvailable = false; }
        catch (Exception e) { Log.w(TAG, "Video frame update failed", e); }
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
          drawVideoScreen(eyeW);drawYoutubeScreen(eyeW);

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
          drawVideoScreen(eyeW);drawYoutubeScreen(eyeW);
        }
        GLES20.glViewport(0, 0, width, height);
      }
    }
  }
}
// Rebuild marker: YouTube curved-screen and icon-control integration.
