import com.android.apksig.*;
import java.io.*; import java.security.*; import java.security.cert.X509Certificate; import java.util.*;
public class Sign { public static void main(String[] a) throws Exception {
  KeyStore k = KeyStore.getInstance("PKCS12"); try (InputStream i = new FileInputStream(a[2])) { k.load(i, "q10apps".toCharArray()); }
  ApkSigner.SignerConfig c = new ApkSigner.SignerConfig.Builder("Q10", (PrivateKey) k.getKey("q10", "q10apps".toCharArray()), Collections.singletonList((X509Certificate) k.getCertificate("q10"))).build();
  new ApkSigner.Builder(Collections.singletonList(c)).setInputApk(new File(a[0])).setOutputApk(new File(a[1])).setMinSdkVersion(18).setV1SigningEnabled(true).setV2SigningEnabled(false).setV3SigningEnabled(false).setV4SigningEnabled(false).build().sign();
  ApkVerifier.Result r = new ApkVerifier.Builder(new File(a[1])).setMinCheckedPlatformVersion(18).setMaxCheckedPlatformVersion(18).build().verify();
  System.out.println("signature valid on Android 4.3: " + r.isVerified() + " " + r.getErrors()); if (!r.isVerified()) System.exit(1);
} }
