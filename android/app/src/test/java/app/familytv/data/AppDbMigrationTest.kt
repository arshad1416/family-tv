package app.familytv.data

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Opens a catalog written by an older app and checks the migration keeps its rows and fills the new columns. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AppDbMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDb::class.java)

    @Test
    fun channelsKeepTheirRowsAndGetAnEmptyCatchupWhenGoingFromVersion7To8() {
        helper.createDatabase(DB, 7).apply {
            execSQL(
                "INSERT INTO channels (sourceId, streamId, name, num, logo, categoryId, epgId, url, catchupDays, gen, searchText) " +
                    "VALUES ('s', '1', 'CBC News', 5, NULL, 'c', 'cbc', 'http://h/live/u/p/1.ts', 3, 9, 'cbc news')",
            )
            close()
        }
        val db = helper.runMigrationsAndValidate(DB, 8, true)
        db.query("SELECT name, catchupDays, catchup FROM channels").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("CBC News", c.getString(0))
            assertEquals(3, c.getInt(1))
            assertEquals("", c.getString(2))
        }
    }

    private companion object {
        const val DB = "catalog-migration-test.db"
    }
}
