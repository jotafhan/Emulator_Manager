package com.retromanager.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "roms")
data class Rom(
    @PrimaryKey val uri: String,
    val name: String,
    val system: String,
    val size: Long,
    val lastModified: Long,
    val md5: String? = null,
    val crc32: String? = null,
    val addedAt: Long,
    /** null = not checked, "OK" = name matches DAT, "RENAME" = in DAT with another name, "UNKNOWN" = not in DAT */
    val datStatus: String? = null,
    val datName: String? = null,
    @ColumnInfo(defaultValue = "0") val favorite: Boolean = false,
    /** Folder (document URI) that contains the file; needed to save media next to the ROM */
    val parentUri: String? = null,
    /** Document URI of the downloaded cover (or screenshot) */
    val coverUri: String? = null,
    /** Name of the DAT the ROM matched (e.g. "Nintendo - Game Boy Advance"); tells which system the file really is */
    val datSystem: String? = null,
    val genre: String? = null,
    val year: Int? = null,
    /** user rating 1..5 (null = not rated) */
    val rating: Int? = null,
    /** when it was last opened from this app (ms), how many times, and the estimated total time (ms) */
    val lastPlayed: Long? = null,
    @ColumnInfo(defaultValue = "0") val playCount: Int = 0,
    @ColumnInfo(defaultValue = "0") val playTime: Long = 0L
)

/** One time a game was played from the app (name and system are copied so the history survives renames/deletes). */
@Entity(tableName = "play_sessions")
data class PlaySession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val romUri: String,
    val romName: String,
    val system: String,
    val startedAt: Long,
    val durationMs: Long
)

@Entity(
    tableName = "dat_entries",
    indices = [Index(value = ["md5"]), Index(value = ["crc32", "size"])]
)
data class DatEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dat: String,
    val game: String,
    val romName: String,
    val size: Long,
    val crc32: String?,
    val md5: String?
)

@Entity(tableName = "collections")
data class RomCollection(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String
)

@Entity(tableName = "collection_roms", primaryKeys = ["collectionId", "romUri"])
data class CollectionRom(val collectionId: Long, val romUri: String)

data class SystemStat(val system: String, val count: Int, val totalSize: Long)

data class DatInfo(val dat: String, val count: Int)

@Dao
interface RomDao {
    @Query("SELECT * FROM roms ORDER BY system, name")
    fun observeAll(): Flow<List<Rom>>

    @Query("SELECT system, COUNT(*) AS count, SUM(size) AS totalSize FROM roms GROUP BY system ORDER BY totalSize DESC")
    fun observeStats(): Flow<List<SystemStat>>

    @Query("SELECT * FROM roms WHERE md5 IN (SELECT md5 FROM roms WHERE md5 IS NOT NULL GROUP BY md5 HAVING COUNT(*) > 1) ORDER BY md5, name")
    fun observeDuplicates(): Flow<List<Rom>>

    @Query("SELECT * FROM roms WHERE uri = :uri")
    suspend fun get(uri: String): Rom?

    @Query("SELECT uri FROM roms")
    suspend fun allUris(): List<String>

    @Query("SELECT * FROM roms WHERE md5 IS NULL")
    suspend fun unhashed(): List<Rom>

    @Upsert
    suspend fun upsert(rom: Rom)

    @Upsert
    suspend fun upsertAll(roms: List<Rom>)

    @Query("DELETE FROM roms WHERE uri IN (:uris)")
    suspend fun deleteByUris(uris: List<String>)

    @Query("UPDATE roms SET md5 = :md5, crc32 = :crc WHERE uri = :uri")
    suspend fun setHash(uri: String, md5: String, crc: String)

    @Query("UPDATE roms SET genre = COALESCE(:genre, genre), year = COALESCE(:year, year) WHERE uri = :uri")
    suspend fun setMeta(uri: String, genre: String?, year: Int?)

    @Insert
    suspend fun insertSession(s: PlaySession): Long

    @Query("SELECT * FROM play_sessions ORDER BY startedAt DESC LIMIT 300")
    fun observeSessions(): Flow<List<PlaySession>>

    @Query("UPDATE roms SET lastPlayed = :at, playCount = playCount + 1, playTime = playTime + :duration WHERE uri = :uri")
    suspend fun markPlayed(uri: String, at: Long, duration: Long)

    @Query("DELETE FROM play_sessions")
    suspend fun clearSessions()

    @Query("UPDATE roms SET lastPlayed = NULL, playCount = 0, playTime = 0")
    suspend fun resetPlayStats()

    @Query("UPDATE roms SET rating = :rating WHERE uri = :uri")
    suspend fun setRating(uri: String, rating: Int?)

    @Query("UPDATE roms SET coverUri = :cover WHERE uri = :uri")
    suspend fun setCover(uri: String, cover: String?)

    @Query("SELECT * FROM roms")
    suspend fun all(): List<Rom>

    @Query("SELECT * FROM roms WHERE coverUri IS NULL")
    suspend fun withoutCover(): List<Rom>

    // ---- favorites & collections ----
    @Query("UPDATE roms SET favorite = :fav WHERE uri = :uri")
    suspend fun setFavorite(uri: String, fav: Boolean)

    @Insert
    suspend fun insertCollection(c: RomCollection): Long

    @Query("UPDATE collections SET name = :name WHERE id = :id")
    suspend fun renameCollection(id: Long, name: String)

    @Query("DELETE FROM collections WHERE id = :id")
    suspend fun deleteCollection(id: Long)

    @Query("DELETE FROM collection_roms WHERE collectionId = :id")
    suspend fun clearCollection(id: Long)

    @Query("SELECT * FROM collections ORDER BY name COLLATE NOCASE")
    fun observeCollections(): Flow<List<RomCollection>>

    @Query("SELECT * FROM collection_roms")
    fun observeMemberships(): Flow<List<CollectionRom>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addToCollection(m: CollectionRom)

    @Query("DELETE FROM collection_roms WHERE collectionId = :cid AND romUri = :uri")
    suspend fun removeFromCollection(cid: Long, uri: String)

    @Query("DELETE FROM collection_roms WHERE romUri IN (:uris)")
    suspend fun deleteMemberships(uris: List<String>)

    @Query("UPDATE OR REPLACE collection_roms SET romUri = :newUri WHERE romUri = :oldUri")
    suspend fun moveMembership(oldUri: String, newUri: String)

    // ---- DAT ----
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDat(list: List<DatEntry>)

    @Query("DELETE FROM dat_entries WHERE dat = :dat")
    suspend fun deleteDat(dat: String)

    @Query("DELETE FROM dat_entries")
    suspend fun clearDat()

    @Query("SELECT dat AS dat, COUNT(*) AS count FROM dat_entries GROUP BY dat ORDER BY dat")
    fun observeDats(): Flow<List<DatInfo>>

    @Query("SELECT COUNT(*) FROM dat_entries")
    fun observeDatCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM dat_entries")
    suspend fun datCount(): Int

    @Query("UPDATE roms SET datStatus = NULL, datName = NULL, datSystem = NULL")
    suspend fun resetDat()

    @Query("UPDATE roms SET datName = (SELECT d.romName FROM dat_entries d WHERE d.md5 = roms.md5 LIMIT 1), datSystem = (SELECT d.dat FROM dat_entries d WHERE d.md5 = roms.md5 LIMIT 1) WHERE md5 IS NOT NULL")
    suspend fun matchMd5()

    @Query("UPDATE roms SET datName = (SELECT d.romName FROM dat_entries d WHERE d.crc32 = roms.crc32 AND d.size = roms.size LIMIT 1), datSystem = (SELECT d.dat FROM dat_entries d WHERE d.crc32 = roms.crc32 AND d.size = roms.size LIMIT 1) WHERE datName IS NULL AND crc32 IS NOT NULL")
    suspend fun matchCrc()

    @Query("UPDATE roms SET datStatus = 'UNKNOWN' WHERE md5 IS NOT NULL AND datName IS NULL")
    suspend fun markUnknown()

    @Query("SELECT * FROM roms WHERE datName IS NOT NULL")
    suspend fun matched(): List<Rom>
}

private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE roms ADD COLUMN favorite INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE TABLE IF NOT EXISTS collections (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, name TEXT NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS collection_roms (collectionId INTEGER NOT NULL, romUri TEXT NOT NULL, PRIMARY KEY(collectionId, romUri))")
    }
}

private val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE roms ADD COLUMN parentUri TEXT")
        db.execSQL("ALTER TABLE roms ADD COLUMN coverUri TEXT")
    }
}

private val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE roms ADD COLUMN datSystem TEXT")
    }
}

private val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE roms ADD COLUMN genre TEXT")
        db.execSQL("ALTER TABLE roms ADD COLUMN year INTEGER")
    }
}

private val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE roms ADD COLUMN rating INTEGER")
    }
}

private val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE roms ADD COLUMN lastPlayed INTEGER")
        db.execSQL("ALTER TABLE roms ADD COLUMN playCount INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE roms ADD COLUMN playTime INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE TABLE IF NOT EXISTS play_sessions (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, romUri TEXT NOT NULL, romName TEXT NOT NULL, system TEXT NOT NULL, startedAt INTEGER NOT NULL, durationMs INTEGER NOT NULL)")
    }
}

@Database(entities = [Rom::class, DatEntry::class, RomCollection::class, CollectionRom::class, PlaySession::class], version = 8, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun romDao(): RomDao

    companion object {
        @Volatile private var inst: AppDatabase? = null
        fun get(ctx: Context): AppDatabase = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(ctx.applicationContext, AppDatabase::class.java, "retro.db")
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
                .fallbackToDestructiveMigration() // only for very old dev versions (v1)
                .build().also { inst = it }
        }
    }
}
