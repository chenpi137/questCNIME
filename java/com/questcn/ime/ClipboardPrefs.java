package com.questcn.ime;

import android.content.Context;
import android.content.SharedPreferences;

/** 剪贴板模块的偏好键、默认值与初始化状态。 */
final class ClipboardPrefs {
    static final String PREFS = "questcn_ime";

    static final String KEY_ENABLED = "clipboard_enabled";
    static final String KEY_STORE_COUNT = "clipboard_store_count";
    static final String KEY_INIT_STATE = "clipboard_init_state";
    static final String KEY_DEK_CT = "clipboard_dek_ct";
    static final String KEY_DEK_IV = "clipboard_dek_iv";
    static final String KEY_DEK_VERSION = "clipboard_dek_version";
    static final String KEY_KEK_ALIAS = "clipboard_kek_alias";
    static final String KEY_KEK_VERSION = "clipboard_kek_version";

    static final boolean DEFAULT_ENABLED = false;
    static final int DEFAULT_STORE_COUNT = 500;
    static final int INIT_NONE = 0;
    static final int INIT_KEYS_READY = 1;
    static final int INIT_DB_READY = 2;
    static final int DEFAULT_DEK_VERSION = 1;
    static final int DEFAULT_KEK_VERSION = 1;
    static final String DEFAULT_KEK_ALIAS = "clipboard_kek_v1";

    private ClipboardPrefs() {
    }

    static SharedPreferences get(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isEnabled(Context context) {
        return get(context).getBoolean(KEY_ENABLED, DEFAULT_ENABLED);
    }

    static int storeCount(Context context) {
        int value = get(context).getInt(KEY_STORE_COUNT, DEFAULT_STORE_COUNT);
        return Math.max(1, value);
    }
}
