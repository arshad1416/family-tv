package app.familytv.data

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Builds the catalog as the previous app wrote it, from its exported schema (schemas/.../7.json), and
 * opens it with the current [AppDb]: Room runs the auto-migration and then checks the result against
 * the current entities, so a wrong step fails here instead of on a TV.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AppDbMigrationTest {
    @Test
    fun channelsKeepTheirRowsAndGetAnEmptyCatchupWhenGoingFromVersion7To8() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val file = ctx.getDatabasePath(DB)
        file.parentFile?.mkdirs()
        val old = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null)
        val schema = JSONObject(File("schemas/app.familytv.data.AppDb/7.json").readText()).getJSONObject("database")
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            val table = e.getString("tableName")
            old.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = e.optJSONArray("indices")
            for (j in 0 until (indices?.length() ?: 0)) old.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
        }
        old.execSQL(
            "INSERT INTO channels (sourceId, streamId, name, num, logo, categoryId, epgId, url, catchupDays, gen, searchText) " +
                "VALUES ('s', '1', 'CBC News', 5, NULL, 'c', 'cbc', 'http://h/live/u/p/1.ts', 3, 9, 'cbc news')",
        )
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
        old.version = 7
        old.close()

        val db = Room.databaseBuilder(ctx, AppDb::class.java, DB).allowMainThreadQueries().build()
        try {
            val ch = runBlocking { db.catalog().allChannels(10, 0) }
            assertEquals(listOf("CBC News|3|"), ch.map { "${it.name}|${it.catchupDays}|${it.catchup}" })
        } finally {
            db.close()
        }
    }

    private companion object {
        const val DB = "catalog-migration-test.db"
    }
}
