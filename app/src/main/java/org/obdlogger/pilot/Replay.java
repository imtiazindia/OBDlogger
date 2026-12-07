package org.obdlogger.pilot;

import android.app.*;
import android.content.*;
import android.os.*;
import java.util.Locale;

public class Replay extends Service {
  static String running;
  static String status = "Stopped";
  Journal db;
  Handler handler = new Handler(Looper.getMainLooper());
  PowerManager.WakeLock lock;
  long gapStart = -1;
  int cycle;

  public IBinder onBind(Intent i) {
    return null;
  }

  public void onCreate() {
    super.onCreate();
    db = new Journal(this);
  }

  public int onStartCommand(Intent i, int flags, int startId) {
    if (i == null || "stop".equals(i.getAction())) {
      finish();
      return START_NOT_STICKY;
    }
    if (running != null) return START_NOT_STICKY;
    NotificationManager nm = getSystemService(NotificationManager.class);
    nm.createNotificationChannel(
        new NotificationChannel("capture", "Recording", NotificationManager.IMPORTANCE_LOW));
    PendingIntent open =
        PendingIntent.getActivity(
            this, 0, new Intent(this, Main.class), PendingIntent.FLAG_IMMUTABLE);
    PendingIntent stop =
        PendingIntent.getService(
            this,
            1,
            new Intent(this, Replay.class).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE);
    startForeground(
        1,
        new Notification.Builder(this, "capture")
            .setContentTitle("OBD Logger · synthetic replay")
            .setContentText("Recording locally")
            .setSmallIcon(android.R.drawable.ic_menu_recent_history)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, "Stop", stop)
            .build());
    db.stop(db.active(), true);
    running = db.start();
    status = "Connecting to replay";
    cycle = 0;
    lock =
        getSystemService(PowerManager.class)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OBDLogger:Replay");
    lock.acquire();
    handler.postDelayed(this::tick, 250);
    return START_NOT_STICKY;
  }

  void sample(String name, int pid, int raw, String quality) {
    String value = "";
    if ("valid".equals(quality)) value = Pid.decode(pid, 0x41, pid, raw >> 8, raw & 255);
    db.event(
        running,
        db.elapsed(running),
        "sample",
        name,
        String.format(Locale.ROOT, "Replay Mode 01 PID %02X", pid),
        value,
        pid == 66 ? "V" : "rpm",
        quality,
        "",
        "",
        "",
        "");
  }

  void closeGap() {
    if (gapStart < 0) return;
    long now = db.elapsed(running);
    db.event(
        running,
        now,
        "gap",
        "",
        "",
        "",
        "",
        "disconnected",
        "" + (now - gapStart),
        "",
        "",
        "Replay transport gap");
    gapStart = -1;
  }

  void tick() {
    int phase = cycle++ % 40;
    long now = db.elapsed(running);
    if (phase >= 20 && phase <= 23) {
      status = "Gap · reconnecting";
      if (gapStart < 0) gapStart = now;
    } else {
      closeGap();
      status = "Recording";
      sample(
          "control_module_voltage",
          66,
          phase == 12 ? 11200 : 13600 + (int) (90 * Math.sin(phase)),
          "valid");
      if (phase == 12)
        db.event(
            running,
            now,
            "marker",
            "",
            "",
            "",
            "",
            "not_applicable",
            "",
            "lights dim",
            "idling",
            "Synthetic fixture");
      handler.postDelayed(
          () ->
              sample(
                  "rpm",
                  12,
                  3200 + phase * 4,
                  phase == 7 ? "timeout" : phase == 30 ? "unsupported" : "valid"),
          phase == 7 ? 750 : 110);
    }
    handler.postDelayed(this::tick, 1000);
  }

  void finish() {
    handler.removeCallbacksAndMessages(null);
    if (running != null) {
      closeGap();
      db.stop(running, false);
      running = null;
    }
    status = "Stopped";
    if (lock != null && lock.isHeld()) lock.release();
    stopForeground(STOP_FOREGROUND_REMOVE);
    stopSelf();
  }

  public void onDestroy() {
    finish();
    db.close();
    super.onDestroy();
  }
}
