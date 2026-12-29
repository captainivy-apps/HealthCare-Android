package com.healthcare.elder.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "profiles")
data class ProfileEntity(
    @PrimaryKey val id: String,
    val name: String = "我",
    val avatar: String = "👤", // emoji avatar
    val avatarColor: Int = 0, // index into avatar palette
    val relation: String = "",
    val birthYear: Int? = null,
    val sex: String = "",
    val conditionsCsv: String = "",
    val allergies: String = "",
    val timezone: String = "Asia/Shanghai",
    val version: Long = 1,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
)

@Serializable
@Entity(tableName = "medications")
data class MedicationEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "user_id") val userId: String = "default",
    val name: String,
    val genericName: String = "",
    val spec: String = "",
    val dose: String = "",
    val mealRelation: String = "不限",
    val instruction: String = "",
    val startDate: String = "",
    val endDate: String = "",
    val stockQty: Int? = null,
    val dailyUse: Double? = null,
    val refillThreshold: Int = 7,
    val note: String = "",
    val active: Boolean = true,
    val version: Long = 1,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
)

@Serializable
@Entity(tableName = "schedules")
data class ScheduleEntity(
    @PrimaryKey val id: String,
    val medicationId: String,
    val timeOfDay: String, // HH:mm
    val enabled: Boolean = true,
    val version: Long = 1,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
)

@Serializable
@Entity(tableName = "medication_logs")
data class MedicationLogEntity(
    @PrimaryKey val id: String, // "$scheduleId:$localDate:$localTime"
    val userId: String = "default",
    val scheduleId: String,
    val medicationId: String,
    val plannedAt: Long,
    val localDate: String, // yyyy-MM-dd
    val localTime: String, // HH:mm
    val status: String, // TAKEN / LATE / SKIPPED
    val actedAt: Long,
    val note: String = "",
    val version: Long = 1,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
)

@Serializable
@Entity(tableName = "followups")
data class FollowupEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "user_id") val userId: String = "default",
    val title: String,
    val hospital: String = "",
    val dept: String = "",
    val dueDate: String, // yyyy-MM-dd
    val advanceDays: Int = 3,
    val note: String = "",
    val done: Boolean = false,
    val version: Long = 1,
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
)

@Serializable
@Entity(tableName = "reports")
data class ReportEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "user_id") val userId: String = "default",
    val title: String,
    val examDate: String, // yyyy-MM-dd
    val hospital: String = "",
    val note: String = "",
    val photoPath: String = "", // app-private jpg path, not synced
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false,
)

@Dao
interface MedicationDao {
    @Query("SELECT * FROM medications WHERE deleted = 0 AND user_id = :userId ORDER BY name")
    fun observeActive(userId: String): Flow<List<MedicationEntity>>

    @Query("SELECT * FROM medications")
    suspend fun getAll(): List<MedicationEntity>

    @Query("SELECT * FROM medications WHERE id = :id")
    suspend fun getById(id: String): MedicationEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: MedicationEntity)

    @Query("DELETE FROM medications")
    suspend fun clear()
}

@Dao
interface ScheduleDao {
    @Query("SELECT * FROM schedules WHERE deleted = 0 AND enabled = 1")
    fun observeActive(): Flow<List<ScheduleEntity>>

    @Query("SELECT * FROM schedules")
    suspend fun getAll(): List<ScheduleEntity>

    @Query("SELECT * FROM schedules WHERE medicationId = :medId AND deleted = 0")
    suspend fun getByMedication(medId: String): List<ScheduleEntity>

    @Query("SELECT * FROM schedules WHERE id = :id")
    suspend fun getById(id: String): ScheduleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ScheduleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<ScheduleEntity>)

    @Query("DELETE FROM schedules")
    suspend fun clear()
}

@Dao
interface LogDao {
    @Query("SELECT * FROM medication_logs")
    fun observeAll(): Flow<List<MedicationLogEntity>>

    @Query("SELECT * FROM medication_logs")
    suspend fun getAll(): List<MedicationLogEntity>

    @Query("SELECT * FROM medication_logs WHERE id = :id")
    suspend fun getById(id: String): MedicationLogEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: MedicationLogEntity)

    @Query("DELETE FROM medication_logs")
    suspend fun clear()
}

@Dao
interface FollowupDao {
    @Query("SELECT * FROM followups WHERE deleted = 0 AND user_id = :userId ORDER BY dueDate")
    fun observeActive(userId: String): Flow<List<FollowupEntity>>

    @Query("SELECT * FROM followups")
    suspend fun getAll(): List<FollowupEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: FollowupEntity)

    @Query("DELETE FROM followups")
    suspend fun clear()
}

@Dao
interface ReportDao {
    @Query("SELECT * FROM reports WHERE deleted = 0 AND user_id = :userId ORDER BY examDate DESC, createdAt DESC")
    fun observeActive(userId: String): Flow<List<ReportEntity>>

    @Query("SELECT * FROM reports")
    suspend fun getAll(): List<ReportEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ReportEntity)

    @Query("DELETE FROM reports")
    suspend fun clear()
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles WHERE deleted = 0 ORDER BY updatedAt")
    fun observeAll(): Flow<List<ProfileEntity>>

    @Query("SELECT * FROM profiles WHERE deleted = 0 ORDER BY updatedAt")
    suspend fun getAll(): List<ProfileEntity>

    @Query("SELECT * FROM profiles")
    suspend fun getAllIncludingDeleted(): List<ProfileEntity>

    @Query("SELECT * FROM profiles WHERE id = :id")
    suspend fun getById(id: String): ProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ProfileEntity)

    @Query("DELETE FROM profiles")
    suspend fun clear()
}

@Database(
    entities = [ProfileEntity::class, MedicationEntity::class, ScheduleEntity::class, MedicationLogEntity::class, FollowupEntity::class, ReportEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun medicationDao(): MedicationDao
    abstract fun scheduleDao(): ScheduleDao
    abstract fun logDao(): LogDao
    abstract fun followupDao(): FollowupDao
    abstract fun reportDao(): ReportDao
    abstract fun profileDao(): ProfileDao

    companion object {
        /**
         * v1 -> v2: introduce multi-member profiles (每个成员有头像/称呼), attach
         * user_id to medications, logs and follow-ups and add archived reports.
         * Existing data is assigned to a default member called "我".
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS profiles (
                        id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, avatar TEXT NOT NULL,
                        avatarColor INTEGER NOT NULL, relation TEXT NOT NULL, birthYear INTEGER,
                        sex TEXT NOT NULL, conditionsCsv TEXT NOT NULL, allergies TEXT NOT NULL,
                        timezone TEXT NOT NULL, version INTEGER NOT NULL, updatedAt INTEGER NOT NULL,
                        deleted INTEGER NOT NULL)"""
                )
                db.execSQL(
                    """INSERT OR IGNORE INTO profiles(id, name, avatar, avatarColor, relation, birthYear, sex, conditionsCsv, allergies, timezone, version, updatedAt, deleted)
                       SELECT 'default', CASE WHEN nickname IS NULL OR nickname = '' THEN '我' ELSE nickname END, '👤', 0, '',
                              birth_year, sex, conditions, allergies, CASE WHEN timezone IS NULL OR timezone = '' THEN 'Asia/Shanghai' ELSE timezone END,
                              version, updatedAt, 0 FROM profile WHERE id = 1"""
                )
                db.execSQL("ALTER TABLE medications ADD COLUMN user_id TEXT NOT NULL DEFAULT 'default'")
                db.execSQL("ALTER TABLE medication_logs ADD COLUMN user_id TEXT NOT NULL DEFAULT 'default'")
                db.execSQL("ALTER TABLE followups ADD COLUMN user_id TEXT NOT NULL DEFAULT 'default'")
                db.execSQL("DROP TABLE IF EXISTS `profile`")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS reports (
                        id TEXT NOT NULL PRIMARY KEY, userId TEXT NOT NULL, title TEXT NOT NULL,
                        examDate TEXT NOT NULL, hospital TEXT NOT NULL, note TEXT NOT NULL,
                        photoPath TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL,
                        deleted INTEGER NOT NULL)"""
                )
            }
        }

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "elder.db")
                .addMigrations(MIGRATION_1_2)
                .fallbackToDestructiveMigrationOnDowngrade()
                .build()
    }
}
