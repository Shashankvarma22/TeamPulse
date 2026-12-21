package com.cutm.TeamPulse.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.cutm.TeamPulse.data.local.TeamPulseDatabase
import com.cutm.TeamPulse.data.local.dao.ProjectDao
import com.cutm.TeamPulse.data.local.dao.StudentDao
import com.cutm.TeamPulse.data.local.dao.StudentProgressDao
import com.cutm.TeamPulse.data.local.dao.SyncMetadataDao
import com.cutm.TeamPulse.data.local.dao.SyncQueueDao
import com.cutm.TeamPulse.data.local.dao.TaskAssignmentDao
import com.cutm.TeamPulse.data.local.dao.TeamDao
import com.cutm.TeamPulse.data.local.dao.UserSessionDao
import com.cutm.TeamPulse.data.local.dao.XpTransactionDao
import com.cutm.TeamPulse.data.local.dao.TeacherRecognitionDao
import com.cutm.TeamPulse.core.security.SqlCipherKeyProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    // REMOVED: init { System.loadLibrary("sqlcipher") }
    // That init block ran synchronously on main thread during Hilt module initialization
    // Now moved to provideDatabase() to run in warmup coroutine (Dispatchers.IO)

    @Volatile
    private var sqlCipherLoaded = false

    private fun ensureSqlCipherLoaded() {
        if (!sqlCipherLoaded) {
            synchronized(this) {
                if (!sqlCipherLoaded) {
                    android.util.Log.d("DatabaseModule", "Loading SQLCipher native library")
                    System.loadLibrary("sqlcipher")
                    sqlCipherLoaded = true
                    android.util.Log.d("DatabaseModule", "SQLCipher loaded")
                }
            }
        }
    }

    /**
     * Migration from version 1 to version 2: Add student_progress table for gamification
     */
    private val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS student_progress (
                    studentEmail TEXT NOT NULL PRIMARY KEY,
                    totalXp INTEGER NOT NULL DEFAULT 0,
                    tasksCompleted INTEGER NOT NULL DEFAULT 0,
                    hasTaskMasterBadge INTEGER NOT NULL DEFAULT 0,
                    lastModifiedLocal INTEGER NOT NULL,
                    localDirty INTEGER NOT NULL DEFAULT 0,
                    FOREIGN KEY(studentEmail) REFERENCES students(studentEmail) ON DELETE CASCADE
                )
            """)
            db.execSQL("""
                CREATE INDEX IF NOT EXISTS index_student_progress_studentEmail
                ON student_progress(studentEmail)
            """)
        }
    }

    /**
     * Migration from version 2 to version 3: Add hasEverBeenCompleted to task_assignments
     * (One-time XP guard: prevents re-award on repeated complete-revert-complete cycles)
     */
    private val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""
                ALTER TABLE task_assignments
                ADD COLUMN hasEverBeenCompleted INTEGER NOT NULL DEFAULT 0
            """)
        }
    }

    /**
     * Migration from version 3 to version 4:
     * 1. Add rowIndexCache column to sync_metadata (Phase 3 write-back optimization)
     * 2. Cleanup old sync_queue status values (IN_FLIGHT=1, FAILED=2, DONE=3 → PENDING=0)
     */
    private val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Add rowIndexCache column to sync_metadata
            db.execSQL("""
                ALTER TABLE sync_metadata
                ADD COLUMN rowIndexCache TEXT DEFAULT NULL
            """)

            // Cleanup old sync_queue status values
            // Map IN_FLIGHT (1), FAILED (2), and DONE (3) back to PENDING (0)
            // This ensures graceful migration: incomplete syncs retry, invalid states reset
            db.execSQL("""
                UPDATE sync_queue
                SET status = 0
                WHERE status IN (1, 2, 3)
            """)
        }
    }

    /**
     * Migration from version 4 to version 5: Add failureReason to sync_queue
     * (Phase 3: Capture error messages when queue items fail permanently)
     */
    private val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""
                ALTER TABLE sync_queue
                ADD COLUMN failureReason TEXT DEFAULT NULL
            """)
        }
    }

    /**
     * Migration 5 → 6: Extended badge fields on student_progress (Collaborator, Communicator, MVP).
     */
    private val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE student_progress ADD COLUMN hasCollaboratorBadge INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE student_progress ADD COLUMN hasCommunicatorBadge INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE student_progress ADD COLUMN hasMvpBadge INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE student_progress ADD COLUMN contributionCount INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE student_progress ADD COLUMN peerFeedbackCount INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE student_progress ADD COLUMN mvpAwardedAt INTEGER DEFAULT NULL")
        }
    }

    /**
     * Migration 6 → 7:
     *  - Add xpReward column to task_assignments (teacher-set XP, awarded on approval).
     *  - Add PENDING_APPROVAL as a valid status (stored as "PENDING_APPROVAL" string via
     *    the existing TaskStatus enum TypeConverter — no schema change needed for status itself).
     */
    private val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("""
                ALTER TABLE task_assignments
                ADD COLUMN xpReward INTEGER NOT NULL DEFAULT 0
            """)
        }
    }

    /**
     * Migration 7 → 8:
     *  1. Add new columns to student_progress:
     *     level, currentStreak, longestStreak, lastActivityDateMs,
     *     onTimeTaskCount, hasFirstStepBadge, hasDeadlineHeroBadge,
     *     hasCenturyClubBadge, hasConsistencyStarBadge
     *  2. Add rejectionFeedback + approvedAt to task_assignments
     *  3. Create xp_transactions table (auditable XP history)
     *  4. Create teacher_recognitions table
     */
    private val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // ── student_progress new columns ─────────────────────
            db.execSQL("ALTER TABLE student_progress ADD COLUMN level INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE student_progress ADD COLUMN currentStreak INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE student_progress ADD COLUMN longestStreak INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE student_progress ADD COLUMN lastActivityDateMs INTEGER DEFAULT NULL")
            db.execSQL("ALTER TABLE student_progress ADD COLUMN onTimeTaskCount INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE student_progress ADD COLUMN hasFirstStepBadge INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE student_progress ADD COLUMN hasDeadlineHeroBadge INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE student_progress ADD COLUMN hasCenturyClubBadge INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE student_progress ADD COLUMN hasConsistencyStarBadge INTEGER NOT NULL DEFAULT 0")

            // ── task_assignments new columns ──────────────────────
            db.execSQL("ALTER TABLE task_assignments ADD COLUMN rejectionFeedback TEXT DEFAULT NULL")
            db.execSQL("ALTER TABLE task_assignments ADD COLUMN approvedAt INTEGER DEFAULT NULL")

            // ── xp_transactions table ─────────────────────────────
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS xp_transactions (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    studentEmail TEXT NOT NULL,
                    taskId TEXT,
                    xpAmount INTEGER NOT NULL,
                    rewardType TEXT NOT NULL,
                    reason TEXT NOT NULL,
                    approvedByEmail TEXT,
                    awardedAt INTEGER NOT NULL,
                    projectId TEXT,
                    teamId TEXT,
                    FOREIGN KEY(studentEmail) REFERENCES students(studentEmail) ON DELETE CASCADE
                )
            """)
            db.execSQL("CREATE INDEX IF NOT EXISTS index_xp_transactions_studentEmail ON xp_transactions(studentEmail)")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_xp_transactions_taskId_rewardType ON xp_transactions(taskId, rewardType)")

            // ── teacher_recognitions table ────────────────────────
            db.execSQL("""
                CREATE TABLE IF NOT EXISTS teacher_recognitions (
                    recognitionId TEXT NOT NULL PRIMARY KEY,
                    studentEmail TEXT NOT NULL,
                    teacherEmail TEXT NOT NULL,
                    category TEXT NOT NULL,
                    reason TEXT NOT NULL,
                    bonusXp INTEGER NOT NULL DEFAULT 0,
                    projectId TEXT,
                    teamId TEXT,
                    issuedAt INTEGER NOT NULL,
                    localDirty INTEGER NOT NULL DEFAULT 1
                )
            """)
            db.execSQL("CREATE INDEX IF NOT EXISTS index_teacher_recognitions_studentEmail ON teacher_recognitions(studentEmail)")
        }
    }

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
        sqlCipherKeyProvider: SqlCipherKeyProvider,
    ): TeamPulseDatabase {
        val startTime = System.currentTimeMillis()
        android.util.Log.d("DatabaseModule", "provideDatabase START at ${"$"}startTime")

        // Load SQLCipher library (thread-safe, one-time)
        ensureSqlCipherLoaded()

        var database = createDatabase(context, sqlCipherKeyProvider)

        // Measure actual first database access (forces SQLCipher open + verification)
        val accessStart = System.currentTimeMillis()
        android.util.Log.d("DatabaseModule", "Triggering first database access at ${"$"}accessStart")
        try {
            database.openHelper.writableDatabase // Force database open
            val accessEnd = System.currentTimeMillis()
            android.util.Log.d("DatabaseModule", "Database opened at ${"$"}accessEnd (${"$"}{accessEnd - accessStart}ms for open)")
            android.util.Log.d("DatabaseModule", "TOTAL provideDatabase time: ${"$"}{accessEnd - startTime}ms")
        } catch (e: Exception) {
            // SQLCipher failed to open the database with current passphrase
            // This happens when passphrase changed (e.g., fallback triggered)
            // and old database is encrypted with different passphrase
            android.util.Log.e("DatabaseModule", "Database open FAILED: ${"$"}{e.javaClass.simpleName} - ${"$"}{e.message}", e)
            android.util.Log.e("DatabaseModule", "!!! Old database encrypted with different passphrase !!!")
            android.util.Log.e("DatabaseModule", "!!! Deleting corrupted database file and starting fresh !!!")

            // Delete the corrupted database file (it's unrecoverable anyway)
            val dbFile = context.getDatabasePath(DATABASE_NAME)
            if (dbFile.exists()) {
                val deleted = dbFile.delete()
                android.util.Log.w("DatabaseModule", "Deleted corrupted database file: ${"$"}deleted")
            }

            // Delete WAL/SHM files too
            val dbDir = dbFile.parentFile
            if (dbDir != null && dbDir.exists()) {
                dbDir.listFiles()?.forEach { file ->
                    if (file.name.startsWith(DATABASE_NAME)) {
                        val deleted = file.delete()
                        android.util.Log.d("DatabaseModule", "Deleted database file: ${"$"}{file.name} (${"$"}deleted)")
                    }
                }
            }

            // Recreate database (will be empty with new passphrase)
            android.util.Log.d("DatabaseModule", "Recreating database with new passphrase")
            database = createDatabase(context, sqlCipherKeyProvider)

            // Try opening again
            try {
                database.openHelper.writableDatabase
                val accessEnd = System.currentTimeMillis()
                android.util.Log.d("DatabaseModule", "Database opened after cleanup at ${"$"}accessEnd (${"$"}{accessEnd - accessStart}ms for open)")
                android.util.Log.d("DatabaseModule", "TOTAL provideDatabase time after recovery: ${"$"}{accessEnd - startTime}ms")
            } catch (e2: Exception) {
                android.util.Log.e("DatabaseModule", "Database open FAILED AGAIN after cleanup: ${"$"}{e2.javaClass.simpleName}", e2)
                throw e2
            }
        }

        return database
    }

    private fun createDatabase(context: Context, sqlCipherKeyProvider: SqlCipherKeyProvider): TeamPulseDatabase {
        val factory = SupportOpenHelperFactory(sqlCipherKeyProvider.getPassphrase())
        return Room.databaseBuilder(
            context,
            TeamPulseDatabase::class.java,
            DATABASE_NAME,
        )
            .openHelperFactory(factory)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()
    }

    @Provides
    fun provideUserSessionDao(database: TeamPulseDatabase): UserSessionDao =
        database.userSessionDao()

    @Provides
    fun provideProjectDao(database: TeamPulseDatabase): ProjectDao =
        database.projectDao()

    @Provides
    fun provideTeamDao(database: TeamPulseDatabase): TeamDao =
        database.teamDao()

    @Provides
    fun provideStudentDao(database: TeamPulseDatabase): StudentDao =
        database.studentDao()

    @Provides
    fun provideStudentProgressDao(database: TeamPulseDatabase): StudentProgressDao =
        database.studentProgressDao()

    @Provides
    fun provideTaskAssignmentDao(database: TeamPulseDatabase): TaskAssignmentDao =
        database.taskAssignmentDao()

    @Provides
    fun provideSyncQueueDao(database: TeamPulseDatabase): SyncQueueDao =
        database.syncQueueDao()

    @Provides
    fun provideSyncMetadataDao(database: TeamPulseDatabase): SyncMetadataDao =
        database.syncMetadataDao()

    @Provides
    fun provideXpTransactionDao(database: TeamPulseDatabase): XpTransactionDao =
        database.xpTransactionDao()

    @Provides
    fun provideTeacherRecognitionDao(database: TeamPulseDatabase): TeacherRecognitionDao =
        database.teacherRecognitionDao()

    private const val DATABASE_NAME = "teampulse.db"
}
