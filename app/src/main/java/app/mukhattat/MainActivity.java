package app.mukhattat;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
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
  private GLSurfaceView gl;
  private PanoramaRenderer renderer;
  private SensorManager sensors;
  private Sensor rotationSensor;
  private TextView status;
  private ProgressBar loading;
  private Button glassesButton, exitGlasses, centerButton;
  private SeekBar ipdSeek, distortionSeek;
  private TextView ipdLabel, distortionLabel;
  private LinearLayout opticsPanel;
  private View eyeDivider;
  private SharedPreferences prefs;

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
    prefs = getSharedPreferences("vr_settings", MODE_PRIVATE);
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
    status.setTextSize(13);
    status.setGravity(Gravity.CENTER);
    status.setPadding(18, 10, 18, 10);
    status.setBackgroundColor(0x99081720);
    FrameLayout.LayoutParams top = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
    top.topMargin = 22;
    root.addView(status, top);

    loading = new ProgressBar(this);
    FrameLayout.LayoutParams loadingParams = new FrameLayout.LayoutParams(64, 64, Gravity.CENTER);
    root.addView(loading, loadingParams);

    Button center = new Button(this);
    center.setText("إعادة توسيط النظر");
    center.setTextSize(13);
    centerButton = center;
    center.setOnClickListener(v -> renderer.recenter());
    FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    bottom.bottomMargin = 18;
    root.addView(center, bottom);
    glassesButton = new Button(this);
    glassesButton.setText("وضع النظارة");
    FrameLayout.LayoutParams gbp = new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.END);
    gbp.setMargins(8,8,18,18); root.addView(glassesButton,gbp);
    glassesButton.setOnClickListener(v -> setGlassesMode(true));
    opticsPanel = new LinearLayout(this);
    opticsPanel.setOrientation(LinearLayout.VERTICAL);
    opticsPanel.setPadding(14,10,14,10);
    opticsPanel.setBackgroundColor(0xdd081720);
    FrameLayout.LayoutParams panelParams = new FrameLayout.LayoutParams(dp(280),-2,Gravity.TOP|Gravity.START);
    panelParams.setMargins(dp(12),dp(12),dp(12),0);
    root.addView(opticsPanel,panelParams);

    ipdLabel = new TextView(this); ipdLabel.setTextColor(0xffffffff); ipdLabel.setTextSize(13);
    opticsPanel.addView(ipdLabel,new LinearLayout.LayoutParams(-1,-2));
    ipdSeek = new SeekBar(this); ipdSeek.setMax(20);
    int savedIpd=Math.max(54,Math.min(74,prefs.getInt("ipd",63)));
    ipdSeek.setProgress(savedIpd-54);
    opticsPanel.addView(ipdSeek,new LinearLayout.LayoutParams(-1,dp(42)));
    ipdSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar b,int p,boolean user) {
        int mm=54+p; ipdLabel.setText("المسافة بين العينين: "+mm+" مم");
        renderer.setIpd(mm); if(user) prefs.edit().putInt("ipd",mm).apply();
      }
      public void onStartTrackingTouch(SeekBar b) {}
      public void onStopTrackingTouch(SeekBar b) {}
    });
    renderer.setIpd(savedIpd); ipdLabel.setText("المسافة بين العينين: "+savedIpd+" مم");

    distortionLabel = new TextView(this); distortionLabel.setTextColor(0xffffffff); distortionLabel.setTextSize(13);
    opticsPanel.addView(distortionLabel,new LinearLayout.LayoutParams(-1,-2));
    distortionSeek = new SeekBar(this); distortionSeek.setMax(100);
    int savedDistortion=Math.max(0,Math.min(100,prefs.getInt("barrel_strength",45)));
    distortionSeek.setProgress(savedDistortion);
    opticsPanel.addView(distortionSeek,new LinearLayout.LayoutParams(-1,dp(42)));
    distortionSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
      public void onProgressChanged(SeekBar b,int p,boolean user) {
        distortionLabel.setText("قوة تصحيح العدسات: "+p+"%");
        renderer.setBarrelStrength(p); if(user) prefs.edit().putInt("barrel_strength",p).apply();
      }
      public void onStartTrackingTouch(SeekBar b) {}
      public void onStopTrackingTouch(SeekBar b) {}
    });
    renderer.setBarrelStrength(savedDistortion);
    distortionLabel.setText("قوة تصحيح العدسات: "+savedDistortion+"%");

    eyeDivider = new View(this); eyeDivider.setBackgroundColor(0x99ffffff);
    FrameLayout.LayoutParams dividerParams = new FrameLayout.LayoutParams(dp(1),-1,Gravity.CENTER);
    root.addView(eyeDivider,dividerParams); eyeDivider.setVisibility(View.GONE);

    exitGlasses = new Button(this); exitGlasses.setText("خروج"); exitGlasses.setTextSize(11);
    exitGlasses.setMinWidth(0); exitGlasses.setMinimumWidth(0); exitGlasses.setPadding(dp(8),0,dp(8),0);
    exitGlasses.setOnClickListener(v -> setGlassesMode(false));
    FrameLayout.LayoutParams ep = new FrameLayout.LayoutParams(dp(64),dp(38),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
    ep.topMargin=dp(6); root.addView(exitGlasses,ep); exitGlasses.setVisibility(View.GONE);
    setContentView(root);

    sensors = (SensorManager)getSystemService(SENSOR_SERVICE);
    // Prefer the game rotation vector: responsive orientation without magnetic-north correction.
    rotationSensor = sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
    if (rotationSensor == null) rotationSensor = sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
    if (rotationSensor == null) {
      status.setText("هذا الهاتف لا يوفّر مستشعر اتجاه متوافقاً.");
    } else {
      status.setText("مُخطَّط VR  •  حرّك رأسك لاستكشاف الغابة 360°");
    }
    loadBundledPanorama();
  }

  // Decode the bundled CC0 panorama off the UI thread; no runtime network access.
  private void loadBundledPanorama() {
    status.setText("جارٍ تحميل البيئة الواقعية من ملفات التطبيق...");
    loading.setVisibility(View.VISIBLE);
    new Thread(() -> {
      Bitmap bitmap = null;
      try {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inPreferredConfig = Bitmap.Config.RGB_565;
        opts.inScaled = false;
        bitmap = BitmapFactory.decodeStream(getAssets().open("forest_slope.jpg"), null, opts);
        if (bitmap == null || bitmap.getWidth() != 4096 || bitmap.getHeight() != 2048)
          throw new Exception("صورة البيئة المضمنة غير صالحة أو بأبعاد غير متوقعة");
        final Bitmap ready = bitmap;
        renderer.setPanorama(ready);
      } catch (Exception e) {
        if (bitmap != null) bitmap.recycle();
        runOnUiThread(() -> {
          loading.setVisibility(View.GONE);
          status.setText("تعذّر تحميل صورة البيئة المضمنة. لا توجد صورة بديلة مرسومة.");
        });
      }
    }, "bundled-panorama-decode").start();
  }

  private int dp(float value) { return (int)(value * getResources().getDisplayMetrics().density + 0.5f); }

  private void setGlassesMode(boolean enabled) {
    renderer.setStereo(enabled);
    int v=enabled?View.GONE:View.VISIBLE;
    status.setVisibility(v); centerButton.setVisibility(v); glassesButton.setVisibility(v);
    opticsPanel.setVisibility(v);
    eyeDivider.setVisibility(enabled?View.VISIBLE:View.GONE);
    exitGlasses.setVisibility(enabled?View.VISIBLE:View.GONE);
    if(enabled) exitGlasses.postDelayed(() -> { if(isGlassesMode()) exitGlasses.setVisibility(View.GONE); }, 3500);
  }

  private boolean isGlassesMode() { return renderer != null && renderer.isStereo(); }

  @Override public void onBackPressed() {
    if(isGlassesMode()) { setGlassesMode(false); return; }
    super.onBackPressed();
  }

  @Override protected void onResume() {
    super.onResume();
    if (gl != null) gl.onResume();
    if (sensors != null && rotationSensor != null)
      sensors.registerListener(this, rotationSensor, SensorManager.SENSOR_DELAY_GAME);
  }

  @Override protected void onPause() {
    if (sensors != null) sensors.unregisterListener(this);
    if (gl != null) gl.onPause();
    super.onPause();
  }

  @Override public void onSensorChanged(SensorEvent event) {
    if (rotationSensor == null || event.sensor.getType() != rotationSensor.getType()) return;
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
    private static final String VERT =
      "attribute vec3 aPosition; attribute vec2 aTex; uniform mat4 uMvp; uniform float uK; varying vec2 vTex;" +
      "void main(){vTex=aTex; vec4 clip=uMvp*vec4(aPosition,1.0); vec2 p=clip.xy/clip.w; float r2=dot(p,p); " +
      "p*=1.0-uK*r2; clip.xy=p*clip.w; gl_Position=clip;}";
    private static final String FRAG =
      "precision mediump float; varying vec2 vTex; uniform sampler2D uTexture;" +
      "void main(){gl_FragColor=texture2D(uTexture,vec2(vTex.x,1.0-vTex.y));}";
    private FloatBuffer vertices, uvs;
    private int program, texture;
    private int vertexCount;
    private int width, height;
    private final float[] projection = new float[16], current = new float[16];
    private final float[] center = new float[16], inverse = new float[16];
    private final float[] view = new float[16], mvp = new float[16];
    private boolean hasRotation = false;
    private volatile boolean stereo=false;
    private volatile int ipdMm=63;
    private volatile int barrelStrength=45;
    private volatile boolean needsTexture = true;
    private volatile Bitmap panoramaBitmap;
    private final MainActivity host;
    PanoramaRenderer(MainActivity activity) {
      host = activity;
      Matrix.setIdentityM(current,0);
      Matrix.setIdentityM(center,0);
      buildSphere(72, 36);
    }
    private void buildSphere(int slices, int stacks) {
      int count = slices * stacks * 6;
      float[] p = new float[count * 3], t = new float[count * 2];
      int pi=0, ti=0;
      for(int y=0;y<stacks;y++) for(int x=0;x<slices;x++) {
        int[][] cells={{x,y},{x+1,y},{x,y+1},{x+1,y},{x+1,y+1},{x,y+1}};
        for(int[] cell:cells) {
          float u=cell[0]/(float)slices, v=cell[1]/(float)stacks;
          double lon=(u-.5)*Math.PI*2, lat=(v-.5)*Math.PI;
          // Equirectangular panorama: increasing U must move toward screen-right,
          // not screen-left, when viewed from inside the sphere.
          p[pi++]=(float)(Math.cos(lat)*Math.sin(lon));
          p[pi++]=(float)Math.sin(lat);
          p[pi++]=(float)(-Math.cos(lat)*Math.cos(lon));
          t[ti++]=u; t[ti++]=v;
        }
      }
      vertexCount=count;
      vertices=ByteBuffer.allocateDirect(p.length*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
      vertices.put(p).position(0);
      uvs=ByteBuffer.allocateDirect(t.length*4).order(ByteOrder.nativeOrder()).asFloatBuffer();
      uvs.put(t).position(0);
    }
    synchronized void updateRotation(float[] m) {
      System.arraycopy(m,0,current,0,16);
      if(!hasRotation){System.arraycopy(m,0,center,0,16);hasRotation=true;}
    }
    void setStereo(boolean value) { stereo=value; }
    boolean isStereo() { return stereo; }
    void setIpd(int value) { ipdMm=Math.max(54,Math.min(74,value)); }
    void setBarrelStrength(int value) { barrelStrength=Math.max(0,Math.min(100,value)); }
    synchronized void recenter() {
      System.arraycopy(current,0,center,0,16);
    }
    synchronized void setPanorama(Bitmap b) {
      // Keep the decoded bitmap alive so a recreated EGL context can rebuild its GL texture.
      Bitmap previous = panoramaBitmap;
      panoramaBitmap = b;
      needsTexture = true;
      if (previous != null && previous != b) previous.recycle();
    }
    @Override public void onSurfaceCreated(GL10 unused, EGLConfig config) {
      needsTexture = true;
      GLES20.glClearColor(0.01f,0.025f,0.04f,1f);
      GLES20.glEnable(GLES20.GL_DEPTH_TEST);
      GLES20.glDisable(GLES20.GL_CULL_FACE);
      program=GLES20.glCreateProgram();
      int vs=shader(GLES20.GL_VERTEX_SHADER,VERT), fs=shader(GLES20.GL_FRAGMENT_SHADER,FRAG);
      GLES20.glAttachShader(program,vs); GLES20.glAttachShader(program,fs); GLES20.glLinkProgram(program);
      int[] tex=new int[1]; GLES20.glGenTextures(1,tex,0); texture=tex[0];
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_S,GLES20.GL_REPEAT);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_WRAP_T,GLES20.GL_CLAMP_TO_EDGE);
      // The real bundled panorama is uploaded asynchronously when decoding completes.
    }
    private int shader(int type,String src) {
      int s=GLES20.glCreateShader(type); GLES20.glShaderSource(s,src); GLES20.glCompileShader(s); return s;
    }
    private void upload(Bitmap b) {
      if(b==null || b.isRecycled()) return;
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture);
      android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,b,0);
      GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MIN_FILTER,GLES20.GL_LINEAR_MIPMAP_LINEAR);
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,GLES20.GL_TEXTURE_MAG_FILTER,GLES20.GL_LINEAR);
    }
    @Override public void onSurfaceChanged(GL10 unused,int w,int h) {
      width=w;height=h;GLES20.glViewport(0,0,w,h);
      Matrix.perspectiveM(projection,0,75f,w/(float)Math.max(1,h),0.1f,100f);
    }
    @Override public void onDrawFrame(GL10 unused) {
      GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT|GLES20.GL_DEPTH_BUFFER_BIT);
      if(needsTexture) {
        synchronized(this) {
          Bitmap image = panoramaBitmap;
          if(image != null && !image.isRecycled()) {
            upload(image);
            needsTexture = false;
            host.runOnUiThread(() -> {
              host.loading.setVisibility(View.GONE);
              host.status.setText("Forest Slope • Poly Haven • CC0\nبيئة 360° محفوظة داخل التطبيق");
            });
          }
        }
      }
      // current and center are full 3-axis orientation matrices. Never
      // extract/clamp yaw: the matrix preserves continuous 360-degree turns.
      // Sensor-to-world is orthonormal, so transpose is its true inverse.
      // center is captured only on the first sensor sample or button press.
      Matrix.transposeM(inverse,0,current,0);
      Matrix.multiplyMM(view,0,inverse,0,center,0);
      GLES20.glUseProgram(program);
      int pos=GLES20.glGetAttribLocation(program,"aPosition"), uv=GLES20.glGetAttribLocation(program,"aTex");
      int matrix=GLES20.glGetUniformLocation(program,"uMvp");
      int distortion=GLES20.glGetUniformLocation(program,"uK");
      vertices.position(0); uvs.position(0);
      GLES20.glEnableVertexAttribArray(pos); GLES20.glVertexAttribPointer(pos,3,GLES20.GL_FLOAT,false,0,vertices);
      GLES20.glEnableVertexAttribArray(uv); GLES20.glVertexAttribPointer(uv,2,GLES20.GL_FLOAT,false,0,uvs);
      GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture);
      GLES20.glUniform1i(GLES20.glGetUniformLocation(program,"uTexture"),0);
      int eyes=stereo?2:1, ew=stereo?Math.max(1,width/2):width;
      for(int eye=0;eye<eyes;eye++) {
        GLES20.glViewport(stereo?eye*ew:0,0,ew,height);
        float[] proj=new float[16], eyeView=new float[16];
        Matrix.perspectiveM(proj,0,75f,ew/(float)Math.max(1,height),0.1f,100f);
        System.arraycopy(view,0,eyeView,0,16);
        float offset=stereo?(eye==0?-1f:1f)*(ipdMm/2000f):0f;
        Matrix.translateM(eyeView,0,offset,0f,0f);
        Matrix.multiplyMM(mvp,0,proj,0,eyeView,0);
        GLES20.glUniformMatrix4fv(matrix,1,false,mvp,0);
        GLES20.glUniform1f(distortion,stereo?(barrelStrength/100f)*0.35f:0.0f);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,vertexCount);
      }
      GLES20.glViewport(0,0,width,height);
      GLES20.glDisableVertexAttribArray(pos); GLES20.glDisableVertexAttribArray(uv);
    }
  }
}