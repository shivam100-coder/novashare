package online.novacraft.novashare;

import android.app.*;
import android.content.*;
import android.os.*;

public final class TransferService extends Service {
  private PowerManager.WakeLock lock;

  public IBinder onBind(Intent i) {
    return null;
  }

  public void onCreate() {
    super.onCreate();
    getSystemService(NotificationManager.class)
        .createNotificationChannel(
            new NotificationChannel(
                "session", "Active transfers", NotificationManager.IMPORTANCE_LOW));
    Intent open =
        new Intent(this, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    Notification n =
        new Notification.Builder(this, "session")
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("NovaShare • Private session")
            .setContentText("Sharing is active. Tap to return or disconnect.")
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
            .build();
    startForeground(72, n);
    lock =
        getSystemService(PowerManager.class)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NovaShare:Session");
    lock.acquire(3600000L);
  }

  public int onStartCommand(Intent i, int flags, int id) {
    return START_NOT_STICKY;
  }

  public void onTimeout(int id, int type) {
    stopSelf();
  }

  public void onDestroy() {
    if (lock != null && lock.isHeld()) lock.release();
    super.onDestroy();
  }
}
