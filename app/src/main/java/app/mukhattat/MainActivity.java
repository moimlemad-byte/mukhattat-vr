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
  private volatile boolean panoramaReady = false;

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    getWindow().getDecorView().setSystemUiVisibility(
      View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
      View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
      View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);

    FrameLayout root = new FrameLayout(this);
    gl = new GLSurfaceView(this);
    gl.setEGLContextClientVersion(2);
    renderer = new PanoramaRenderer();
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

    Button center = new Button(this);
    center.setText("إعادة توسيط النظر");
    center.setTextSize(13);
    center.setOnClickListener(v -> renderer.recenter());
    FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
    bottom.bottomMargin = 18;
    root.addView(center, bottom);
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
    loadPolyHavenPanorama();
  }

  private void loadPolyHavenPanorama() {
    new Thread(() -> {
      File file = new File(getFilesDir(), "forest_slope.jpg");
      try {
        if (!file.exists() || file.length() < 100000) {
          URL url = new URL("https://dl.polyhaven.org/file/ph-assets/HDRIs/extra/Tonemapped%20JPG/forest_slope.jpg");
          HttpURLConnection c = (HttpURLConnection)url.openConnection();
          c.setConnectTimeout(15000);
          c.setReadTimeout(30000);
          c.setInstanceFollowRedirects(true);
          c.connect();
          if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
          FileOutputStream out = new FileOutputStream(file);
          byte[] buf = new byte[16384];
          int n;
          while ((n = c.getInputStream().read(buf)) != -1) out.write(buf, 0, n);
          out.close();
          c.disconnect();
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = Math.max(1, Math.min(8, bounds.outWidth / 2048));
        opts.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        if (bitmap == null) throw new Exception("تعذّر فك صورة البيئة");
        gl.queueEvent(() -> {
          renderer.setPanorama(bitmap);
          panoramaReady = true;
          runOnUiThread(() -> status.setText("الغابة • Poly Haven / CC0\nتتبّع الرأس مفعّل — إعادة التوسيط من الزر"));
        });
      } catch (Exception e) {
        runOnUiThread(() -> status.setText("تعذّر تنزيل صورة Poly Haven. تظهر بيئة احتياطية محلية.\nتحقّق من اتصال الإنترنت ثم أعد فتح التطبيق."));
      }
    }, "polyhaven-download").start();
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
      "attribute vec3 aPosition; attribute vec2 aTex; uniform mat4 uMvp; varying vec2 vTex;" +
      "void main(){vTex=aTex;gl_Position=uMvp*vec4(aPosition,1.0);}";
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
    private boolean hasRotation = false, needsTexture = true;
    private Bitmap pendingBitmap;
    PanoramaRenderer() {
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
    synchronized void recenter() {
      System.arraycopy(current,0,center,0,16);
    }
    synchronized void setPanorama(Bitmap b) { pendingBitmap=b; needsTexture=true; }
    @Override public void onSurfaceCreated(GL10 unused, EGLConfig config) {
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
      upload(makeFallback());
    }
    private int shader(int type,String src) {
      int s=GLES20.glCreateShader(type); GLES20.glShaderSource(s,src); GLES20.glCompileShader(s); return s;
    }
    private Bitmap makeFallback() {
      int w=1024,h=512; Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.RGB_565);
      Canvas c=new Canvas(b); Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
      p.setShader(new LinearGradient(0,0,0,h,0xff9ab6b4,0xff142b25,Shader.TileMode.CLAMP)); c.drawRect(0,0,w,h,p); p.setShader(null);
      p.setColor(0xff183126);
      for(int i=0;i<80;i++){float x=(i*137)%w;float top=90+(i*43)%190;p.setStrokeWidth(5+(i%8));c.drawLine(x,top,x, h,p);p.setStyle(Paint.Style.FILL);c.drawCircle(x,top,18+(i%30),p);}
      return b;
    }
    private void upload(Bitmap b) {
      if(b==null)return;
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture);
      android.opengl.GLUtils.texImage2D(GLES20.GL_TEXTURE_2D,0,b,0);
      if(b.getWidth()!=1024)b.recycle();
    }
    @Override public void onSurfaceChanged(GL10 unused,int w,int h) {
      width=w;height=h;GLES20.glViewport(0,0,w,h);
      Matrix.perspectiveM(projection,0,92f,w/(float)Math.max(1,h),0.1f,100f);
    }
    @Override public void onDrawFrame(GL10 unused) {
      GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT|GLES20.GL_DEPTH_BUFFER_BIT);
      if(needsTexture){synchronized(this){if(pendingBitmap!=null){upload(pendingBitmap);pendingBitmap=null;needsTexture=false;}}}
      // current and center are full 3-axis orientation matrices. Never
      // extract/clamp yaw: the matrix preserves continuous 360-degree turns.
      // Sensor-to-world is orthonormal, so transpose is its true inverse.
      // center is captured only on the first sensor sample or button press.
      Matrix.transposeM(inverse,0,current,0);
      Matrix.multiplyMM(view,0,inverse,0,center,0);
      Matrix.multiplyMM(mvp,0,projection,0,view,0);
      GLES20.glUseProgram(program);
      int pos=GLES20.glGetAttribLocation(program,"aPosition");
      int uv=GLES20.glGetAttribLocation(program,"aTex");
      int matrix=GLES20.glGetUniformLocation(program,"uMvp");
      GLES20.glUniformMatrix4fv(matrix,1,false,mvp,0);
      vertices.position(0); uvs.position(0);
      GLES20.glEnableVertexAttribArray(pos); GLES20.glVertexAttribPointer(pos,3,GLES20.GL_FLOAT,false,0,vertices);
      GLES20.glEnableVertexAttribArray(uv); GLES20.glVertexAttribPointer(uv,2,GLES20.GL_FLOAT,false,0,uvs);
      GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D,texture);
      GLES20.glUniform1i(GLES20.glGetUniformLocation(program,"uTexture"),0);
      GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,vertexCount);
      GLES20.glDisableVertexAttribArray(pos); GLES20.glDisableVertexAttribArray(uv);
    }
  }
}