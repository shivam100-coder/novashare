package online.novacraft.novashare;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.hardware.Camera;
import android.view.*;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.*;
import java.io.*;
import java.util.concurrent.*;

@SuppressWarnings("deprecation")
public final class ScanActivity extends Activity implements SurfaceHolder.Callback {
  Camera camera;
  final ExecutorService decoder = Executors.newSingleThreadExecutor();

  static byte[] render(String ip) throws Exception {
    BitMatrix m =
        new com.google.zxing.qrcode.QRCodeWriter()
            .encode("novashare://" + ip, BarcodeFormat.QR_CODE, 480, 480);
    int[] pixels = new int[480 * 480];
    for (int i = 0; i < pixels.length; i++)
      pixels[i] = m.get(i % 480, i / 480) ? 0xff142040 : Color.WHITE;
    Bitmap bitmap = Bitmap.createBitmap(pixels, 480, 480, Bitmap.Config.ARGB_8888);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
    bitmap.recycle();
    return out.toByteArray();
  }

  public void onCreate(android.os.Bundle b) {
    super.onCreate(b);
    SurfaceView view = new SurfaceView(this);
    setContentView(view);
    view.getHolder().addCallback(this);
    TextView tip = new TextView(this);
    tip.setText("Scan the host’s NovaShare QR code");
    tip.setTextSize(18);
    tip.setTextColor(Color.WHITE);
    tip.setGravity(Gravity.CENTER);
    tip.setBackgroundColor(0xdd142040);
    addContentView(tip, new FrameLayout.LayoutParams(-1, 180, Gravity.BOTTOM));
  }

  public void surfaceCreated(SurfaceHolder holder) {
    try {
      camera = Camera.open();
      camera.setDisplayOrientation(90);
      Camera.Parameters p = camera.getParameters();
      if (p.getSupportedFocusModes().contains("continuous-picture"))
        p.setFocusMode("continuous-picture");
      camera.setParameters(p);
      camera.setPreviewDisplay(holder);
      camera.startPreview();
      next();
    } catch (Exception e) {
      Toast.makeText(this, "Camera unavailable. Enter the address manually.", Toast.LENGTH_LONG)
          .show();
      finish();
    }
  }

  void next() {
    if (camera == null || isFinishing()) return;
    camera.setOneShotPreviewCallback(
        (data, c) -> {
          Camera.Size s = c.getParameters().getPreviewSize();
          decoder.execute(
              () -> {
                try {
                  LuminanceSource src =
                      new PlanarYUVLuminanceSource(
                          data, s.width, s.height, 0, 0, s.width, s.height, false);
                  String text =
                      new com.google.zxing.qrcode.QRCodeReader()
                          .decode(new BinaryBitmap(new HybridBinarizer(src)))
                          .getText();
                  if (text.matches("novashare://[0-9]{1,3}(\\.[0-9]{1,3}){3}")) {
                    runOnUiThread(
                        () -> {
                          setResult(RESULT_OK, new Intent().putExtra("ip", text.substring(12)));
                          finish();
                        });
                    return;
                  }
                } catch (Exception ignored) {
                }
                runOnUiThread(this::next);
              });
        });
  }

  public void surfaceChanged(SurfaceHolder h, int f, int w, int height) {}

  public void surfaceDestroyed(SurfaceHolder holder) {
    if (camera != null) {
      camera.setOneShotPreviewCallback(null);
      camera.release();
      camera = null;
    }
  }

  public void onDestroy() {
    decoder.shutdownNow();
    super.onDestroy();
  }
}
