package app.familytv.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

/** One row per provider line in the profile. [activeServer] is the Xtream URL that answered last. */
@Entity(tableName = "sources")
data class SourceEntity(
    @PrimaryKey val id: String,
    val name: String,
    val type: String,
    val activeServer: String?,
    val lastRefresh: Long,
    val gen: Long,
)

object Kind {
    const val LIVE = "live"
    const val MOVIE = "movie"
    const val SERIES = "series"
}

@Entity(tableName = "categories", primaryKeys = ["sourceId", "kind", "categoryId"])
data class CategoryEntity(
    val sourceId: String,
    val kind: String,
    val categoryId: String,
    val name: String,
    val sort: Int,
    val gen: Long,
)

@Entity(
    tableName = "channels",
    primaryKeys = ["sourceId", "streamId"],
    indices = [Index("categoryId"), Index("epgId"), Index("num")],
)
data class ChannelEntity(
    val sourceId: String,
    val streamId: String,
    val name: String,
    val num: Int,
    val logo: String?,
    val categoryId: String,
    val epgId: String?,
    /** Full URL for M3U sources; null for Xtream, where it is built from the active server. */
    val url: String?,
    val catchupDays: Int,
    val gen: Long,
    /** [SearchText.channelIndex] of [name], what Search matches against ("" on rows from before it existed, until the next reload). */
    @ColumnInfo(defaultValue = "") val searchText: String = SearchText.channelIndex(name),
    /** An M3U channel's catch-up type and source template ([app.familytv.iptv.CatchUp.pack]); "" for none, and for Xtream. */
    @ColumnInfo(defaultValue = "") val catchup: String = "",
)

@Entity(tableName = "movies", primaryKeys = ["sourceId", "streamId"], indices = [Index("categoryId"), Index("tmdb"), Index("titleKey")])
data class MovieEntity(
    val sourceId: String,
    val streamId: String,
    val name: String,
    val poster: String?,
    val categoryId: String,
    val rating: String?,
    val ext: String?,
    val url: String?,
    val added: Long,
    val gen: Long,
    /** From the provider's list when it has one; used to match Trakt. */
    val tmdb: String? = null,
    val year: Int? = null,
    /** [app.familytv.iptv.SeriesTitles.key] of the cleaned title: copies of one film in other languages share it. */
    @ColumnInfo(defaultValue = "") val titleKey: String = "",
    /** Language of this copy, from its title or category ([app.familytv.iptv.SeriesTitles.ORIGINAL] when neither says). */
    val lang: String? = null,
    /** [SearchText.titleIndex] of [name] and [year], what Search matches against ("" on rows from before it existed, until the next reload). */
    @ColumnInfo(defaultValue = "") val searchText: String = SearchText.titleIndex(name, year),
)

@Entity(tableName = "series", primaryKeys = ["sourceId", "seriesId"], indices = [Index("categoryId"), Index("tmdb"), Index("titleKey")])
data class SeriesEntity(
    val sourceId: String,
    val seriesId: String,
    val name: String,
    val poster: String?,
    val categoryId: String,
    val plot: String?,
    val rating: String?,
    val gen: Long,
    val tmdb: String? = null,
    val year: Int? = null,
    /** [app.familytv.iptv.SeriesTitles.key] of the cleaned title: copies of one show in other languages share it. */
    val titleKey: String = "",
    /** Language of this copy, from its title or category ([app.familytv.iptv.SeriesTitles.ORIGINAL] when neither says). */
    val lang: String? = null,
    /** [SearchText.titleIndex] of [name] and [year], what Search matches against ("" on rows from before it existed, until the next reload). */
    @ColumnInfo(defaultValue = "") val searchText: String = SearchText.titleIndex(name, year),
)

@Entity(tableName = "programmes", indices = [Index(value = ["epgId", "start"])])
data class ProgrammeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epgId: String,
    val start: Long,
    val stop: Long,
    val title: String,
    val description: String?,
    // What the guide header shows beyond the title (added in v4; older rows have none).
    val subTitle: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    /** Up to three genres, comma separated. */
    val category: String? = null,
    val icon: String? = null,
    val rating: String? = null,
    val year: Int? = null,
    @ColumnInfo(defaultValue = "0") val isNew: Boolean = false,
    /** Up to five actors, comma separated. */
    val cast: String? = null,
    /** The guide marks it `<live/>` (added in v7). */
    @ColumnInfo(defaultValue = "0") val isLive: Boolean = false,
    /** The guide marks it `<previously-shown/>`: a repeat or recording (added in v7). */
    @ColumnInfo(defaultValue = "0") val isRepeat: Boolean = false,
)

data class NowNext(val epgId: String, val title: String, val start: Long, val stop: Long)

/** How many channels a live category holds. */
data class CategoryCount(val sourceId: String, val categoryId: String, val n: Int)

/** What a channel is showing right now, with what the Sports tab needs to tell the sport and Live or Replay. */
data class OnAir(
    val epgId: String,
    val title: String,
    val description: String?,
    val category: String?,
    val start: Long,
    val stop: Long,
    val isLive: Boolean,
    val isRepeat: Boolean,
)

@Dao
interface CatalogDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertSource(s: SourceEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertCategories(c: List<CategoryEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertChannels(c: List<ChannelEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertMovies(c: List<MovieEntity>)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsertSeries(c: List<SeriesEntity>)
    @Insert suspend fun insertProgrammes(p: List<ProgrammeEntity>)

    // Rows not touched by the latest refresh were removed by the provider.
    @Query("DELETE FROM categories WHERE sourceId = :sourceId AND kind = :kind AND gen <> :gen") suspend fun pruneCategories(sourceId: String, kind: String, gen: Long)
    @Query("DELETE FROM channels WHERE sourceId = :sourceId AND gen <> :gen") suspend fun pruneChannels(sourceId: String, gen: Long)
    @Query("DELETE FROM movies WHERE sourceId = :sourceId AND gen <> :gen") suspend fun pruneMovies(sourceId: String, gen: Long)
    @Query("DELETE FROM series WHERE sourceId = :sourceId AND gen <> :gen") suspend fun pruneSeries(sourceId: String, gen: Long)
    @Query("DELETE FROM programmes WHERE stop < :before OR start > :after") suspend fun pruneProgrammes(before: Long, after: Long)
    @Query("DELETE FROM programmes WHERE epgId IN (SELECT epgId FROM channels WHERE sourceId = :sourceId)") suspend fun clearProgrammesFor(sourceId: String)

    // Extra guides (see app.familytv.iptv.GuideMatch): their rows live under "x:<guide channel id>".
    @Query("DELETE FROM programmes WHERE epgId LIKE 'x:%'") suspend fun clearExtraProgrammes()
    @Query("DELETE FROM programmes WHERE epgId IN (:epgIds)") suspend fun deleteProgrammes(epgIds: List<String>)
    @Query("SELECT * FROM programmes WHERE epgId = :epgId AND stop > :from AND start < :until ORDER BY start")
    suspend fun programmeRows(epgId: String, from: Long, until: Long): List<ProgrammeEntity>
    @Update suspend fun updateProgrammes(p: List<ProgrammeEntity>)
    /** Points a channel at another schedule (or none) until the next refresh rewrites it from the provider. */
    @Query("UPDATE channels SET epgId = :epgId WHERE sourceId = :sourceId AND streamId = :streamId")
    suspend fun setChannelGuide(sourceId: String, streamId: String, epgId: String?)
    @Query("SELECT * FROM categories WHERE kind = :kind") suspend fun categoryList(kind: String): List<CategoryEntity>

    @Query("SELECT * FROM sources") suspend fun sources(): List<SourceEntity>
    @Query("SELECT * FROM sources WHERE id = :id") suspend fun source(id: String): SourceEntity?
    @Query("DELETE FROM sources WHERE id NOT IN (:keep)") suspend fun dropSourcesExcept(keep: List<String>)
    @Query("DELETE FROM channels WHERE sourceId NOT IN (SELECT id FROM sources)") suspend fun dropOrphanChannels()
    @Query("DELETE FROM movies WHERE sourceId NOT IN (SELECT id FROM sources)") suspend fun dropOrphanMovies()
    @Query("DELETE FROM series WHERE sourceId NOT IN (SELECT id FROM sources)") suspend fun dropOrphanSeries()
    @Query("DELETE FROM categories WHERE sourceId NOT IN (SELECT id FROM sources)") suspend fun dropOrphanCategories()

    @Query("SELECT * FROM categories WHERE kind = :kind ORDER BY sourceId, sort, name") fun categories(kind: String): Flow<List<CategoryEntity>>
    @Query("SELECT * FROM channels WHERE categoryId = :categoryId AND sourceId = :sourceId ORDER BY num, name") fun channels(sourceId: String, categoryId: String): Flow<List<ChannelEntity>>
    @Query("SELECT * FROM channels WHERE sourceId = :sourceId AND categoryId IN (:categoryIds)") suspend fun channelsIn(sourceId: String, categoryIds: List<String>): List<ChannelEntity>
    /** Every live category's channel count in one pass, so Live TV can list countries without reading the channels. */
    @Query("SELECT sourceId, categoryId, COUNT(*) AS n FROM channels GROUP BY sourceId, categoryId") suspend fun channelCounts(): List<CategoryCount>
    @Query("SELECT * FROM channels ORDER BY sourceId, num, name LIMIT :limit OFFSET :offset") suspend fun allChannels(limit: Int, offset: Int): List<ChannelEntity>
    @Query("SELECT * FROM channels WHERE sourceId = :sourceId LIMIT 1") suspend fun anyChannel(sourceId: String): ChannelEntity?
    /** Channels whose [ChannelEntity.searchText] matches [pattern] ("% ctv%"), to find a channel's other versions. */
    @Query("SELECT * FROM channels WHERE searchText LIKE :pattern LIMIT 500") suspend fun channelsLike(pattern: String): List<ChannelEntity>
    // Built by SearchText; call searchChannels/searchMovies/searchSeries instead.
    @RawQuery suspend fun rawChannels(q: SupportSQLiteQuery): List<ChannelEntity>
    @RawQuery suspend fun rawMovies(q: SupportSQLiteQuery): List<MovieEntity>
    @RawQuery suspend fun rawSeries(q: SupportSQLiteQuery): List<SeriesEntity>
    // Built by ProgrammeSearch; call searchProgrammes instead.
    @RawQuery suspend fun rawProgrammes(q: SupportSQLiteQuery): List<ProgrammeEntity>
    /** The channels that show these guide ids (an HD and an SD copy share one), in channel order. */
    @Query("SELECT * FROM channels WHERE epgId IN (:epgIds) ORDER BY num, name") suspend fun channelsByEpg(epgIds: List<String>): List<ChannelEntity>
    @Query("SELECT * FROM movies ORDER BY added DESC LIMIT :limit") suspend fun recentMovies(limit: Int): List<MovieEntity>
    /** Best rated first; providers rate out of 10, so anything above that is junk and left out. */
    @Query("SELECT * FROM movies WHERE CAST(rating AS REAL) BETWEEN :min AND 10 ORDER BY CAST(rating AS REAL) DESC, added DESC LIMIT :limit")
    suspend fun topMovies(min: Double, limit: Int): List<MovieEntity>
    @Query("SELECT * FROM series WHERE CAST(rating AS REAL) BETWEEN :min AND 10 ORDER BY CAST(rating AS REAL) DESC LIMIT :limit")
    suspend fun topSeries(min: Double, limit: Int): List<SeriesEntity>
    @Query("SELECT * FROM movies WHERE categoryId = :categoryId AND sourceId = :sourceId ORDER BY added DESC") fun movies(sourceId: String, categoryId: String): Flow<List<MovieEntity>>
    @Query("SELECT * FROM series WHERE categoryId = :categoryId AND sourceId = :sourceId ORDER BY name") fun series(sourceId: String, categoryId: String): Flow<List<SeriesEntity>>
    @Query("SELECT * FROM movies WHERE sourceId = :sourceId AND categoryId IN (:categoryIds)") suspend fun moviesIn(sourceId: String, categoryIds: List<String>): List<MovieEntity>
    @Query("SELECT * FROM series WHERE sourceId = :sourceId AND categoryId IN (:categoryIds)") suspend fun seriesIn(sourceId: String, categoryIds: List<String>): List<SeriesEntity>

    @Query(
        """SELECT epgId, title, start, stop FROM programmes
           WHERE epgId IN (:epgIds) AND stop > :now AND start < :until ORDER BY epgId, start""",
    )
    suspend fun programmes(epgIds: List<String>, now: Long, until: Long): List<NowNext>

    @Query(
        """SELECT epgId, title, description, category, start, stop, isLive, isRepeat FROM programmes
           WHERE epgId IN (:epgIds) AND start <= :now AND stop > :now""",
    )
    suspend fun onAir(epgIds: List<String>, now: Long): List<OnAir>

    @Query("SELECT * FROM programmes WHERE epgId = :epgId AND start = :start LIMIT 1") suspend fun programme(epgId: String, start: Long): ProgrammeEntity?

    @Query("SELECT COUNT(*) FROM channels") suspend fun channelCount(): Int

    // Single rows, for favourites and Trakt matching.
    @Query("SELECT * FROM channels WHERE sourceId = :sourceId AND streamId = :streamId") suspend fun channel(sourceId: String, streamId: String): ChannelEntity?
    @Query("SELECT * FROM movies WHERE sourceId = :sourceId AND streamId = :streamId") suspend fun movie(sourceId: String, streamId: String): MovieEntity?
    @Query("SELECT * FROM series WHERE sourceId = :sourceId AND seriesId = :seriesId") suspend fun seriesItem(sourceId: String, seriesId: String): SeriesEntity?
    @Query("SELECT * FROM movies WHERE tmdb IN (:tmdb)") suspend fun moviesByTmdb(tmdb: List<String>): List<MovieEntity>
    @Query("SELECT * FROM series WHERE tmdb IN (:tmdb)") suspend fun seriesByTmdb(tmdb: List<String>): List<SeriesEntity>
    /** Every copy of a show, in any language: same TMDB id or same cleaned title. */
    @Query("SELECT * FROM series WHERE titleKey IN (:titleKeys) OR tmdb IN (:tmdb) ORDER BY sourceId, name")
    suspend fun seriesCopies(titleKeys: List<String>, tmdb: List<String>): List<SeriesEntity>

    /** Every copy of a film, in any language: same TMDB id or same cleaned title. */
    @Query("SELECT * FROM movies WHERE titleKey IN (:titleKeys) OR tmdb IN (:tmdb) ORDER BY sourceId, name")
    suspend fun movieCopies(titleKeys: List<String>, tmdb: List<String>): List<MovieEntity>
}

@Database(
    entities = [SourceEntity::class, CategoryEntity::class, ChannelEntity::class, MovieEntity::class, SeriesEntity::class, ProgrammeEntity::class],
    version = 8,
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8)],
)
abstract class AppDb : RoomDatabase() {
    abstract fun catalog(): CatalogDao

    companion object {
        fun create(context: Context): AppDb =
            Room.databaseBuilder(context, AppDb::class.java, "catalog.db")
                // The catalog is a cache of the provider's lists; on schema change just rebuild it.
                .fallbackToDestructiveMigration()
                .build()
    }
}
