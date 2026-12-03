package com.questcn.ime;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;

import java.security.KeyStore;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * KEK + DEK 信封加密。
 *
 * KEK 只存在 Android Keystore；DEK 由 SecureRandom 生成，用 KEK 的
 * AES-256-GCM 包装后存进 SharedPreferences（密文 + 12 字节 IV + 版本）。
 * DEK 明文只在内存中短暂存在，不写文件、不进日志。
 */
final class ClipboardKeyManager {
    private static final String TAG = "QuestIME";
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;
    private static final int IV_BYTES = 12;
    private static final int DEK_BYTES = 32;

    static final class WrappedDek {
        final byte[] ciphertext;
        final byte[] iv;

        WrappedDek(byte[] ciphertext, byte[] iv) {
            this.ciphertext = ciphertext;
            this.iv = iv;
        }
    }

    private final Context context;

    ClipboardKeyManager(Context context) {
        this.context = context.getApplicationContext();
    }

    private KeyStore keyStore() throws Exception {
        KeyStore ks = KeyStore.getInstance(KEYSTORE);
        ks.load(null);
        return ks;
    }

    private String currentAlias() {
        return ClipboardPrefs.get(context).getString(
                ClipboardPrefs.KEY_KEK_ALIAS, ClipboardPrefs.DEFAULT_KEK_ALIAS);
    }

    private int currentKekVersion() {
        return ClipboardPrefs.get(context).getInt(
                ClipboardPrefs.KEY_KEK_VERSION, ClipboardPrefs.DEFAULT_KEK_VERSION);
    }

    boolean hasKek() {
        try {
            return keyStore().containsAlias(currentAlias());
        } catch (Throwable t) {
            Log.e(TAG, "keystore read failed", t);
            return false;
        }
    }

    private SecretKey createKek(String alias) throws Exception {
        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, KEYSTORE);
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build();
        generator.init(spec);
        return generator.generateKey();
    }

    /** 解密/轮换使用；KEK 不存在时返回 null，绝不隐式生成。 */
    SecretKey getKek() throws Exception {
        KeyStore ks = keyStore();
        String alias = currentAlias();
        if (!ks.containsAlias(alias)) {
            return null;
        }
        return (SecretKey) ks.getKey(alias, null);
    }

    /** 仅首次初始化使用；KEK 已存在时绝不重新生成。 */
    SecretKey getOrCreateKek() throws Exception {
        SecretKey existing = getKek();
        if (existing != null) {
            return existing;
        }
        return createKek(currentAlias());
    }

    byte[] generateDek() {
        byte[] dek = new byte[DEK_BYTES];
        new SecureRandom().nextBytes(dek);
        return dek;
    }

    WrappedDek wrapDek(byte[] dek) throws Exception {
        SecretKey kek = getOrCreateKek();
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.ENCRYPT_MODE, kek);
        byte[] iv = cipher.getIV();
        if (iv == null || iv.length != IV_BYTES) {
            throw new IllegalStateException("unexpected GCM IV length");
        }
        return new WrappedDek(cipher.doFinal(dek), iv);
    }

    private byte[] unwrapDek(SecretKey kek, byte[] ciphertext, byte[] iv) throws Exception {
        if (iv == null || iv.length != IV_BYTES) {
            throw new IllegalStateException("unexpected GCM IV length");
        }
        Cipher cipher = Cipher.getInstance(TRANSFORMATION);
        cipher.init(Cipher.DECRYPT_MODE, kek, new GCMParameterSpec(GCM_TAG_BITS, iv));
        // GCM 校验失败会在这里抛 AEADBadTagException。
        return cipher.doFinal(ciphertext);
    }

    byte[] loadDek() throws Exception {
        SharedPreferences prefs = ClipboardPrefs.get(context);
        String ctB64 = prefs.getString(ClipboardPrefs.KEY_DEK_CT, null);
        String ivB64 = prefs.getString(ClipboardPrefs.KEY_DEK_IV, null);
        if (ctB64 == null || ivB64 == null) {
            return null;
        }
        byte[] ciphertext = Base64.decode(ctB64, Base64.NO_WRAP);
        byte[] iv = Base64.decode(ivB64, Base64.NO_WRAP);
        SecretKey kek = getKek();
        if (kek == null) {
            throw new IllegalStateException("KEK missing");
        }
        byte[] dek = unwrapDek(kek, ciphertext, iv);
        if (dek == null || dek.length != DEK_BYTES) {
            throw new IllegalStateException("bad DEK length");
        }
        return dek;
    }

    /** 保存包装后的 DEK；使用 commit 确保初始化状态落盘。 */
    boolean saveWrappedDek(WrappedDek wrapped, int version) {
        return ClipboardPrefs.get(context).edit()
                .putString(ClipboardPrefs.KEY_DEK_CT,
                        Base64.encodeToString(wrapped.ciphertext, Base64.NO_WRAP))
                .putString(ClipboardPrefs.KEY_DEK_IV,
                        Base64.encodeToString(wrapped.iv, Base64.NO_WRAP))
                .putInt(ClipboardPrefs.KEY_DEK_VERSION, version)
                .commit();
    }

    /**
     * KEK 轮换：同一 DEK 换新 KEK 重新包装，验证后删除旧 alias。
     * 不重新加密数据库。
     */
    boolean rotateKek() {
        try {
            byte[] dek = loadDek();
            if (dek == null) {
                return false;
            }
            int oldVersion = currentKekVersion();
            String oldAlias = currentAlias();
            String newAlias = "clipboard_kek_v" + (oldVersion + 1);
            SecretKey newKek = createKek(newAlias);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, newKek);
            byte[] iv = cipher.getIV();
            if (iv == null || iv.length != IV_BYTES) {
                return false;
            }
            byte[] ct = cipher.doFinal(dek);
            // 先用新 KEK 解一遍，确认包装数据可用再落盘。
            byte[] check = unwrapDek(newKek, ct, iv);
            if (check == null || check.length != DEK_BYTES) {
                return false;
            }
            boolean saved = ClipboardPrefs.get(context).edit()
                    .putString(ClipboardPrefs.KEY_KEK_ALIAS, newAlias)
                    .putInt(ClipboardPrefs.KEY_KEK_VERSION, oldVersion + 1)
                    .putString(ClipboardPrefs.KEY_DEK_CT,
                            Base64.encodeToString(ct, Base64.NO_WRAP))
                    .putString(ClipboardPrefs.KEY_DEK_IV,
                            Base64.encodeToString(iv, Base64.NO_WRAP))
                    .commit();
            if (!saved) {
                return false;
            }
            try {
                keyStore().deleteEntry(oldAlias);
            } catch (Throwable t) {
                Log.w(TAG, "delete old KEK failed", t);
            }
            Log.i(TAG, "clipboard KEK rotated to " + newAlias);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "clipboard KEK rotation failed", t);
            return false;
        }
    }
}
