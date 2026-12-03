package com.questcn.ime;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.util.Log;

/** 剪贴板监听：只收纯文本、跳过敏感内容，写入 Repository。 */
final class ClipboardMonitor {
    private static final String TAG = "QuestIME";

    private final ClipboardRepository repository;
    private final ClipboardManager clipboardManager;
    private final ClipboardManager.OnPrimaryClipChangedListener listener;
    private boolean started;

    ClipboardMonitor(Context context, ClipboardRepository repository) {
        this.repository = repository;
        this.clipboardManager = (ClipboardManager)
                context.getSystemService(Context.CLIPBOARD_SERVICE);
        this.listener = new ClipboardManager.OnPrimaryClipChangedListener() {
            @Override
            public void onPrimaryClipChanged() {
                onClipChanged();
            }
        };
    }

    void start() {
        if (started || clipboardManager == null) {
            return;
        }
        try {
            clipboardManager.addPrimaryClipChangedListener(listener);
            started = true;
            Log.i(TAG, "clipboard monitor started");
        } catch (Throwable t) {
            Log.e(TAG, "clipboard monitor start failed", t);
        }
    }

    void stop() {
        if (!started || clipboardManager == null) {
            return;
        }
        try {
            clipboardManager.removePrimaryClipChangedListener(listener);
        } catch (Throwable t) {
            Log.w(TAG, "clipboard monitor stop failed", t);
        }
        started = false;
        Log.i(TAG, "clipboard monitor stopped");
    }

    private void onClipChanged() {
        if (!repository.isEnabled()) {
            return;
        }
        try {
            ClipData clip = clipboardManager.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) {
                return;
            }
            ClipDescription description = clip.getDescription();
            if (description != null && description.getExtras() != null
                    && description.getExtras().getBoolean(
                    ClipDescription.EXTRA_IS_SENSITIVE, false)) {
                Log.d(TAG, "clipboard skip sensitive clip");
                return;
            }
            for (int i = 0; i < clip.getItemCount(); i++) {
                CharSequence text = clip.getItemAt(i).getText();
                if (text == null) {
                    continue;
                }
                String value = text.toString();
                if (value.isEmpty()) {
                    continue;
                }
                boolean added = repository.addText(value);
                Log.d(TAG, "clipboard clip len=" + value.length() + " added=" + added);
                if (added) {
                    return;
                }
            }
        } catch (Throwable t) {
            // Android 10+ 的后台剪贴板限制可能抛 SecurityException。
            Log.w(TAG, "clipboard read failed", t);
        }
    }
}
