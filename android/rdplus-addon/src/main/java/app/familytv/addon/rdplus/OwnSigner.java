package app.familytv.addon.rdplus;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;

/**
 * The resolver service and its client are both this app, so the one signing certificate they may trust is the app's
 * own: the SHA-256 of its sole current signer. Anything else (several signers, a shared UID, a lookup failure)
 * gives no pin, and no pin denies every caller.
 */
public final class OwnSigner {
    public static Set<String> pins(Context context) {
        String pin = sha256(context.getPackageManager(), context.getPackageName());
        return pin == null ? Collections.<String>emptySet() : Collections.singleton(pin);
    }

    static String sha256(PackageManager pm, String packageName) {
        try {
            @SuppressWarnings("deprecation")
            PackageInfo info = pm.getPackageInfo(packageName, Build.VERSION.SDK_INT >= 28
                ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES);
            if (info.sharedUserId != null) return null;
            Signature[] current;
            if (Build.VERSION.SDK_INT >= 28) {
                if (info.signingInfo == null || info.signingInfo.hasMultipleSigners()) return null;
                current = info.signingInfo.getApkContentsSigners();
            } else {
                @SuppressWarnings("deprecation") Signature[] legacy = info.signatures;
                current = legacy;
            }
            if (current == null || current.length != 1) return null;
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(current[0].toByteArray());
            StringBuilder pin = new StringBuilder(64);
            for (byte b : hash) pin.append(String.format(Locale.ROOT, "%02x", b & 255));
            return pin.toString();
        } catch (PackageManager.NameNotFoundException | RuntimeException | java.security.NoSuchAlgorithmException ignored) {
            return null;
        }
    }

    private OwnSigner() {}
}
