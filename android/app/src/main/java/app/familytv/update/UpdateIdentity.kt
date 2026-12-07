package app.familytv.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

/**
 * Who a downloaded update says it is, checked before the installer is ever offered it: the package must be this
 * app's and its signing certificate must be one the installed app already has (any
 * certificate in common, as after a key rotation). Android's installer enforces both again; this stops a wrong download earlier, with a plain reason.
 * When Android can't read a signer at all the check passes on that point and the installer decides, so a quirk of
 * one TV's package manager can never block an update that the installer would accept.
 */
internal object UpdateIdentity {
    /** What an APK file claims: its package and the SHA-256 digests of its signing certificates (current and earlier), when readable. */
    data class Archive(val packageName: String?, val signers: List<String>?)

    /** The reason [archive] must not be offered as an update to [expectedPackage], or null when it may. */
    fun problem(expectedPackage: String, installedSigners: List<String>?, archive: Archive?): String? {
        if (archive?.packageName == null) return "download is not an app"
        if (archive.packageName != expectedPackage) return "download is for ${archive.packageName}, not $expectedPackage"
        val installed = installedSigners?.takeIf { it.isNotEmpty() } ?: return null
        val offered = archive.signers?.takeIf { it.isNotEmpty() } ?: return null
        // Any shared certificate will do: after a key rotation the history lists the old and the new one.
        val offeredSet = offered.map { it.lowercase() }.toSet()
        if (installed.none { it.lowercase() in offeredSet }) return "download is signed by a different key"
        return null
    }

    /** [packageName]'s (default this app's) signing certificate digests, or null when it isn't installed or Android won't say. */
    fun installedSigners(context: Context, packageName: String = context.packageName): List<String>? = runCatching {
        digests(context.packageManager.getPackageInfo(packageName, flags()))
    }.getOrNull()

    /** [apk]'s package and certificate digests; a missing file or one that isn't an app has no package. */
    fun archive(context: Context, apk: File): Archive {
        val info = runCatching { context.packageManager.getPackageArchiveInfo(apk.path, flags()) }.getOrNull()
        return Archive(info?.packageName, info?.let { runCatching { digests(it) }.getOrNull() })
    }

    @Suppress("DEPRECATION")
    private fun flags() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun digests(info: PackageInfo): List<String>? {
        val certs = if (Build.VERSION.SDK_INT >= 28) {
            val signing = info.signingInfo ?: return null
            // The history holds the current certificate and any it was rotated from; several signers have no history.
            (if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory)?.toList()
        } else info.signatures?.toList()
        return certs?.map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { b -> "%02x".format(b) } }
    }
}
