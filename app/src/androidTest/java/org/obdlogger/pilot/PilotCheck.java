package org.obdlogger.pilot;

import android.app.*;
import android.content.*;
import android.os.*;
import java.io.File;
import java.nio.file.Files;
import java.util.List;

/** Creates and removes one synthetic session in the installed build. */
public class PilotCheck extends Instrumentation {
  public void onCreate(Bundle args) {
    super.onCreate(args);
    start();
  }

  void require(boolean condition, String message) {
    if (!condition) throw new AssertionError(message);
  }

  public void onStart() {
    Bundle result = new Bundle();
    Context ctx = getTargetContext();
    Journal store = new Journal(ctx);
    String id = null;
    int code = Activity.RESULT_CANCELED;
    try {
      require(store.active() == null, "A session is already running");
      require(Pid.decode(66, 65, 66, 53, 2).equals("13.570"), "Voltage decode");
      require(Pid.decode(12, 65, 12, 12, 128).equals("800.00"), "RPM decode");
      require(Export.field("=1+1").contains("'=1+1"), "Unsafe CSV cell");
      Main screen =
          (Main)
              startActivitySync(
                  new Intent(ctx, Main.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
      runOnMainSync(() -> screen.start.performClick());
      for (int n = 0; n < 50 && store.active() == null; n++) SystemClock.sleep(100);
      id = store.active();
      require(id != null, "Replay did not start");
      SystemClock.sleep(32000);
      runOnMainSync(() -> ctx.startService(new Intent(ctx, Replay.class).setAction("stop")));
      for (int n = 0; n < 50 && store.active() != null; n++) SystemClock.sleep(100);
      require(store.active() == null, "Replay did not stop");
      for (String kind : new String[] {"sample", "gap", "marker", "session_end"})
        require(
            store.first("SELECT 1 FROM events WHERE id=? AND kind=?", id, kind) != null,
            "Missing " + kind);
      for (String quality : new String[] {"timeout", "unsupported", "valid"})
        require(
            store.first("SELECT 1 FROM events WHERE id=? AND quality=?", id, quality) != null,
            "Missing " + quality);
      String count = store.first("SELECT count(*) FROM events WHERE id=?", id);
      SystemClock.sleep(1300);
      require(
          count.equals(store.first("SELECT count(*) FROM events WHERE id=?", id)),
          "Polling after stop");
      Export.share(ctx, store, id);
      File[] files = new File(ctx.getCacheDir(), "exports").listFiles();
      int checked = 0;
      for (File file : files) {
        if (!file.getName().contains(id)) continue;
        List<String> lines = Files.readAllLines(file.toPath());
        if (file.getName().endsWith(".csv")) {
          require(
              lines.get(0).equals(Export.HEADER) && lines.size() == Integer.parseInt(count) + 1,
              "CSV rows");
          require(lines.get(1).contains(id), "CSV session ID");
        } else {
          String report = String.join("\n", lines);
          require(
              report.contains(id)
                  && report.contains("revision " + count)
                  && report.contains("lights dim")
                  && report.contains("sample offset"),
              "Markdown evidence");
        }
        checked++;
      }
      require(checked == 2, "Expected two exports");
      result.putString(
          "stream",
          "PASS · "
              + count
              + " events; PID decoding, replay, timeout, unsupported, gap, marker, stop and"
              + " matching exports\n"
              + Export.summary(store, id));
      runOnMainSync(screen::finish);
      code = Activity.RESULT_OK;
    } catch (Throwable e) {
      result.putString("stream", "FAIL · " + android.util.Log.getStackTraceString(e));
    } finally {
      if (id != null && store.active() == null) store.delete(id);
      store.close();
    }
    finish(code, result);
  }
}
