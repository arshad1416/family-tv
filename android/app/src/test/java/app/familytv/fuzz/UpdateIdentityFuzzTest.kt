package app.familytv.fuzz

import app.familytv.transfer.TransferSender
import app.familytv.update.UpdateIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** Who may update this app and who may hand a TV over (seeded): checked against a plain model over random certificates, cases and gaps. */
class UpdateIdentityFuzzTest {
    private val pool = listOf("a".repeat(64), "b".repeat(64), "c".repeat(64), "0123456789abcdef".repeat(4), "ABCDEF0123456789".repeat(4))
    private val packages = listOf("app.familytv", "app.familytv.rdplus", "app.familytv ", "APP.FAMILYTV", "", "app.familytv.test", "com.example")

    private fun digest(r: Random): String {
        val d = pool[r.nextInt(pool.size)]
        return when (r.nextInt(3)) { 0 -> d.uppercase(); 1 -> d.lowercase(); else -> d }
    }

    private fun list(r: Random): List<String>? = when (r.nextInt(6)) {
        0 -> null
        1 -> emptyList()
        else -> (1..1 + r.nextInt(3)).map { digest(r) }
    }

    @Test fun anUpdateIsRefusedExactlyWhenItIsAnotherAppOrNoCertificateIsShared() {
        for (seed in 1L..500L) {
            val r = Random(seed)
            val expected = "app.familytv"
            val installed = list(r)
            val signers = list(r)
            val archive = when (r.nextInt(8)) { 0 -> null; 1 -> UpdateIdentity.Archive(null, signers); else -> UpdateIdentity.Archive(packages[r.nextInt(packages.size)], signers) }
            val got = UpdateIdentity.problem(expected, installed, archive)
            val model = when {
                archive?.packageName == null -> "download is not an app"
                archive.packageName != expected -> "download is for ${archive.packageName}, not $expected"
                installed.isNullOrEmpty() || signers.isNullOrEmpty() -> null
                installed.map { it.lowercase() }.intersect(signers.map { it.lowercase() }.toSet()).isEmpty() -> "download is signed by a different key"
                else -> null
            }
            assertEquals("seed $seed installed=$installed archive=$archive", model, got)
        }
    }

    @Test fun anUpdateWithTheRightPackageAndAnyUnreadableSignerPasses() {
        for (installed in listOf<List<String>?>(null, emptyList(), listOf(pool[0]))) for (signers in listOf<List<String>?>(null, emptyList())) {
            assertNull(UpdateIdentity.problem("app.familytv", installed, UpdateIdentity.Archive("app.familytv", signers)))
        }
    }

    @Test fun theMoveCheckAcceptsPlusOnlyWithItsPackageItsCallerAndItsOneCertificate() {
        val plus = TransferSender.PLUS_PACKAGE
        val signer = TransferSender.PLUS_SIGNER
        val froms = listOf(null, plus, "$plus ", plus.uppercase(), "app.familytv", "", "com.example", "${plus}x")
        val callers = listOf(null, plus, "$plus ", plus.uppercase(), "app.familytv", "", "com.example")
        val certs = listOf(
            null, emptyList<String>(), listOf(signer), listOf(signer.uppercase()), listOf(signer.dropLast(1)), listOf("$signer "), listOf("0x$signer"), listOf(signer, signer),
            listOf(signer, pool[0]), listOf(pool[0], signer), listOf(pool[0]), listOf(""),
        )
        for (from in froms) for (caller in callers) for (cert in certs) {
            val model = from == null || (from == plus && caller == plus && cert != null && cert.size == 1 && cert.single().equals(signer, ignoreCase = true))
            assertEquals("from=$from caller=$caller certs=$cert", model, TransferSender.allows(from, caller, cert))
        }
    }

    @Test fun noRandomCombinationSlipsPastTheMoveCheck() {
        val r = Random(99)
        val plus = TransferSender.PLUS_PACKAGE
        repeat(2000) {
            val from = if (r.nextInt(3) == 0) null else packages[r.nextInt(packages.size)].takeIf { r.nextBoolean() } ?: plus
            val caller = packages[r.nextInt(packages.size)].takeIf { r.nextBoolean() } ?: plus
            val certs = list(r)
            val allowed = TransferSender.allows(from, caller, certs)
            if (from != null && allowed) {
                assertEquals(plus, from)
                assertEquals(plus, caller)
                assertEquals(1, certs!!.size)
                assertTrue(certs.single().equals(TransferSender.PLUS_SIGNER, ignoreCase = true))
            }
            if (from != null && from != plus) assertFalse(allowed)
        }
    }
}
