import java.io.OutputStream;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

// AAB signatures use JAR signing, not apksigner's APK signature schemes.
class VerifyPlayBundleSigner {
    private static final Pattern SIGNATURE_FILE = Pattern.compile(
        "META-INF/(MANIFEST\\.MF|[^/]+\\.(SF|RSA|DSA|EC)|SIG-[^/]+)", Pattern.CASE_INSENSITIVE);

    public static void main(String[] args) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        int checked = 0;
        try (var jar = new JarFile(Path.of(args[0]).toFile(), true)) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                if (entry.isDirectory() || SIGNATURE_FILE.matcher(entry.getName()).matches()) {
                    continue;
                }
                // Read to EOF before inspecting signers.
                try (var stream = jar.getInputStream(entry)) {
                    stream.transferTo(OutputStream.nullOutputStream());
                }
                var signers = entry.getCodeSigners();
                if (signers == null || signers.length != 1) {
                    throw new SecurityException(entry.getName() + ": expected exactly one signature");
                }
                var certificate = (X509Certificate) signers[0].getSignerCertPath().getCertificates().getFirst();
                certificate.checkValidity();
                var fingerprint = HexFormat.of().formatHex(digest.digest(certificate.getEncoded()));
                if (!fingerprint.equals(args[1])) {
                    throw new SecurityException(entry.getName() + ": unexpected signer SHA-256 " + fingerprint);
                }
                checked++;
            }
        }
        if (checked == 0) {
            throw new SecurityException("Bundle contains no signed payload");
        }
        System.out.printf("Verified Play upload signer SHA-256 %s on %d entries%n", args[1], checked);
    }
}
