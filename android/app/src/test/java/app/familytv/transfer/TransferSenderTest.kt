package app.familytv.transfer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferSenderTest {
    private val plus = TransferSender.PLUS_PACKAGE
    private val signer = TransferSender.PLUS_SIGNER
    private fun allows(from: String?, caller: String?, signers: List<String>?) = TransferSender.allows(from, caller, signers)

    @Test fun aCodeThatNamesNoSenderIsTheRustAppsAndPasses() = assertTrue(allows(null, null, null))

    @Test fun familyTvPlusPassesWithItsPackageAndItsOneCertificate() {
        assertTrue(allows(plus, plus, listOf(signer)))
        assertTrue(allows(plus, plus, listOf(signer.uppercase())))
    }

    @Test fun theDigestIsThePlusReleaseCertificate() =
        assertTrue(signer == "7c38b338be09f6e52f45c88a981ce8ba8b350d4089c11c71df85b1222b097359")

    @Test fun anotherCallerIsRefusedEvenWhenItNamesPlus() {
        assertFalse(allows(plus, "com.example.other", listOf(signer)))
        assertFalse(allows(plus, null, listOf(signer)))
    }

    @Test fun plusSignedByAnotherKeyIsRefused() = assertFalse(allows(plus, plus, listOf("a".repeat(64))))

    @Test fun plusWithMoreThanOneCertificateOrNoneReadableIsRefused() {
        assertFalse(allows(plus, plus, listOf(signer, "a".repeat(64))))
        assertFalse(allows(plus, plus, emptyList()))
        assertFalse(allows(plus, plus, null))
    }

    @Test fun anyOtherNamedSenderIsRefused() = assertFalse(allows("com.example.other", "com.example.other", listOf(signer)))
}
