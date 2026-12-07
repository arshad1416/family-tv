package app.familytv.transfer

import android.content.Context
import app.familytv.update.UpdateIdentity

/**
 * Who may hand this app a move code. The Rust app's code arrives with no sender named and is spent against the portal as
 * before. Family TV+ names itself in [FROM_EXTRA] and is believed only when Android says it started this screen for a result
 * ([android.app.Activity.getCallingPackage], which the sender can't forge), it is [PLUS_PACKAGE], and its one signing
 * certificate is [PLUS_SIGNER], the key the Plus builds are signed with (alias stremio-lab-release). Any other sender
 * named is refused, and its code is dropped unread.
 */
object TransferSender {
    const val FROM_EXTRA = "app.familytv.TRANSFER_FROM"
    const val PLUS_PACKAGE = "app.familytv.rdplus"
    const val PLUS_SIGNER = "7c38b338be09f6e52f45c88a981ce8ba8b350d4089c11c71df85b1222b097359"

    /** True when a code that names [from] and was sent by [callingPackage] (whose signers are [signers]) may be used. */
    fun allows(from: String?, callingPackage: String?, signers: List<String>?): Boolean = when (from) {
        null -> true
        PLUS_PACKAGE -> callingPackage == PLUS_PACKAGE && signers?.size == 1 && signers.single().equals(PLUS_SIGNER, ignoreCase = true)
        else -> false
    }

    /** [allows] with the sender's certificates read from Android. */
    fun allows(context: Context, from: String?, callingPackage: String?): Boolean =
        allows(from, callingPackage, if (from == null) null else UpdateIdentity.installedSigners(context, PLUS_PACKAGE))
}
