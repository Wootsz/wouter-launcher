package nl.wouterbrozius.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Keeps the keys for Claude and the notes encrypted, with a key that can't leave this phone. */
final class Secret {
    static final String CLAUDE = "claude", NOTES = "notes";
    private static final Map<String, String> known = new HashMap<>(); // decrypting takes a moment

    private static SharedPreferences store(Context c) { return c.getSharedPreferences("secrets", Context.MODE_PRIVATE); }

    static boolean has(Context c, String name) { return store(c).contains(name); }

    static synchronized String get(Context c, String name) {
        if (known.containsKey(name)) return known.get(name);
        String saved = store(c).getString(name, null), value = null;
        if (saved != null) {
            try {
                byte[] all = Base64.decode(saved, Base64.NO_WRAP);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, all, 0, 12));
                value = new String(cipher.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
            } catch (GeneralSecurityException | java.io.IOException | RuntimeException e) {
                store(c).edit().remove(name).apply(); // unreadable; it has to be entered again
            }
        }
        known.put(name, value);
        return value;
    }

    /** False if this phone can't keep it. Null removes it. */
    static synchronized boolean set(Context c, String name, String value) {
        known.remove(name);
        if (value == null) {
            store(c).edit().remove(name).commit();
            return true;
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = cipher.getIV(), text = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            byte[] all = Arrays.copyOf(iv, iv.length + text.length);
            System.arraycopy(text, 0, all, iv.length, text.length);
            return store(c).edit().putString(name, Base64.encodeToString(all, Base64.NO_WRAP)).commit();
        } catch (GeneralSecurityException | java.io.IOException | RuntimeException e) {
            return false;
        }
    }

    private static SecretKey key() throws GeneralSecurityException, java.io.IOException {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        SecretKey found = (SecretKey) keys.getKey("launcher", null);
        if (found != null) return found;
        KeyGenerator maker = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        maker.init(new KeyGenParameterSpec.Builder("launcher", KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return maker.generateKey();
    }

    private Secret() {}
}
