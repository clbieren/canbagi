package com.canbagi.server.retention

import com.canbagi.server.config.RetentionConfig
import javax.sql.DataSource

data class RetentionRunResult(
    val anonymizedMessageCount: Int,
    val deletedMessageCount: Int,
    val deletedSightingCount: Int,
    val anonymizedUnresolvedSightingCount: Int = 0,
    val deletedUnresolvedSightingCount: Int = 0
)

/**
 * Faz 4.1 A5 (ADR-016 — KVKK saklama süresi hukuki görüş bekliyor, değerler "başlangıç hipotezi"):
 * - Kapanmış olaylardaki konum verilerini [RetentionConfig.anonymizeClosedAfterDays] gün sonra anonimleştirir (geom = NULL).
 * - [RetentionConfig.deleteClosedAfterDays] gün sonra kapanmış kayıtları kalıcı siler.
 * - audit_log tablosu KESİNLİKLE silme/anonimleştirme kapsamı DIŞINDADIR (append-only) ve koordinat içermez.
 * - Tamamen idempotenttir; tekrar çalıştırıldığında 0 ek etki üretir.
 */
class RetentionJob(
    private val ds: DataSource,
    private val config: RetentionConfig = RetentionConfig()
) {
    fun runOnce(nowEpochSec: Long): RetentionRunResult {
        val anonymizeCutoff = nowEpochSec - (config.anonymizeClosedAfterDays.toLong() * 86_400L)
        val deleteCutoff = nowEpochSec - (config.deleteClosedAfterDays.toLong() * 86_400L)

        var anonymized = 0
        var deletedMessages = 0
        var deletedSightings = 0
        var anonymizedUnresolved = 0
        var deletedUnresolved = 0

        ds.connection.use { conn ->
            conn.autoCommit = false
            try {
                // 1) Kapanmış olaylarda 30+ gün (config) eski konum izlerini anonimleştir (geom = NULL)
                conn.prepareStatement(
                    """
                    UPDATE sos_messages
                    SET geom = NULL
                    WHERE geom IS NOT NULL
                      AND reconstructed_epoch_sec <= ?
                      AND (
                          is_tombstone = TRUE
                          OR EXISTS (
                              SELECT 1 FROM incidents i
                              WHERE i.incident_id = 'inc-' || LOWER(sos_messages.device_id_hex)
                                AND i.status IN ('kapatıldı', 'kurtarıldı', 'boş')
                                AND i.updated_at_epoch_sec <= ?
                          )
                      )
                    """.trimIndent()
                ).use { ps ->
                    ps.setLong(1, anonymizeCutoff)
                    ps.setLong(2, anonymizeCutoff)
                    anonymized = ps.executeUpdate()
                }

                // 2) 180+ gün (config) eski kapanmış sighting ve mesaj kayıtlarını sil (audit_log HARİÇ!)
                conn.prepareStatement(
                    """
                    DELETE FROM sightings
                    WHERE reconstructed_epoch_sec <= ?
                      AND (
                          target_message_id_hex IS NULL
                          OR NOT EXISTS (
                              SELECT 1 FROM sos_messages m
                              WHERE m.message_id_hex = sightings.target_message_id_hex
                                AND m.reconstructed_epoch_sec > ?
                          )
                      )
                    """.trimIndent()
                ).use { ps ->
                    ps.setLong(1, deleteCutoff)
                    ps.setLong(2, deleteCutoff)
                    deletedSightings = ps.executeUpdate()
                }

                conn.prepareStatement(
                    """
                    DELETE FROM sos_messages
                    WHERE reconstructed_epoch_sec <= ?
                      AND (
                          is_tombstone = TRUE
                          OR EXISTS (
                              SELECT 1 FROM incidents i
                              WHERE i.incident_id = 'inc-' || LOWER(sos_messages.device_id_hex)
                                AND i.status IN ('kapatıldı', 'kurtarıldı', 'boş')
                                AND i.updated_at_epoch_sec <= ?
                          )
                      )
                    """.trimIndent()
                ).use { ps ->
                    ps.setLong(1, deleteCutoff)
                    ps.setLong(2, deleteCutoff)
                    deletedMessages = ps.executeUpdate()
                }

                conn.prepareStatement(
                    """
                    UPDATE unresolved_sightings
                    SET observer_geom = NULL, claimed_lat = NULL, claimed_lon = NULL
                    WHERE reconstructed_epoch_sec <= ?
                      AND (observer_geom IS NOT NULL OR claimed_lat IS NOT NULL OR claimed_lon IS NOT NULL)
                    """.trimIndent()
                ).use { ps ->
                    ps.setLong(1, anonymizeCutoff)
                    anonymizedUnresolved = ps.executeUpdate()
                }

                conn.prepareStatement(
                    """
                    DELETE FROM unresolved_sightings
                    WHERE reconstructed_epoch_sec <= ?
                    """.trimIndent()
                ).use { ps ->
                    ps.setLong(1, deleteCutoff)
                    deletedUnresolved = ps.executeUpdate()
                }

                conn.commit()
            } catch (e: Exception) {
                conn.rollback()
                throw e
            }
        }
        return RetentionRunResult(
            anonymizedMessageCount = anonymized,
            deletedMessageCount = deletedMessages,
            deletedSightingCount = deletedSightings,
            anonymizedUnresolvedSightingCount = anonymizedUnresolved,
            deletedUnresolvedSightingCount = deletedUnresolved
        )
    }
}
