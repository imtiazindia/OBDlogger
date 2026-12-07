package org.obdlogger.pilot;

import android.content.Context;
import android.database.Cursor;
import android.graphics.*;
import android.view.View;

final class Trace extends View {
  final Journal db;
  String id;
  long from, to;
  final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

  Trace(Context c, Journal db) {
    super(c);
    this.db = db;
    setContentDescription("Separate voltage and RPM timelines. Breaks indicate missing coverage.");
  }

  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    canvas.drawColor(0xffedf3f1);
    if (id == null) return;
    for (int band = 0; band < 2; band++) {
      String name = band == 0 ? "control_module_voltage" : "rpm";
      float h = getHeight() / 2f, base = band * h;
      paint.setColor(0xff425552);
      paint.setTextSize(h * .2f);
      canvas.drawText(
          band == 0 ? "Control module  ·  10–15 V" : "RPM  ·  0–1500", 12, base + h * .24f, paint);
      float px = 0, py = 0;
      long prev = -100000;
      try (Cursor c =
          db.query(
              "SELECT ms,value,quality,kind FROM events WHERE id=? AND ms BETWEEN ? AND ? AND"
                  + " (signal=? OR kind IN ('gap','marker')) ORDER BY ms,seq",
              id,
              "" + from,
              "" + to,
              name)) {
        while (c.moveToNext()) {
          long t = c.getLong(0);
          float x = (float) (t - from) / Math.max(1, to - from) * getWidth();
          if ("marker".equals(c.getString(3))) {
            paint.setColor(0xffbd681f);
            paint.setStrokeWidth(2);
            canvas.drawLine(x, base + h * .28f, x, base + h, paint);
            continue;
          }
          if (!"valid".equals(c.getString(2))) {
            prev = -100000;
            continue;
          }
          double scaled = band == 0 ? (c.getDouble(1) - 10) / 5 : c.getDouble(1) / 1500;
          float y = base + h * (.94f - .62f * (float) Math.max(0, Math.min(1, scaled)));
          paint.setColor(band == 0 ? 0xff126c62 : 0xff345b86);
          paint.setStrokeWidth(3);
          if (t - prev < 1800) canvas.drawLine(px, py, x, y, paint);
          canvas.drawCircle(x, y, 2, paint);
          px = x;
          py = y;
          prev = t;
        }
      }
    }
  }
}
