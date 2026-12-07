package org.obdlogger.pilot;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import androidx.core.content.FileProvider;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

final class Export {
  static final String HEADER =
      "schema_version,session_id,revision,seq,observed_at_utc,elapsed_ms,display_timezone,event_type,signal,source,value,unit,quality,gap_duration_ms,marker_tag,operating_state,note";

  static String field(String value) {
    String s = value == null ? "" : value;
    if (s.matches("(?s)^\\s*[=+@-].*")
        || s.startsWith("\t")
        || s.startsWith("\r")
        || s.startsWith("\n")) s = "'" + s;
    return "\"" + s.replace("\"", "\"\"") + "\"";
  }

  static String summary(Journal db, String id) {
    StringBuilder out = new StringBuilder();
    try (Cursor c =
        db.query(
            "SELECT signal,unit,count(*),min(CAST(value AS REAL)),max(CAST(value AS"
                + " REAL)),max(ms)-min(ms) FROM events WHERE id=? AND quality='valid' GROUP BY"
                + " signal,unit",
            id)) {
      while (c.moveToNext()) {
        int n = c.getInt(2);
        out.append(c.getString(0))
            .append(" · ")
            .append(n)
            .append(" valid · ")
            .append(c.getString(3))
            .append("–")
            .append(c.getString(4))
            .append(" ")
            .append(c.getString(1));
        if (n > 1 && c.getLong(5) > 0)
          out.append(String.format(Locale.ROOT, " · %.2f Hz", (n - 1) * 1000.0 / c.getLong(5)));
        out.append("\n");
      }
    }
    out.append("Recorded disconnect time · ")
        .append(db.first("SELECT coalesce(sum(CAST(gap AS INTEGER)),0) FROM events WHERE id=?", id))
        .append(" ms");
    return out.toString();
  }

  static Intent share(Context ctx, Journal db, String id) throws IOException {
    String rev = db.first("SELECT count(*) FROM events WHERE id=?", id);
    String zone = db.first("SELECT zone FROM sessions WHERE id=?", id);
    String start = db.first("SELECT started FROM sessions WHERE id=?", id);
    Instant instant = Instant.ofEpochMilli(Long.parseLong(start));
    String base = instant.toString().substring(0, 10) + "_" + id + "_r" + rev;
    File dir = new File(ctx.getCacheDir(), "exports");
    dir.mkdirs();
    File csv = new File(dir, base + ".csv"), md = new File(dir, base + ".md");
    StringBuilder notes = new StringBuilder(), gaps = new StringBuilder();
    try (BufferedWriter w =
            new BufferedWriter(
                new OutputStreamWriter(new FileOutputStream(csv), StandardCharsets.UTF_8));
        Cursor c =
            db.query(
                "SELECT seq,utc,ms,kind,signal,source,value,unit,quality,gap,tag,state,note FROM"
                    + " events WHERE id=? ORDER BY seq",
                id)) {
      w.write(HEADER + "\r\n");
      while (c.moveToNext()) {
        String time = Instant.ofEpochMilli(c.getLong(1)).toString();
        String[] cells = {
          "1",
          id,
          rev,
          c.getString(0),
          time,
          c.getString(2),
          zone,
          c.getString(3),
          c.getString(4),
          c.getString(5),
          c.getString(6),
          c.getString(7),
          c.getString(8),
          c.getString(9),
          c.getString(10),
          c.getString(11),
          c.getString(12)
        };
        for (int k = 0; k < cells.length; k++) {
          if (k > 0) w.write(",");
          w.write(field(cells[k]));
        }
        w.write("\r\n");
        if ("marker".equals(c.getString(3))) {
          long t = c.getLong(2);
          notes
              .append("\n- ")
              .append(time)
              .append(" · ")
              .append(c.getString(10))
              .append(" · ")
              .append(c.getString(11))
              .append(" · ")
              .append("estimated".equals(c.getString(8)) ? "estimated" : "observed")
              .append(". ");
          for (String signal : new String[] {"control_module_voltage", "rpm"}) {
            try (Cursor near =
                db.query(
                    "SELECT value,unit,ms FROM events WHERE id=? AND signal=? AND quality='valid'"
                        + " AND abs(ms-?)<=30000 ORDER BY abs(ms-?),seq LIMIT 1",
                    id,
                    signal,
                    "" + t,
                    "" + t)) {
              if (near.moveToFirst())
                notes
                    .append(signal)
                    .append(" ")
                    .append(near.getString(0))
                    .append(" ")
                    .append(near.getString(1))
                    .append(" (sample offset ")
                    .append(near.getLong(2) - t)
                    .append(" ms). ");
              else notes.append(signal).append(" unavailable within 30 s. ");
            }
          }
          notes
              .append("Disconnect intervals in ±30 s: ")
              .append(
                  db.first(
                      "SELECT count(*) FROM events WHERE id=? AND kind='gap' AND ms>=? AND"
                          + " ms-CAST(gap AS INTEGER)<=?",
                      id,
                      "" + (t - 30000),
                      "" + (t + 30000)))
              .append(". ")
              .append(c.getString(12));
        }
        if ("gap".equals(c.getString(3)))
          gaps.append("\n- ")
              .append(time)
              .append(" · preceding ")
              .append(c.getString(9))
              .append(" ms");
      }
    }
    String report =
        "# OBD Logger · synthetic replay\n\nSession "
            + id
            + " · revision "
            + rev
            + "\n\nStarted "
            + instant.atZone(ZoneId.of("Asia/Kolkata"))
            + " · display zone "
            + zone
            + "\n\n"
            + summary(db, id)
            + "\n\n"
            + "Sources: simulated Mode 01 PID 42 (control-module voltage) and PID 0C (RPM). Rates"
            + " use first-to-last valid time including intervening gaps.\n\n"
            + "## Disconnect intervals\n"
            + (gaps.length() == 0 ? "None recorded." : gaps)
            + "\n\n## CAR talks case note\n"
            + (notes.length() == 0 ? "No markers recorded." : notes)
            + "\n\n"
            + "Evidence is synthetic. No vehicle findings or workshop codes were collected. Next"
            + " check: confirm both signals during an approved parked adapter test.\n";
    java.nio.file.Files.write(md.toPath(), report.getBytes(StandardCharsets.UTF_8));
    ArrayList<Uri> uris = new ArrayList<>();
    for (File f : new File[] {csv, md})
      uris.add(FileProvider.getUriForFile(ctx, "org.obdlogger.pilot.exports", f));
    Intent send =
        new Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("*/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    ClipData clips = ClipData.newRawUri("CSV", uris.get(0));
    clips.addItem(new ClipData.Item(uris.get(1)));
    send.setClipData(clips);
    return Intent.createChooser(send, "Share session files");
  }
}
