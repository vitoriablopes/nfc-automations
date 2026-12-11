package br.vitoria.nfcautomations.core.database

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverters
import androidx.room.Upsert
import br.vitoria.nfcautomations.automation.engine.ExecutionStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface TagDao {
    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE")
    suspend fun all(): List<TagEntity>

    @Query("SELECT * FROM tags WHERE id = :id")
    suspend fun get(id: String): TagEntity?

    @Query("SELECT * FROM tags WHERE id = :id")
    fun observe(id: String): Flow<TagEntity?>

    @Query("SELECT * FROM tags WHERE uid = :uid AND recognition = 'UID' LIMIT 1")
    suspend fun findByUid(uid: String): TagEntity?

    @Query("SELECT * FROM tags WHERE uid = :uid LIMIT 1")
    suspend fun findAnyByUid(uid: String): TagEntity?

    @Upsert suspend fun upsert(tag: TagEntity)

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE tags SET cycleIndex = :index, updatedAt = :now WHERE id = :id")
    suspend fun setCycle(id: String, index: Int, now: Long = System.currentTimeMillis())

    @Query("UPDATE tags SET lastSeenAt = :now WHERE id = :id")
    suspend fun touch(id: String, now: Long = System.currentTimeMillis())
}

@Dao
interface AutomationDao {
    @Query("SELECT * FROM automations ORDER BY favorite DESC, name COLLATE NOCASE")
    fun observeAll(): Flow<List<AutomationEntity>>

    @Query("SELECT * FROM automations ORDER BY name COLLATE NOCASE")
    suspend fun all(): List<AutomationEntity>

    @Query("SELECT * FROM automations WHERE id = :id")
    suspend fun get(id: String): AutomationEntity?

    @Query("SELECT * FROM automations WHERE id = :id")
    fun observe(id: String): Flow<AutomationEntity?>

    @Upsert suspend fun upsert(a: AutomationEntity)

    @Query("DELETE FROM automations WHERE id = :id")
    suspend fun delete(id: String)

    @Query("UPDATE automations SET lastRunAt = :at, lastStatus = :status, lastMessage = :message WHERE id = :id")
    suspend fun setLastRun(id: String, at: Long, status: ExecutionStatus, message: String)
}

@Dao
interface TriggerDao {
    @Query("SELECT * FROM triggers")
    fun observeAll(): Flow<List<TriggerEntity>>

    @Query("SELECT * FROM triggers WHERE automationId = :automationId ORDER BY sortOrder")
    suspend fun forAutomation(automationId: String): List<TriggerEntity>

    @Query("SELECT * FROM triggers WHERE tagId = :tagId AND type = 'NFC_TAG' ORDER BY sortOrder")
    suspend fun forTag(tagId: String): List<TriggerEntity>

    @Query("SELECT * FROM triggers WHERE type = :type AND enabled = 1")
    suspend fun ofType(type: TriggerType): List<TriggerEntity>

    @Upsert suspend fun upsert(t: TriggerEntity)
    @Upsert suspend fun upsertAll(t: List<TriggerEntity>)

    @Query("DELETE FROM triggers WHERE id = :id")
    suspend fun delete(id: String)

    @Query("DELETE FROM triggers WHERE automationId = :automationId")
    suspend fun deleteForAutomation(automationId: String)

    @Query("DELETE FROM triggers WHERE tagId = :tagId")
    suspend fun deleteForTag(tagId: String)

    @Transaction
    suspend fun replaceForAutomation(automationId: String, triggers: List<TriggerEntity>) {
        deleteForAutomation(automationId)
        upsertAll(triggers)
    }

    @Transaction
    suspend fun replaceTagLinks(tagId: String, triggers: List<TriggerEntity>) {
        deleteNfcForTag(tagId)
        upsertAll(triggers)
    }

    @Query("DELETE FROM triggers WHERE tagId = :tagId AND type = 'NFC_TAG'")
    suspend fun deleteNfcForTag(tagId: String)
}

@Dao
interface ExecutionDao {
    @Query("SELECT * FROM executions ORDER BY startedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<ExecutionEntity>>

    @Query("SELECT * FROM executions WHERE automationId = :automationId ORDER BY startedAt DESC LIMIT :limit")
    fun observeForAutomation(automationId: String, limit: Int): Flow<List<ExecutionEntity>>

    @Query("SELECT * FROM executions WHERE id = :id")
    fun observe(id: String): Flow<ExecutionEntity?>

    @Query("SELECT * FROM executions WHERE id = :id")
    suspend fun get(id: String): ExecutionEntity?

    @Query("SELECT * FROM execution_logs WHERE executionId = :id ORDER BY ts, seq")
    fun observeLogs(id: String): Flow<List<ExecutionLogEntity>>

    @Query("SELECT * FROM execution_logs WHERE executionId = :id ORDER BY ts, seq")
    suspend fun logs(id: String): List<ExecutionLogEntity>

    @Query("SELECT * FROM executions ORDER BY startedAt DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<ExecutionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(e: ExecutionEntity)
    @Insert suspend fun insertLog(l: ExecutionLogEntity)

    @Query("UPDATE executions SET status = :status WHERE id = :id")
    suspend fun setStatus(id: String, status: ExecutionStatus)

    @Query("UPDATE executions SET status = :status, endedAt = :endedAt, message = :message WHERE id = :id")
    suspend fun finish(id: String, status: ExecutionStatus, endedAt: Long, message: String)

    @Query("SELECT MAX(startedAt) FROM executions WHERE automationId = :automationId")
    suspend fun lastStart(automationId: String): Long?

    /** Execuções que ficaram "em andamento" quando o processo foi encerrado. */
    @Query("UPDATE executions SET status = 'INTERRUPTED', endedAt = :now, message = 'Interrompida pelo sistema (processo encerrado)' WHERE status IN ('PENDING','RUNNING','WAITING','WAITING_USER','PAUSED')")
    suspend fun markInterrupted(now: Long): Int

    @Query("SELECT COUNT(*) FROM executions WHERE status = 'FAILED' AND startedAt > :since")
    fun observeFailuresSince(since: Long): Flow<Int>

    @Query("DELETE FROM execution_logs")
    suspend fun clearLogs()

    @Query("DELETE FROM executions")
    suspend fun clearExecutions()

    @Query("DELETE FROM execution_logs WHERE executionId IN (SELECT id FROM executions WHERE startedAt < :before)")
    suspend fun deleteLogsBefore(before: Long)

    @Query("DELETE FROM executions WHERE startedAt < :before")
    suspend fun deleteBefore(before: Long)
}

@Dao
interface VariableDao {
    @Query("SELECT * FROM variables ORDER BY name")
    fun observeAll(): Flow<List<VariableEntity>>

    @Query("SELECT * FROM variables")
    suspend fun all(): List<VariableEntity>

    @Upsert suspend fun upsert(v: VariableEntity)

    @Query("DELETE FROM variables WHERE name = :name")
    suspend fun delete(name: String)
}

@Dao
interface CredentialDao {
    @Query("SELECT * FROM credentials ORDER BY label")
    fun observeAll(): Flow<List<CredentialEntity>>

    @Query("SELECT * FROM credentials ORDER BY label")
    suspend fun all(): List<CredentialEntity>

    @Query("SELECT * FROM credentials WHERE id = :id")
    suspend fun get(id: String): CredentialEntity?

    @Upsert suspend fun upsert(c: CredentialEntity)

    @Query("DELETE FROM credentials WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<CategoryEntity>>

    @Upsert suspend fun upsert(c: CategoryEntity)

    @Delete suspend fun delete(c: CategoryEntity)
}

@Dao
interface WebAppDao {
    @Query("SELECT * FROM webapps ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<WebAppEntity>>

    @Query("SELECT * FROM webapps ORDER BY name COLLATE NOCASE")
    suspend fun all(): List<WebAppEntity>

    @Query("SELECT * FROM webapps WHERE id = :id")
    suspend fun get(id: String): WebAppEntity?

    @Upsert suspend fun upsert(w: WebAppEntity)

    @Query("DELETE FROM webapps WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface TimerDao {
    @Query("SELECT * FROM timers WHERE state IN ('RUNNING','PAUSED') ORDER BY startedAt")
    fun observeActive(): Flow<List<TimerEntity>>

    @Query("SELECT * FROM timers WHERE state IN ('RUNNING','PAUSED')")
    suspend fun active(): List<TimerEntity>

    @Query("SELECT * FROM timers WHERE id = :id")
    suspend fun get(id: String): TimerEntity?

    @Query("SELECT * FROM timers WHERE name = :name AND state IN ('RUNNING','PAUSED') ORDER BY startedAt DESC LIMIT 1")
    suspend fun activeByName(name: String): TimerEntity?

    @Upsert suspend fun upsert(t: TimerEntity)

    @Query("DELETE FROM timers WHERE state IN ('FINISHED','CANCELLED') AND startedAt < :before")
    suspend fun purge(before: Long)
}

@Database(
    entities = [
        TagEntity::class, AutomationEntity::class, TriggerEntity::class,
        ExecutionEntity::class, ExecutionLogEntity::class, VariableEntity::class,
        CredentialEntity::class, CategoryEntity::class, WebAppEntity::class, TimerEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun tags(): TagDao
    abstract fun automations(): AutomationDao
    abstract fun triggers(): TriggerDao
    abstract fun executions(): ExecutionDao
    abstract fun variables(): VariableDao
    abstract fun credentials(): CredentialDao
    abstract fun categories(): CategoryDao
    abstract fun webApps(): WebAppDao
    abstract fun timers(): TimerDao

    companion object {
        /** Migrações futuras são adicionadas aqui (nunca destrutivas). */
        val MIGRATIONS = arrayOf<androidx.room.migration.Migration>()

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "nfc_automations.db")
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
