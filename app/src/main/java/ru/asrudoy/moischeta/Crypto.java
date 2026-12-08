package ru.asrudoy.moischeta;

import android.annotation.TargetApi;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.Charset;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Шифрование паролей ключом из Android Keystore (Android 6+). Ключ не покидает устройство,
 * поэтому пароли нельзя прочитать, скопировав файл настроек. На Android 5 — только кодирование.
 */
final class Crypto {

    private static final String ALIAS = "moischeta_passwords";
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private Crypto() {
    }

    static String encrypt(String plain) {
        if (plain == null || plain.isEmpty()) return "";
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                return M.encrypt(plain);
            } catch (Exception ignored) {
                // запасной вариант ниже
            }
        }
        return "p1:" + Base64.encodeToString(plain.getBytes(UTF8), Base64.NO_WRAP);
    }

    static String decrypt(String stored) {
        if (stored == null || stored.isEmpty()) return "";
        try {
            if (stored.startsWith("p1:")) return new String(Base64.decode(stored.substring(3), Base64.NO_WRAP), UTF8);
            if (stored.startsWith("k1:") && Build.VERSION.SDK_INT >= 23) return M.decrypt(stored);
        } catch (Exception ignored) {
        }
        return "";
    }

    @TargetApi(23)
    private static final class M {
        static SecretKey key() throws Exception {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias(ALIAS)) return ((KeyStore.SecretKeyEntry) ks.getEntry(ALIAS, null)).getSecretKey();
            KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            kg.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build());
            return kg.generateKey();
        }

        static String encrypt(String plain) throws Exception {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, key());
            byte[] ct = c.doFinal(plain.getBytes(UTF8));
            return "k1:" + Base64.encodeToString(c.getIV(), Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP);
        }

        static String decrypt(String stored) throws Exception {
            String[] p = stored.split(":");
            byte[] iv = Base64.decode(p[1], Base64.NO_WRAP);
            byte[] ct = Base64.decode(p[2], Base64.NO_WRAP);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            return new String(c.doFinal(ct), UTF8);
        }
    }
}
