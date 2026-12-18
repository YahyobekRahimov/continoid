import java.io.File;
import java.io.FileInputStream;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.UnrecoverableKeyException;
import java.security.cert.Certificate;
import java.util.HexFormat;
import java.util.Properties;

// Runs in Java source-file mode before Gradle. Only the password source is
// written to stdout, so GitHub Actions never publishes a password as an output.
class AndroidSigningCheck {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            throw new IllegalArgumentException("Expected the Android release keystore path.");
        }
        String storePassword = System.getenv("CONTINOID_ANDROID_STORE_PASSWORD");
        String alias = System.getenv("CONTINOID_ANDROID_KEY_ALIAS");
        String keyPassword = System.getenv("CONTINOID_ANDROID_KEY_PASSWORD");
        if (storePassword == null || storePassword.isBlank() || alias == null || alias.isBlank()) {
            throw new IllegalArgumentException("Android store password and key alias secrets are required.");
        }

        KeyStore store = KeyStore.getInstance(new File(args[0]), storePassword.toCharArray());
        Certificate certificate = store.getCertificate(alias);
        if (!store.isKeyEntry(alias) || certificate == null) {
            throw new IllegalStateException("ANDROID_KEY_ALIAS does not identify a private key in the release keystore.");
        }
        Properties edition = new Properties();
        try (FileInputStream input = new FileInputStream("continoid-edition.properties")) {
            edition.load(input);
        }
        String expected = edition.getProperty("ANDROID_CERT_SHA256", "").replace(":", "");
        String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded()));
        if (!actual.equalsIgnoreCase(expected)) {
            throw new IllegalStateException("The Android keystore certificate does not match ANDROID_CERT_SHA256.");
        }

        if (keyPassword != null && !keyPassword.isBlank() && unlocksKey(store, alias, keyPassword)) {
            System.out.println("key_password_source=key");
        } else if (unlocksKey(store, alias, storePassword)) {
            // keytool's default PKCS12 format normally uses the same password
            // for the keystore and its private key.
            System.err.println("Using the Android store password to unlock the release signing key.");
            System.out.println("key_password_source=store");
        } else {
            throw new IllegalStateException("Neither configured Android password unlocks the release private key. Correct ANDROID_KEY_PASSWORD.");
        }
    }

    private static boolean unlocksKey(KeyStore store, String alias, String password) throws Exception {
        try {
            return store.getKey(alias, password.toCharArray()) instanceof PrivateKey;
        } catch (UnrecoverableKeyException e) {
            return false;
        }
    }
}
