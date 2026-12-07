package org.obdlogger.pilot;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.os.SystemClock;
import java.io.File;
import java.time.*;
import java.util.*;

final class Journal extends SQLiteOpenHelper {
  final Context context;

  Journal(Context c) {
    super(c, "journal.db", null, 1);
    context = c.getApplicationContext();
  }

  public void onCreate(SQLiteDatabase db) {
    db.execSQL(
        "CREATE TABLE sessions(id TEXT PRIMARY KEY, started INTEGER, origin INTEGER, zone TEXT,"
            + " active INTEGER)");
    db.execSQL("CREATE UNIQUE INDEX one_active ON sessions(active) WHERE active=1");
    db.execSQL(
        "CREATE TABLE events(seq INTEGER PRIMARY KEY, id TEXT, utc INTEGER, ms INTEGER, kind TEXT,"
            + " signal TEXT, source TEXT, value TEXT, unit TEXT, quality TEXT, gap TEXT, tag TEXT,"
            + " state TEXT, note TEXT)");
    db.execSQL("CREATE INDEX timeline ON events(id,ms)");
  }

  public void onUpgrade(SQLiteDatabase db, int from, int to) {
    throw new IllegalStateException("Unknown schema");
  }

  Cursor query(String sql, String... args) {
    return getReadableDatabase().rawQuery(sql, args);
  }

  String first(String sql, String... args) {
    try (Cursor c = query(sql, args)) {
      return c.moveToFirst() ? c.getString(0) : null;
    }
  }

  String active() {
    return first("SELECT id FROM sessions WHERE active=1");
  }

  long elapsed(String id) {
    return SystemClock.elapsedRealtime()
        - Long.parseLong(first("SELECT origin FROM sessions WHERE id=?", id));
  }

  String start() {
    String id = UUID.randomUUID().toString();
    SQLiteDatabase db = getWritableDatabase();
    db.beginTransaction();
    try {
      db.execSQL(
          "INSERT INTO sessions VALUES(?,?,?,?,1)",
          new Object[] {
            id,
            System.currentTimeMillis(),
            SystemClock.elapsedRealtime(),
            ZoneId.systemDefault().getId()
          });
      event(
          id, 0, "session_start", "", "", "", "", "not_applicable", "", "", "", "Synthetic replay");
      db.setTransactionSuccessful();
    } finally {
      db.endTransaction();
    }
    return id;
  }

  void event(
      String id,
      long ms,
      String kind,
      String signal,
      String source,
      String value,
      String unit,
      String quality,
      String gap,
      String tag,
      String state,
      String note) {
    long utc = System.currentTimeMillis() - (elapsed(id) - ms);
    getWritableDatabase()
        .execSQL(
            "INSERT INTO events(id,utc,ms,kind,signal,source,value,unit,quality,gap,tag,state,note)"
                + " VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",
            new Object[] {
              id, utc, ms, kind, signal, source, value, unit, quality, gap, tag, state, note
            });
  }

  void stop(String id, boolean interrupted) {
    if (id == null) return;
    SQLiteDatabase db = getWritableDatabase();
    db.beginTransaction();
    try {
      if (interrupted) {
        db.execSQL(
            "INSERT INTO events(id,utc,ms,kind,quality,note) SELECT"
                + " id,utc,ms,'session_end','not_applicable','Interrupted; last confirmed"
                + " observation time' FROM events WHERE id=? ORDER BY ms DESC,seq DESC LIMIT 1",
            new Object[] {id});
      } else
        event(
            id,
            elapsed(id),
            "session_end",
            "",
            "",
            "",
            "",
            "not_applicable",
            "",
            "",
            "",
            "Stopped by owner");
      db.execSQL("UPDATE sessions SET active=0 WHERE id=?", new Object[] {id});
      db.setTransactionSuccessful();
    } finally {
      db.endTransaction();
    }
  }

  void delete(String id) {
    SQLiteDatabase db = getWritableDatabase();
    db.beginTransaction();
    try {
      db.delete("events", "id=?", new String[] {id});
      db.delete("sessions", "id=?", new String[] {id});
      db.setTransactionSuccessful();
    } finally {
      db.endTransaction();
    }
    File[] files = new File(context.getCacheDir(), "exports").listFiles();
    if (files != null) for (File f : files) if (f.getName().contains(id)) f.delete();
  }

  void prune() {
    try (Cursor c =
        query(
            "SELECT id FROM sessions WHERE active=0 AND started<?",
            "" + (System.currentTimeMillis() - 30L * 86400000))) {
      while (c.moveToNext()) delete(c.getString(0));
    }
  }
}
