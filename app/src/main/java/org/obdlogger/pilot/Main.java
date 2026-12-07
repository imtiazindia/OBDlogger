package org.obdlogger.pilot;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Typeface;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

public class Main extends Activity {
  Journal db;
  LinearLayout page;
  TextView status, metrics, detail, window;
  Button start, mark, share, remove, focus;
  Trace trace;
  String selected;
  Long center;
  Handler handler = new Handler(Looper.getMainLooper());

  int pad(int n) {
    return Math.round(getResources().getDisplayMetrics().density * n);
  }

  public void onCreate(Bundle state) {
    super.onCreate(state);
    db = new Journal(this);
    if (Replay.running == null) db.stop(db.active(), true);
    db.prune();
    selected = state != null ? state.getString("id") : null;
    if (selected == null || db.first("SELECT id FROM sessions WHERE id=?", selected) == null)
      selected = db.first("SELECT id FROM sessions ORDER BY started DESC LIMIT 1");
    ScrollView scroll = new ScrollView(this);
    page = new LinearLayout(this);
    page.setOrientation(1);
    scroll.setBackgroundColor(0xfff8faf8);
    scroll.addView(page);
    setContentView(scroll);
    if (Build.VERSION.SDK_INT >= 30)
      scroll.setOnApplyWindowInsetsListener(
          (v, i) -> {
            android.graphics.Insets bars =
                i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return i;
          });
    page.setPadding(pad(20), pad(16), pad(20), pad(24));
    text("OBD Logger", 32, true);
    text("Offline pilot  /  Synthetic replay", 16, false);
    status = text("", 20, true);
    metrics = text("", 16, false);
    start =
        button(
            "Start replay",
            () -> {
              if (Replay.running != null)
                startService(new Intent(this, Replay.class).setAction("stop"));
              else {
                if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED)
                  requestPermissions(
                      new String[] {android.Manifest.permission.POST_NOTIFICATIONS}, 4);
                center = null;
                startForegroundService(new Intent(this, Replay.class));
              }
            });
    mark = button("Mark symptom", this::marker);
    text("Session timeline", 22, true);
    window = text("", 14, false);
    trace = new Trace(this, db);
    page.addView(trace, new LinearLayout.LayoutParams(-1, pad(160)));
    focus = button("Review marker window", this::markers);
    detail = text("", 15, false);
    button("Session history", this::history);
    share =
        button(
            "Share CSV and report",
            () -> {
              try {
                startActivity(Export.share(this, db, selected));
              } catch (Exception ex) {
                toast("Export failed: " + ex.getMessage());
              }
            });
    remove =
        button(
            "Delete session",
            () ->
                new AlertDialog.Builder(this)
                    .setMessage(
                        "Delete this session and its local exports? Shared copies remain with their"
                            + " recipients.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Delete",
                        (d, w) -> {
                          db.delete(selected);
                          selected =
                              db.first("SELECT id FROM sessions ORDER BY started DESC LIMIT 1");
                          center = null;
                          refresh();
                        })
                    .show());
    text(
        "Sessions are kept locally for 30 days. Export any you want to keep. Live adapter capture"
            + " requires a verified adapter.",
        14,
        false);
  }

  void toast(String msg) {
    Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
  }

  TextView text(String s, int size, boolean bold) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(0xff193932);
    t.setPadding(0, pad(6), 0, pad(4));
    if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
    page.addView(t);
    return t;
  }

  Button button(String s, Runnable run) {
    Button b = new Button(this);
    b.setText(s);
    b.setAllCaps(false);
    page.addView(b);
    b.setOnClickListener(v -> run.run());
    return b;
  }

  String when(long utc) {
    return Instant.ofEpochMilli(utc)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("dd MMM  HH:mm:ss"));
  }

  void history() {
    ArrayList<String> ids = new ArrayList<>(), labels = new ArrayList<>();
    try (Cursor c = db.query("SELECT id,started FROM sessions ORDER BY started DESC")) {
      while (c.moveToNext()) {
        ids.add(c.getString(0));
        labels.add(when(c.getLong(1)) + " · " + c.getString(0).substring(0, 8));
      }
    }
    if (ids.isEmpty()) {
      toast("No saved sessions");
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle("Saved sessions")
        .setItems(
            labels.toArray(new String[0]),
            (d, w) -> {
              selected = ids.get(w);
              center = null;
              refresh();
            })
        .show();
  }

  Spinner spinner(LinearLayout box, String... options) {
    Spinner s = new Spinner(this);
    ArrayAdapter<String> a =
        new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, options);
    s.setAdapter(a);
    box.addView(s);
    return s;
  }

  void marker() {
    String id = Replay.running;
    if (id == null) return;
    long opened = db.elapsed(id);
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(1);
    box.setPadding(pad(20), 0, pad(20), 0);
    Spinner tag =
        spinner(
            box,
            "weak horn",
            "lights dim",
            "infotainment reset",
            "AC interruption",
            "no crank",
            "other");
    Spinner state = spinner(box, "parked", "starting", "idling", "crawling", "other");
    EditText offset = new EditText(this);
    offset.setSingleLine();
    offset.setInputType(2);
    offset.setHint("Seconds before opening (optional)");
    box.addView(offset);
    EditText note = new EditText(this);
    note.setHint("Owner or workshop note (optional)");
    box.addView(note);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("Mark while stopped or as passenger")
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create();
    dialog.show();
    dialog
        .getButton(-1)
        .setOnClickListener(
            v -> {
              if (!id.equals(Replay.running)) {
                dialog.dismiss();
                return;
              }
              String raw = offset.getText().toString();
              long seconds;
              try {
                seconds = raw.isEmpty() ? 0 : Long.parseLong(raw);
                if (seconds < 0 || seconds > opened / 1000) throw new NumberFormatException();
              } catch (NumberFormatException ex) {
                offset.setError("Enter seconds within this session");
                return;
              }
              db.event(
                  id,
                  opened - seconds * 1000,
                  "marker",
                  "",
                  "",
                  "",
                  "",
                  seconds > 0 ? "estimated" : "not_applicable",
                  "",
                  tag.getSelectedItem().toString(),
                  state.getSelectedItem().toString(),
                  note.getText().toString());
              dialog.dismiss();
              refresh();
            });
  }

  void markers() {
    ArrayList<String> names = new ArrayList<>();
    ArrayList<Long> times = new ArrayList<>();
    names.add("Latest observations");
    times.add(null);
    try (Cursor c =
        db.query(
            "SELECT ms,tag,state FROM events WHERE id=? AND kind='marker' ORDER BY ms", selected)) {
      while (c.moveToNext()) {
        times.add(c.getLong(0));
        names.add(c.getLong(0) / 1000 + " s · " + c.getString(1) + " · " + c.getString(2));
      }
    }
    new AlertDialog.Builder(this)
        .setTitle("Timeline window")
        .setItems(
            names.toArray(new String[0]),
            (d, w) -> {
              center = times.get(w);
              refresh();
            })
        .show();
  }

  String lastRunning;

  void refresh() {
    String active = Replay.running;
    if (active != null && !active.equals(lastRunning)) {
      selected = active;
      center = null;
    }
    lastRunning = active;
    boolean exists = selected != null, live = exists && selected.equals(active);
    start.setText(active == null ? "Start synthetic replay" : "Stop replay");
    mark.setEnabled(active != null);
    remove.setEnabled(exists && !live);
    share.setEnabled(exists && !live);
    focus.setEnabled(exists);
    trace.id = selected;
    if (!exists) {
      status.setText("Ready to replay");
      metrics.setText("Start a session to see voltage and RPM.");
      window.setText("No observations yet");
      detail.setText("");
      trace.invalidate();
      return;
    }
    String end = db.first("SELECT note FROM events WHERE id=? AND kind='session_end'", selected);
    status.setText(live ? Replay.status : end == null ? "Stopped" : end);
    StringBuilder values = new StringBuilder();
    long last = Long.parseLong(db.first("SELECT max(ms) FROM events WHERE id=?", selected));
    long now = live ? db.elapsed(selected) : last;
    for (String sig : new String[] {"control_module_voltage", "rpm"}) {
      try (Cursor c =
          db.query(
              "SELECT value,unit,quality,ms FROM events WHERE id=? AND signal=? ORDER BY seq DESC"
                  + " LIMIT 1",
              selected,
              sig)) {
        values.append(sig.equals("rpm") ? "RPM" : "Control module").append("   ");
        if (c.moveToFirst()) {
          long age = Math.max(0, now - c.getLong(3));
          values
              .append(
                  "valid".equals(c.getString(2))
                      ? c.getString(0) + " " + c.getString(1)
                      : c.getString(2))
              .append("  ·  ")
              .append(age / 1000)
              .append(" s old");
          if (live && age > 2000) values.append(" · stale");
        } else values.append("waiting");
        values.append("\n");
      }
    }
    metrics.setText(values.toString().trim());
    trace.to = center == null ? last : Math.min(last, center + 30000);
    trace.from = Math.max(0, (center == null ? last - 60000 : center - 30000));
    window.setText(
        trace.from / 1000 + "–" + trace.to / 1000 + " s from start  ·  amber marks symptoms");
    trace.invalidate();
    detail.setText(
        Export.summary(db, selected)
            + "\nSession "
            + selected.substring(0, 8)
            + " · "
            + db.first("SELECT count(*) FROM events WHERE id=? AND kind='marker'", selected)
            + " markers");
  }

  Runnable update =
      new Runnable() {
        public void run() {
          refresh();
          handler.postDelayed(this, 1000);
        }
      };

  protected void onResume() {
    super.onResume();
    handler.post(update);
  }

  protected void onPause() {
    handler.removeCallbacks(update);
    super.onPause();
  }

  protected void onSaveInstanceState(Bundle b) {
    super.onSaveInstanceState(b);
    b.putString("id", selected);
  }

  protected void onDestroy() {
    db.close();
    super.onDestroy();
  }
}
