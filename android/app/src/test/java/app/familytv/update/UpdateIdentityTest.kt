package app.familytv.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateIdentityTest {
    private val ours = "a".repeat(64)
    private val other = "b".repeat(64)
    private fun check(installed: List<String>?, archive: UpdateIdentity.Archive?) = UpdateIdentity.problem("app.familytv", installed, archive)

    @Test fun anUpdateOfThisAppSignedByTheSameKeyPasses() =
        assertNull(check(listOf(ours), UpdateIdentity.Archive("app.familytv", listOf(ours))))

    @Test fun digestsCompareWithoutCase() =
        assertNull(check(listOf(ours.uppercase()), UpdateIdentity.Archive("app.familytv", listOf(ours))))

    @Test fun aKeyRotatedFromTheInstalledOnePasses() =
        assertNull(check(listOf(ours), UpdateIdentity.Archive("app.familytv", listOf(other, ours))))

    @Test fun anotherPackageIsRefused() =
        assertEquals("download is for app.familytv.rdplus, not app.familytv", check(listOf(ours), UpdateIdentity.Archive("app.familytv.rdplus", listOf(ours))))

    @Test fun aDifferentKeyIsRefused() =
        assertEquals("download is signed by a different key", check(listOf(ours), UpdateIdentity.Archive("app.familytv", listOf(other))))

    @Test fun aFileThatIsNotAnAppIsRefused() {
        assertEquals("download is not an app", check(listOf(ours), null))
        assertEquals("download is not an app", check(listOf(ours), UpdateIdentity.Archive(null, null)))
    }

    @Test fun rotatedHistoryOnBothSidesPasses() =
        assertNull(check(listOf(ours, other), UpdateIdentity.Archive("app.familytv", listOf(ours, other))))

    @Test fun anInstalledRotatedKeyPassesAnArchiveWithTheHistory() =
        assertNull(check(listOf(other), UpdateIdentity.Archive("app.familytv", listOf(ours, other))))

    @Test fun noSharedCertificateInTheHistoriesIsRefused() =
        assertEquals("download is signed by a different key", check(listOf(ours, other), UpdateIdentity.Archive("app.familytv", listOf("c".repeat(64)))))

    @Test fun anUnreadableSignerLeavesItToTheInstaller() {
        assertNull(check(null, UpdateIdentity.Archive("app.familytv", listOf(ours))))
        assertNull(check(emptyList(), UpdateIdentity.Archive("app.familytv", listOf(ours))))
        assertNull(check(listOf(ours), UpdateIdentity.Archive("app.familytv", null)))
        assertNull(check(listOf(ours), UpdateIdentity.Archive("app.familytv", emptyList())))
    }
}
