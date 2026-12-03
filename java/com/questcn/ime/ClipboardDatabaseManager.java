package com.questcn.ime;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.util.Log;

import net.zetetic.database.DatabaseErrorHandler;
import net.zetetic.database.sqlcipher.SQLiteDatabase;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * SQLCipher 剪贴板数据库：整库加密、事务去重、按上限裁剪。
 * 连接由单例持有，避免每次面板/复制重新解锁。
 */
final class ClipboardDatabaseManager {
    private static final String TAG = "QuestIME";
    static final String DB_NAME = "clipboard.db";
    private static final String TABLE = "clipboard_entries";
    private static final String SQL_CREATE = "CREATE TABLE IF NOT EXISTS " + TABLE + " ("
            + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
            + "content TEXT NOT NULL,"
            + "content_hash BLOB NOT NULL,"
            + "created_at INTEGER NOT NULL,"
            + "is_favorite INTEGER NOT NULL DEFAULT 0)";
    private static final String SQL_INDEX =
            "CREATE INDEX IF NOT EXISTS idx_clipboard_hash ON " + TABLE + "(content_hash)";

    private static ClipboardDatabaseManager instance;
    private static boolean nativeLoaded;

    private SQLiteDatabase database;

    private ClipboardDatabaseManager() {
    }

    static synchronized ClipboardDatabaseManager get() {
        if (instance == null) {
            instance = new ClipboardDatabaseManager();
        }
        return instance;
    }

    synchronized boolean isOpen() {
        return database != null && database.isOpen();
    }

    synchronized boolean open(Context context, byte[] dek) {
        if (isOpen()) {
            return true;
        }
        if (dek == null || dek.length != 32) {
            Log.e(TAG, "clipboard db refused: bad DEK");
            return false;
        }
        try {
            if (!nativeLoaded) {
                System.loadLibrary("sqlcipher");
                nativeLoaded = true;
            }
        } catch (Throwable t) {
            Log.e(TAG, "load sqlcipher failed", t);
            return false;
        }
        File file = context.getDatabasePath(DB_NAME);
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            Log.e(TAG, "clipboard db dir create failed");
            return false;
        }
        try {
            database = SQLiteDatabase.openOrCreateDatabase(file, dek, null,
                    new DatabaseErrorHandler() {
                        @Override
                        public void onCorruption(SQLiteDatabase db,
                                                 android.database.sqlite.SQLiteException e) {
                            // 绝不自动删除或重建数据库。
                            Log.e(TAG, "clipboard db corruption", e);
                        }
                    });
            database.execSQL(SQL_CREATE);
            database.execSQL(SQL_INDEX);
            Cursor check = database.rawQuery("SELECT count(*) FROM " + TABLE, null);
            check.moveToFirst();
            check.close();
            Log.i(TAG, "clipboard db opened");
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "clipboard db open failed", t);
            close();
            return false;
        }
    }

    synchronized void close() {
        if (database != null) {
            try {
                database.close();
            } catch (Throwable t) {
                Log.w(TAG, "clipboard db close failed", t);
            }
            database = null;
        }
    }

    /** 事务内去重后插入；超过 maxCount 时删除最旧记录。 */
    synchronized boolean insertIfNew(String content, int maxCount) {
        if (!isOpen() || content == null || content.isEmpty()) {
            return false;
        }
        byte[] hash = sha256(content);
        boolean inserted = false;
        database.beginTransaction();
        try {
            boolean exists = false;
            Cursor cursor = database.rawQuery(
                    "SELECT content FROM " + TABLE
                            + " WHERE content_hash = ? ORDER BY id DESC",
                    new Object[]{hash});
            try {
                while (cursor.moveToNext()) {
                    if (content.equals(cursor.getString(0))) {
                        exists = true;
                        break;
                    }
                }
            } finally {
                cursor.close();
            }
            if (!exists) {
                ContentValues values = new ContentValues();
                values.put("content", content);
                values.put("content_hash", hash);
                values.put("created_at", System.currentTimeMillis());
                values.put("is_favorite", 0);
                database.insertOrThrow(TABLE, null, values);
                trimLocked(maxCount);
                inserted = true;
            }
            database.setTransactionSuccessful();
        } catch (Throwable t) {
            Log.e(TAG, "clipboard insert failed", t);
        } finally {
            try {
                database.endTransaction();
            } catch (Throwable ignored) {
            }
        }
        return inserted;
    }

    /** 设置最大条目后调用：立即删除超出的旧记录。 */
    synchronized void trimTo(int maxCount) {
        if (!isOpen()) {
            return;
        }
        database.beginTransaction();
        try {
            trimLocked(maxCount);
            database.setTransactionSuccessful();
        } catch (Throwable t) {
            Log.e(TAG, "clipboard trim failed", t);
        } finally {
            try {
                database.endTransaction();
            } catch (Throwable ignored) {
            }
        }
    }

    private void trimLocked(int maxCount) {
        if (maxCount <= 0) {
            return;
        }
        int count = countLocked();
        int excess = count - maxCount;
        if (excess <= 0) {
            return;
        }
        int deleted = database.delete(TABLE,
                "id IN (SELECT id FROM " + TABLE
                        + " WHERE is_favorite = 0 ORDER BY created_at ASC LIMIT " + excess + ")",
                null);
        int remaining = excess - deleted;
        if (remaining > 0) {
            database.delete(TABLE,
                    "id IN (SELECT id FROM " + TABLE
                            + " WHERE is_favorite = 1 ORDER BY created_at ASC LIMIT "
                            + remaining + ")",
                    null);
        }
        Log.d(TAG, "clipboard trim count=" + count + " max=" + maxCount);
    }

    synchronized int count() {
        if (!isOpen()) {
            return 0;
        }
        try {
            return countLocked();
        } catch (Throwable t) {
            Log.e(TAG, "clipboard count failed", t);
            return 0;
        }
    }

    private int countLocked() {
        Cursor cursor = database.rawQuery("SELECT count(*) FROM " + TABLE, null);
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }

    synchronized List<ClipboardEntry> list(int limit) {
        return list(limit, 0);
    }

    synchronized List<ClipboardEntry> list(int limit, int offset) {
        List<ClipboardEntry> entries = new ArrayList<>();
        if (!isOpen() || limit <= 0) {
            return entries;
        }
        int safeOffset = Math.max(0, offset);
        try {
            Cursor cursor = database.rawQuery(
                    "SELECT id, content, created_at, is_favorite FROM " + TABLE
                            + " ORDER BY created_at DESC LIMIT ? OFFSET ?",
                    new String[]{String.valueOf(limit), String.valueOf(safeOffset)});
            try {
                while (cursor.moveToNext()) {
                    entries.add(new ClipboardEntry(
                            cursor.getLong(0), cursor.getString(1),
                            cursor.getLong(2), cursor.getInt(3) != 0));
                }
            } finally {
                cursor.close();
            }
        } catch (Throwable t) {
            Log.e(TAG, "clipboard list failed", t);
        }
        return entries;
    }

    /**
     * DEK 轮换：SQLCipher 重新加密整库。
     * 调用方负责在成功后再更新包装后的 DEK 元数据。
     */
    synchronized boolean rekey(byte[] newDek) {
        if (!isOpen() || newDek == null || newDek.length != 32) {
            return false;
        }
        try {
            database.execSQL("PRAGMA rekey = \"x'" + hex(newDek) + "'\"");
            Cursor check = database.rawQuery("SELECT count(*) FROM " + TABLE, null);
            check.moveToFirst();
            check.close();
            Log.i(TAG, "clipboard db rekey ok");
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "clipboard db rekey failed", t);
            return false;
        }
    }

    private static byte[] sha256(String content) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
