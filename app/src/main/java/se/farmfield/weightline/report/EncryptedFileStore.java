package se.farmfield.weightline.report;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** AES/GCM files for saved reports. The key never leaves Android Keystore. */
final class EncryptedFileStore {
    private static final String ALIAS = "weightline_report_files_v1";
    private static final int TAG_BITS = 128;

    private EncryptedFileStore() {}

    private static SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (!store.containsAlias(ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
            generator.generateKey();
        }
        return (SecretKey) store.getKey(ALIAS, null);
    }

    static synchronized void write(File file, String value) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key());
        byte[] iv = cipher.getIV();
        byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        File parent = file.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) throw new java.io.IOException("Could not create report directory");
        File temp = new File(file.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(iv.length);
            out.write(iv);
            out.write(encrypted);
            out.getFD().sync();
        }
        if (!temp.renameTo(file)) {
            if (!file.delete() || !temp.renameTo(file)) throw new java.io.IOException("Could not replace report file");
        }
    }

    static synchronized String read(File file) throws Exception {
        byte[] bytes;
        try (FileInputStream in = new FileInputStream(file)) {
            bytes = in.readAllBytes();
        }
        if (bytes.length < 2) throw new java.io.IOException("Report file is empty");
        int ivLength = bytes[0] & 0xFF;
        if (ivLength < 12 || ivLength > 32 || bytes.length <= 1 + ivLength) throw new java.io.IOException("Report file is invalid");
        byte[] iv = new byte[ivLength];
        System.arraycopy(bytes, 1, iv, 0, ivLength);
        byte[] encrypted = new byte[bytes.length - 1 - ivLength];
        System.arraycopy(bytes, 1 + ivLength, encrypted, 0, encrypted.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(TAG_BITS, iv));
        return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
    }
}
