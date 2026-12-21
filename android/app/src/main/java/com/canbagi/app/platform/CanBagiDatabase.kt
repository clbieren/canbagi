package com.canbagi.app.platform

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.canbagi.app.domain.LocalStore
import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStoreConfig
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.core.UpsertResult
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Entity(tableName = "messages")
data class MessageEntity(
    @PrimaryKey val recordKey: String,
    val messageIdHex: String?,
    val kisaIdHex: String,
    val seq: Int,
    val ageMinutes: Int,
    val batteryPercent: Int?,
    val payloadBytes: ByteArray,
    val trustPriority: Int,
    val isTombstone: Boolean,
    val firstSeenMs: Long,
    val lastUpdatedMs: Long,
    val sightingCount: Int,
    val uploadedToServer: Boolean,
    val hopCount: Int = 0,
    val carrierIdHash: String? = null,
    val relayedReceivedMs: Long? = null
)

@Entity(tableName = "sightings")
data class SightingEntity(
    @PrimaryKey val sightingId: String,
    val canonicalBytes: ByteArray,
    val createdMs: Long
)

@Entity(tableName = "outbox")
data class OutboxEntity(
    @PrimaryKey val itemKey: String,
    val retryCount: Int,
    val nextAttemptMs: Long
)

@Entity(tableName = "acks")
data class AckEntity(
    @PrimaryKey val itemKey: String,
    val ackedAtMs: Long
)

@Dao
interface CanBagiDao {
    @Query("SELECT * FROM messages")
    fun getAllMessages(): List<MessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun upsertMessage(entity: MessageEntity)

    @Query("DELETE FROM messages WHERE recordKey = :key")
    fun deleteMessage(key: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertSighting(entity: SightingEntity)

    @Query("SELECT sightingId FROM sightings")
    fun getSightingIds(): List<String>

    @Query("DELETE FROM sightings WHERE createdMs < :cutoffMs")
    fun deleteSightingsOlderThan(cutoffMs: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertOutbox(entity: OutboxEntity)

    @Query("DELETE FROM outbox WHERE itemKey = :key")
    fun deleteOutbox(key: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAck(entity: AckEntity)

    @Query("SELECT COUNT(*) FROM acks WHERE itemKey = :key")
    fun countAck(key: String): Int
}

@Database(
    entities = [MessageEntity::class, SightingEntity::class, OutboxEntity::class, AckEntity::class],
    version = 2,
    exportSchema = true
)
abstract class CanBagiDatabase : RoomDatabase() {
    abstract fun dao(): CanBagiDao

    companion object {
        const val DB_NAME = "canbagi_encrypted.db"

        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE messages ADD COLUMN hopCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN carrierIdHash TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN relayedReceivedMs INTEGER")
            }
        }

        fun openEncrypted(context: Context): CanBagiDatabase {
            System.loadLibrary("sqlcipher")
            val passphrase = KeystoreDbKeyWrapper.getOrCreatePassphrase(context)
            val factory = SupportOpenHelperFactory(passphrase)
            return Room.databaseBuilder(context.applicationContext, CanBagiDatabase::class.java, DB_NAME)
                .addMigrations(MIGRATION_1_2)
                .allowMainThreadQueries()
                .openHelperFactory(factory)
                .build()
        }
    }
}

/**
 * Faz 2 B3 — Room + SQLCipher [LocalStore] uygulaması (CİHAZ TESTİ BEKLİYOR).
 * Tekilleştirme, TTL ve kapasite çıkarma kurallarını :core [InMemoryMessageStore] ile birebir paylaşır.
 */
class RoomSqlCipherLocalStore(
    private val db: CanBagiDatabase,
    config: MessageStoreConfig = MessageStoreConfig(),
    private val writeExecutor: java.util.concurrent.Executor = java.util.concurrent.Executors.newSingleThreadExecutor()
) : LocalStore {

    private val dao = db.dao()
    private val ttlMs = config.ttlMs
    private val policyDelegate = InMemoryMessageStore(config)

    init {
        // Başlangıçta mevcut kayıtları bellek içi politika indeksine yükle
        for (e in dao.getAllMessages()) {
            policyDelegate.upsert(
                StoredMessageRecord(
                    key = e.recordKey,
                    messageIdHex = e.messageIdHex,
                    kisaIdHex = e.kisaIdHex,
                    seq = e.seq,
                    ageMinutes = e.ageMinutes,
                    batteryPercent = e.batteryPercent,
                    payloadBytes = e.payloadBytes,
                    trustLevel = if (e.trustPriority >= TrustLevel.HIGH_REGISTERED.priority) TrustLevel.HIGH_REGISTERED else TrustLevel.LOW_UNREGISTERED,
                    isTombstone = e.isTombstone,
                    firstSeenMs = e.firstSeenMs,
                    lastUpdatedMs = e.lastUpdatedMs,
                    sightingCount = e.sightingCount,
                    uploadedToServer = e.uploadedToServer,
                    hopCount = e.hopCount,
                    carrierIdHash = e.carrierIdHash,
                    relayedReceivedMs = e.relayedReceivedMs
                ),
                nowMs = e.lastUpdatedMs
            )
        }
    }

    override fun upsert(record: StoredMessageRecord, nowMs: Long): UpsertResult {
        val result = policyDelegate.upsert(record, nowMs)
        if (result == UpsertResult.INSERTED || result == UpsertResult.UPDATED_NEWER_SEQ) {
            policyDelegate.findByKey(record.key)?.let { saved ->
                val entity = saved.toEntity()
                writeExecutor.execute {
                    runCatching {
                        dao.upsertMessage(entity)
                        dao.insertOutbox(OutboxEntity(entity.recordKey, retryCount = 0, nextAttemptMs = nowMs))
                    }
                }
            }
        }
        return result
    }

    override fun findByKey(key: String): StoredMessageRecord? = policyDelegate.findByKey(key)
    override fun allRecords(): List<StoredMessageRecord> = policyDelegate.allRecords()

    override fun pruneExpired(nowMs: Long): Int {
        val before = policyDelegate.allRecords().map { it.key }.toSet()
        val count = policyDelegate.pruneExpired(nowMs)
        val removed = if (count > 0) {
            (before - policyDelegate.allRecords().map { it.key }.toSet()).toList()
        } else {
            emptyList()
        }
        val sightingCutoffMs = nowMs - ttlMs
        writeExecutor.execute {
            runCatching {
                for (removedKey in removed) {
                    dao.deleteMessage(removedKey)
                    dao.deleteOutbox(removedKey)
                }
                dao.deleteSightingsOlderThan(sightingCutoffMs)
            }
        }
        return count
    }

    override fun markUploaded(key: String): Boolean {
        val ok = policyDelegate.markUploaded(key)
        if (ok) {
            val entity = policyDelegate.findByKey(key)?.toEntity()
            writeExecutor.execute {
                runCatching {
                    entity?.let { dao.upsertMessage(it) }
                    dao.deleteOutbox(key)
                }
            }
        }
        return ok
    }

    override fun count(): Int = policyDelegate.count()
    override fun totalPayloadBytes(): Long = policyDelegate.totalPayloadBytes()

    override fun saveSighting(sightingId: String, canonicalBytes: ByteArray, createdMs: Long) {
        val copy = canonicalBytes.copyOf()
        writeExecutor.execute {
            runCatching { dao.insertSighting(SightingEntity(sightingId, copy, createdMs)) }
        }
    }

    override fun pendingSightingIds(): List<String> = dao.getSightingIds()

    override fun recordServerAck(itemKey: String, ackedAtMs: Long) {
        writeExecutor.execute {
            runCatching {
                dao.insertAck(AckEntity(itemKey, ackedAtMs))
                dao.deleteOutbox(itemKey)
            }
        }
    }

    override fun isAcked(itemKey: String): Boolean = dao.countAck(itemKey) > 0

    private fun StoredMessageRecord.toEntity() = MessageEntity(
        recordKey = key,
        messageIdHex = messageIdHex,
        kisaIdHex = kisaIdHex,
        seq = seq,
        ageMinutes = ageMinutes,
        batteryPercent = batteryPercent,
        payloadBytes = payloadBytes,
        trustPriority = trustLevel.priority,
        isTombstone = isTombstone,
        firstSeenMs = firstSeenMs,
        lastUpdatedMs = lastUpdatedMs,
        sightingCount = sightingCount,
        uploadedToServer = uploadedToServer,
        hopCount = hopCount,
        carrierIdHash = carrierIdHash,
        relayedReceivedMs = relayedReceivedMs
    )
}
