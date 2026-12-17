package com.prosedesk.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.prosedesk.app.core.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** On-device SQLite store. Every record is a JSON object in one table. No server, no browser storage. */
public final class Repo {
  private static Repo instance;
  private final DatabaseHelper helper;

  private Repo(Context context) {
    helper = new DatabaseHelper(context.getApplicationContext());
  }

  public static synchronized Repo get(Context context) {
    if (instance == null) instance = new Repo(context);
    return instance;
  }

  private static final class DatabaseHelper extends SQLiteOpenHelper {
    DatabaseHelper(Context context) {
      super(context, "prosedesk.db", null, 1);
    }

    @Override public void onCreate(SQLiteDatabase db) {
      db.execSQL("CREATE TABLE records ("
          + "kind TEXT NOT NULL, "
          + "id TEXT NOT NULL, "
          + "case_id TEXT, "
          + "json TEXT NOT NULL, "
          + "updated_at INTEGER NOT NULL, "
          + "PRIMARY KEY(kind, id))");
      db.execSQL("CREATE INDEX idx_records_kind_case ON records(kind, case_id)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
      // Version 1. Future migrations go here.
    }
  }

  public static String newId() {
    return UUID.randomUUID().toString();
  }

  /** Inserts or replaces a record. Adds an id and updatedAt if missing. Returns the stored map. */
  public synchronized Map<String, Object> put(String kind, Map<String, Object> record) {
    Map<String, Object> row = new LinkedHashMap<String, Object>(record);
    String id = Json.str(row, "id");
    if (id.trim().isEmpty()) {
      id = newId();
      row.put("id", id);
    }
    long now = System.currentTimeMillis();
    if (!row.containsKey("createdAt")) row.put("createdAt", Long.valueOf(now));
    row.put("updatedAt", Long.valueOf(now));
    ContentValues cv = new ContentValues();
    cv.put("kind", kind);
    cv.put("id", id);
    String caseId = Json.str(row, "caseId");
    if (caseId.trim().isEmpty()) cv.putNull("case_id");
    else cv.put("case_id", caseId);
    cv.put("json", Json.stringify(row));
    cv.put("updated_at", now);
    helper.getWritableDatabase().insertWithOnConflict("records", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    return row;
  }

  public synchronized Map<String, Object> get(String kind, String id) {
    if (id == null || id.isEmpty()) return null;
    Cursor c = null;
    try {
      c = helper.getReadableDatabase().query("records", new String[] {"json"}, "kind=? AND id=?", new String[] {kind, id}, null, null, null);
      if (c.moveToFirst()) return Json.parseObject(c.getString(0));
    } catch (Exception ignored) {
      // Missing or damaged rows are treated as absent.
    } finally {
      if (c != null) c.close();
    }
    return null;
  }

  public synchronized List<Map<String, Object>> list(String kind) {
    return query("kind=?", new String[] {kind});
  }

  public synchronized List<Map<String, Object>> listByCase(String kind, String caseId) {
    return query("kind=? AND case_id=?", new String[] {kind, caseId == null ? "" : caseId});
  }

  private List<Map<String, Object>> query(String where, String[] args) {
    List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
    Cursor c = null;
    try {
      c = helper.getReadableDatabase().query("records", new String[] {"json"}, where, args, null, null, "updated_at ASC");
      while (c.moveToNext()) {
        try {
          out.add(Json.parseObject(c.getString(0)));
        } catch (Exception ignored) {
          // Skip a damaged row.
        }
      }
    } finally {
      if (c != null) c.close();
    }
    return out;
  }

  public synchronized void delete(String kind, String id) {
    helper.getWritableDatabase().delete("records", "kind=? AND id=?", new String[] {kind, id});
  }

  public synchronized void deleteByCase(String caseId) {
    helper.getWritableDatabase().delete("records", "case_id=?", new String[] {caseId});
  }

  public synchronized void deleteCase(String caseId) {
    deleteByCase(caseId);
    delete("case", caseId);
  }

  public synchronized void clearAll() {
    helper.getWritableDatabase().delete("records", null, null);
  }
}
