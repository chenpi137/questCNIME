package com.questcn.ime;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.File;
import java.util.Collections;
import java.util.List;

/**
 * 剪贴板模块的统一入口：开关、初始化状态机、数据库解锁与复用。
 *
 * 密钥/数据库异常一律拒绝访问；不自动生成新 DEK、不创建空库、不回退明文。
 */
final class ClipboardRepository {
    interface Listener {
        void onClipboardChanged();
    }

    private static final String TAG = "QuestIME";
    private static ClipboardRepository instance;

    private final Context context;
    private final ClipboardKeyManager keys;
    private final ClipboardDatabaseManager database = ClipboardDatabaseManager.get();
    private Listener listener;
    private boolean ready;
    private String error = "";

    private ClipboardRepository(Context context) {
        this.context = context.getApplicationContext();
        this.keys = new ClipboardKeyManager(this.context);
    }

    static synchronized ClipboardRepository get(Context context) {
        if (instance == null) {
            instance = new ClipboardRepository(context);
        }
        return instance;
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    boolean isEnabled() {
        return ClipboardPrefs.isEnabled(context);
    }

    boolean isReady() {
        return ready && database.isOpen();
    }

    String getError() {
        return error;
    }

    int maxCount() {
        return ClipboardPrefs.storeCount(context);
    }

    /** 开关切换后调用：开启尝试解锁，关闭释放连接但保留密钥和数据库。 */
    synchronized void onEnabledChanged() {
        if (!isEnabled()) {
            close();
            notifyChanged();
            return;
        }
        ensureReady();
        notifyChanged();
    }

    /** 按需解锁；成功后连接保持，后续复制/面板都复用它。 */
    synchronized boolean ensureReady() {
        if (!isEnabled()) {
            return false;
        }
        if (ready && database.isOpen()) {
            return true;
        }
        SharedPreferences prefs = ClipboardPrefs.get(context);
        int initState = prefs.getInt(ClipboardPrefs.KEY_INIT_STATE, ClipboardPrefs.INIT_NONE);
        String dekCt = prefs.getString(ClipboardPrefs.KEY_DEK_CT, null);
        String dekIv = prefs.getString(ClipboardPrefs.KEY_DEK_IV, null);
        boolean hasWrappedDek = dekCt != null && dekIv != null;
        File dbFile = context.getDatabasePath(ClipboardDatabaseManager.DB_NAME);
        boolean dbExists = dbFile.exists();

        if (hasWrappedDek) {
            if (!keys.hasKek()) {
                return fail("KEK missing but DEK metadata exists");
            }
            if (!dbExists && initState == ClipboardPrefs.INIT_DB_READY) {
                return fail("database missing after initialization");
            }
            byte[] dek;
            try {
                dek = keys.loadDek();
            } catch (Throwable t) {
                return fail("DEK unwrap failed: " + t.getClass().getSimpleName());
            }
            if (dek == null || dek.length != 32) {
                return fail("DEK missing or bad length");
            }
            if (!database.open(context, dek)) {
                return fail("SQLCipher open failed");
            }
            ready = true;
            error = "";
            if (initState != ClipboardPrefs.INIT_DB_READY) {
                prefs.edit().putInt(ClipboardPrefs.KEY_INIT_STATE,
                        ClipboardPrefs.INIT_DB_READY).commit();
            }
            Log.i(TAG, "clipboard unlocked");
            return true;
        }

        // 没有包装 DEK：只有“全新初始化”才允许生成密钥。
        if (dbExists) {
            return fail("database exists but DEK metadata is missing");
        }
        if (initState != ClipboardPrefs.INIT_NONE) {
            return fail("init state inconsistent (state=" + initState + ")");
        }
        try {
            keys.getOrCreateKek();
            byte[] dek = keys.generateDek();
            ClipboardKeyManager.WrappedDek wrapped = keys.wrapDek(dek);
            if (!keys.saveWrappedDek(wrapped, ClipboardPrefs.DEFAULT_DEK_VERSION)) {
                return fail("failed to persist wrapped DEK");
            }
            prefs.edit().putInt(ClipboardPrefs.KEY_INIT_STATE,
                    ClipboardPrefs.INIT_KEYS_READY).commit();
            if (!database.open(context, dek)) {
                return fail("SQLCipher create failed");
            }
            prefs.edit().putInt(ClipboardPrefs.KEY_INIT_STATE,
                    ClipboardPrefs.INIT_DB_READY).commit();
            ready = true;
            error = "";
            Log.i(TAG, "clipboard initialized");
            return true;
        } catch (Throwable t) {
            return fail("clipboard init failed: " + t.getClass().getSimpleName());
        }
    }

    private boolean fail(String reason) {
        error = reason;
        ready = false;
        database.close();
        Log.e(TAG, "clipboard locked: " + reason);
        return false;
    }

    synchronized void close() {
        database.close();
        ready = false;
    }

    /** 返回是否真的新增了一条（重复内容不会触发监听）。 */
    boolean addText(String content) {
        if (!isEnabled() || content == null || content.isEmpty()) {
            return false;
        }
        if (!ensureReady()) {
            return false;
        }
        boolean inserted = database.insertIfNew(content, maxCount());
        if (inserted) {
            notifyChanged();
        }
        return inserted;
    }

    List<ClipboardEntry> list() {
        return list(maxCount());
    }

    List<ClipboardEntry> list(int limit) {
        return list(limit, 0);
    }

    List<ClipboardEntry> list(int limit, int offset) {
        if (!isReady()) {
            return Collections.emptyList();
        }
        return database.list(Math.min(limit, maxCount()), offset);
    }

    int count() {
        if (!isReady()) {
            return 0;
        }
        return database.count();
    }

    void trimNow() {
        if (!isReady()) {
            return;
        }
        database.trimTo(maxCount());
        notifyChanged();
    }

    private void notifyChanged() {
        if (listener != null) {
            listener.onClipboardChanged();
        }
    }
}
