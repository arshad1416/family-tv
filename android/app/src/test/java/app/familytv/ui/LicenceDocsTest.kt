package app.familytv.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LicenceDocsTest {
    @Test fun ownLicenceThenNoticeThenFontsByName() {
        val files = listOf("Inter-OFL.txt", "NOTICE.txt", "BricolageGrotesque-OFL.txt", "GPL-3.0.txt", "readme.md")
        assertEquals(listOf("GPL-3.0.txt", "NOTICE.txt", "BricolageGrotesque-OFL.txt", "Inter-OFL.txt"), LicenceDocs.order(files))
    }

    @Test fun titlesReadForPeople() {
        assertEquals("Family TV: GNU GPL v3", LicenceDocs.title("GPL-3.0.txt"))
        assertEquals("Bundled software", LicenceDocs.title("NOTICE.txt"))
        assertEquals("Bricolage Grotesque (OFL)", LicenceDocs.title("BricolageGrotesque-OFL.txt"))
        assertEquals("Inter (OFL)", LicenceDocs.title("Inter-OFL.txt"))
    }

    @Test fun paragraphsSplitOnBlankLinesAndDropEmptyOnes() {
        val text = "One\ntwo\n\n\nThree\r\n\r\n   \nFour\n"
        assertEquals(listOf("One\ntwo", "Three", "Four"), LicenceDocs.paragraphs(text))
        assertTrue(LicenceDocs.paragraphs("").isEmpty())
    }

    /** The copies the app ships must match the files at the repository root, so a licence edit is never half-done. */
    @Test fun shippedCopiesMatchTheRootFiles() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "LICENSE").isFile && File(it, "NOTICE").isFile }
        val assets = File(root, "android/app/src/main/assets/licences")
        assertEquals(File(root, "LICENSE").readText(), File(assets, "GPL-3.0.txt").readText())
        assertEquals(File(root, "NOTICE").readText(), File(assets, "NOTICE.txt").readText())
        assertTrue(Regex("GNU GENERAL PUBLIC LICENSE\\s+Version 3").containsMatchIn(File(root, "LICENSE").readText()))
    }
}
