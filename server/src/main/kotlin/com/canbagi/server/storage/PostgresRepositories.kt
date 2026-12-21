package com.canbagi.server.storage

import com.canbagi.server.auth.OperatorUserAccount
import com.canbagi.server.auth.OperatorUserRepository
import com.canbagi.server.clustering.GeoClusterPoint
import com.canbagi.server.clustering.PointClusterer
import com.canbagi.server.model.AuditLogEntry
import com.canbagi.server.model.OperatorRole
import com.canbagi.server.model.RegisteredDevice
import com.canbagi.server.model.SignedAckDto
import com.canbagi.server.model.StoredSighting
import com.canbagi.server.model.StoredSosMessage
import com.canbagi.server.model.UnresolvedSighting
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import java.sql.Types
import javax.sql.DataSource
import kotlin.math.cos

object PostgresDatabaseFactory {
    fun createDataSource(jdbcUrl: String, username: String, password: String): HikariDataSource {
        val cfg = HikariConfig().apply {
            this.jdbcUrl = jdbcUrl
            this.username = username
            this.password = password
            maximumPoolSize = 8
        }
        return HikariDataSource(cfg)
    }

    fun migrate(dataSource: DataSource, targetVersion: String? = null) {
        val cfg = Flyway.configure()
            .dataSource(dataSource)
            .locations("classpath:db/migration")
        if (targetVersion != null) {
            cfg.target(targetVersion)
        }
        cfg.load().migrate()
    }
}

class PostgresDeviceRepository(private val ds: DataSource) : DeviceRepository {
    override fun save(device: RegisteredDevice) {
        ds.connection.use { conn ->
            conn.autoCommit = false
            try {
                conn.prepareStatement(
                    """
                    INSERT INTO devices (device_id_hex, alt_device_id_hex, public_key_x509, public_key_compressed_33, platform, app_version, registered_at_epoch_sec)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (device_id_hex) DO UPDATE SET
                        alt_device_id_hex = EXCLUDED.alt_device_id_hex,
                        public_key_x509 = EXCLUDED.public_key_x509,
                        public_key_compressed_33 = EXCLUDED.public_key_compressed_33,
                        platform = EXCLUDED.platform,
                        app_version = EXCLUDED.app_version,
                        registered_at_epoch_sec = EXCLUDED.registered_at_epoch_sec
                    """.trimIndent()
                ).use { ps ->
                    ps.setString(1, device.deviceIdHex.lowercase())
                    ps.setString(2, device.altDeviceIdHex?.lowercase())
                    ps.setBytes(3, device.publicKeyX509)
                    ps.setBytes(4, device.publicKeyCompressed33)
                    ps.setString(5, device.platform)
                    ps.setString(6, device.appVersion)
                    ps.setLong(7, device.registeredAtEpochSec)
                    ps.executeUpdate()
                }
                conn.prepareStatement(
                    """
                    INSERT INTO device_keys (device_id_hex, wrapped_k_cihaz, key_version, updated_at_epoch_sec)
                    VALUES (?, ?, ?, ?)
                    ON CONFLICT (device_id_hex) DO UPDATE SET
                        wrapped_k_cihaz = EXCLUDED.wrapped_k_cihaz,
                        key_version = EXCLUDED.key_version,
                        updated_at_epoch_sec = EXCLUDED.updated_at_epoch_sec
                    """.trimIndent()
                ).use { ps ->
                    ps.setString(1, device.deviceIdHex.lowercase())
                    ps.setBytes(2, device.wrappedKCihaz)
                    ps.setString(3, device.keyVersion)
                    ps.setLong(4, device.registeredAtEpochSec)
                    ps.executeUpdate()
                }
                conn.commit()
            } catch (e: Exception) {
                conn.rollback()
                throw e
            }
        }
    }

    override fun findByDeviceId(deviceIdHex: String): RegisteredDevice? {
        val id = deviceIdHex.lowercase()
        ds.connection.use { conn ->
            conn.prepareStatement(
                """
                SELECT d.device_id_hex, d.alt_device_id_hex, d.public_key_x509, d.public_key_compressed_33,
                       k.wrapped_k_cihaz, k.key_version, d.platform, d.app_version, d.registered_at_epoch_sec
                FROM devices d
                JOIN device_keys k ON d.device_id_hex = k.device_id_hex
                WHERE d.device_id_hex = ? OR d.alt_device_id_hex = ?
                LIMIT 1
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, id)
                ps.setString(2, id)
                ps.executeQuery().use { rs ->
                    if (!rs.next()) return null
                    return RegisteredDevice(
                        deviceIdHex = rs.getString(1),
                        altDeviceIdHex = rs.getString(2),
                        publicKeyX509 = rs.getBytes(3),
                        publicKeyCompressed33 = rs.getBytes(4),
                        wrappedKCihaz = rs.getBytes(5),
                        keyVersion = rs.getString(6),
                        platform = rs.getString(7),
                        appVersion = rs.getString(8),
                        registeredAtEpochSec = rs.getLong(9)
                    )
                }
            }
        }
    }

    override fun count(): Int = ds.connection.use { conn ->
        conn.createStatement().use { st ->
            st.executeQuery("SELECT COUNT(*) FROM devices").use { rs ->
                if (rs.next()) rs.getInt(1) else 0
            }
        }
    }
}

class PostgresSosMessageRepository(private val ds: DataSource) : SosMessageRepository {
    override fun insertIfAbsent(message: StoredSosMessage): Boolean {
        val dedupKey = if (message.kind == "full_packet") {
            "fp:${message.messageIdHex.lowercase()}:${message.seq}"
        } else {
            "mb:${message.kisaIdHex.lowercase()}:${message.seq}"
        }
        ds.connection.use { conn ->
            conn.prepareStatement(
                """
                INSERT INTO sos_messages (
                    id, dedup_key, kind, device_id_hex, message_id_hex, kisa_id_hex, seq, age_minutes,
                    created_epoch_hint_sec, received_at_epoch_sec, reconstructed_epoch_sec, geom,
                    is_coarse_location, people_count, battery_percent, accuracy_meters,
                    is_tombstone, is_unregistered, is_mock_location, is_auto_triggered,
                    has_inconsistent_sighting, signature_valid, trust_score, trust_level, trust_reasons, raw_bytes
                ) VALUES (
                    ?, ?, ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, CASE WHEN ? IS NOT NULL AND ? IS NOT NULL THEN ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography ELSE NULL END,
                    ?, ?, ?, ?,
                    ?, ?, ?, ?,
                    ?, ?, ?, ?, ?, ?
                )
                ON CONFLICT (dedup_key) DO NOTHING
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, message.id)
                ps.setString(2, dedupKey)
                ps.setString(3, message.kind)
                ps.setString(4, message.deviceIdHex)
                ps.setString(5, message.messageIdHex)
                ps.setString(6, message.kisaIdHex)
                ps.setInt(7, message.seq)
                ps.setInt(8, message.ageMinutes)
                if (message.createdEpochHintSec != null) ps.setLong(9, message.createdEpochHintSec) else ps.setNull(9, Types.BIGINT)
                ps.setLong(10, message.receivedAtEpochSec)
                ps.setLong(11, message.reconstructedEpochSec)
                if (message.longitude != null && message.latitude != null) {
                    ps.setDouble(12, message.longitude)
                    ps.setDouble(13, message.latitude)
                    ps.setDouble(14, message.longitude)
                    ps.setDouble(15, message.latitude)
                } else {
                    ps.setNull(12, Types.DOUBLE)
                    ps.setNull(13, Types.DOUBLE)
                    ps.setNull(14, Types.DOUBLE)
                    ps.setNull(15, Types.DOUBLE)
                }
                ps.setBoolean(16, message.isCoarseLocation)
                if (message.peopleCount != null) ps.setInt(17, message.peopleCount) else ps.setNull(17, Types.INTEGER)
                if (message.batteryPercent != null) ps.setInt(18, message.batteryPercent) else ps.setNull(18, Types.INTEGER)
                if (message.accuracyMeters != null) ps.setInt(19, message.accuracyMeters) else ps.setNull(19, Types.INTEGER)
                ps.setBoolean(20, message.isTombstone)
                ps.setBoolean(21, message.isUnregistered)
                ps.setBoolean(22, message.isMockLocation)
                ps.setBoolean(23, message.isAutoTriggered)
                ps.setBoolean(24, message.hasInconsistentSighting)
                ps.setBoolean(25, message.signatureValid)
                ps.setInt(26, message.trustScore)
                ps.setString(27, message.trustLevel)
                ps.setString(28, message.trustReasons.joinToString("\n"))
                ps.setBytes(29, message.rawBytes)
                return ps.executeUpdate() > 0
            }
        }
    }

    override fun findByMessageId(messageIdHex: String): List<StoredSosMessage> =
        queryMessages("WHERE message_id_hex = ?", messageIdHex.lowercase())

    override fun findByKisaId(kisaIdHex: String): List<StoredSosMessage> =
        queryMessages("WHERE kisa_id_hex = ?", kisaIdHex.lowercase())

    override fun findAll(): List<StoredSosMessage> = queryMessages("", null)

    override fun updateTrustAndFlags(
        id: String,
        hasInconsistentSighting: Boolean,
        trustScore: Int,
        trustLevel: String,
        trustReasons: List<String>
    ) {
        ds.connection.use { conn ->
            conn.prepareStatement(
                "UPDATE sos_messages SET has_inconsistent_sighting=?, trust_score=?, trust_level=?, trust_reasons=? WHERE id=?"
            ).use { ps ->
                ps.setBoolean(1, hasInconsistentSighting)
                ps.setInt(2, trustScore)
                ps.setString(3, trustLevel)
                ps.setString(4, trustReasons.joinToString("\n"))
                ps.setString(5, id)
                ps.executeUpdate()
            }
        }
    }

    private fun queryMessages(whereClause: String, param: String?): List<StoredSosMessage> {
        val list = mutableListOf<StoredSosMessage>()
        ds.connection.use { conn ->
            conn.prepareStatement(
                """
                SELECT id, kind, device_id_hex, message_id_hex, kisa_id_hex, seq, age_minutes,
                       created_epoch_hint_sec, received_at_epoch_sec, reconstructed_epoch_sec,
                       ST_Y(geom::geometry), ST_X(geom::geometry),
                       is_coarse_location, people_count, battery_percent, accuracy_meters,
                       is_tombstone, is_unregistered, is_mock_location, is_auto_triggered,
                       has_inconsistent_sighting, signature_valid, trust_score, trust_level, trust_reasons, raw_bytes
                FROM sos_messages $whereClause
                """.trimIndent()
            ).use { ps ->
                if (param != null) ps.setString(1, param)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val hintObj = rs.getObject(8) as? Number
                        val latObj = rs.getObject(11) as? Number
                        val lonObj = rs.getObject(12) as? Number
                        val peopleObj = rs.getObject(14) as? Number
                        val batObj = rs.getObject(15) as? Number
                        val accObj = rs.getObject(16) as? Number
                        val reasonsRaw = rs.getString(25) ?: ""
                        list.add(
                            StoredSosMessage(
                                id = rs.getString(1),
                                kind = rs.getString(2),
                                deviceIdHex = rs.getString(3),
                                messageIdHex = rs.getString(4),
                                kisaIdHex = rs.getString(5),
                                seq = rs.getInt(6),
                                ageMinutes = rs.getInt(7),
                                createdEpochHintSec = hintObj?.toLong(),
                                receivedAtEpochSec = rs.getLong(9),
                                reconstructedEpochSec = rs.getLong(10),
                                latitude = latObj?.toDouble(),
                                longitude = lonObj?.toDouble(),
                                isCoarseLocation = rs.getBoolean(13),
                                peopleCount = peopleObj?.toInt(),
                                batteryPercent = batObj?.toInt(),
                                accuracyMeters = accObj?.toInt(),
                                isTombstone = rs.getBoolean(17),
                                isUnregistered = rs.getBoolean(18),
                                isMockLocation = rs.getBoolean(19),
                                isAutoTriggered = rs.getBoolean(20),
                                hasInconsistentSighting = rs.getBoolean(21),
                                signatureValid = rs.getBoolean(22),
                                trustScore = rs.getInt(23),
                                trustLevel = rs.getString(24),
                                trustReasons = if (reasonsRaw.isBlank()) emptyList() else reasonsRaw.split("\n"),
                                rawBytes = rs.getBytes(26)
                            )
                        )
                    }
                }
            }
        }
        return list
    }
}

class PostgresSightingRepository(private val ds: DataSource) : SightingRepository {
    override fun insertIfAbsent(sighting: StoredSighting): Boolean {
        ds.connection.use { conn ->
            conn.prepareStatement(
                """
                INSERT INTO sightings (
                    id, dedup_key, observer_device_id_hex, target_message_id_hex, target_kisa_id_hex, target_seq,
                    rssi_avg_dbm, rssi_max_dbm, sample_count, observer_geom, observation_age_min,
                    received_at_epoch_sec, reconstructed_epoch_sec, inconsistent_with_target, raw_bytes
                ) VALUES (
                    ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, CASE WHEN ? IS NOT NULL AND ? IS NOT NULL THEN ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography ELSE NULL END, ?,
                    ?, ?, ?, ?
                )
                ON CONFLICT (dedup_key) DO NOTHING
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, sighting.id)
                ps.setString(2, sighting.dedupKey)
                ps.setString(3, sighting.observerDeviceIdHex)
                ps.setString(4, sighting.targetMessageIdHex)
                ps.setString(5, sighting.targetKisaIdHex)
                if (sighting.targetSeq != null) ps.setInt(6, sighting.targetSeq) else ps.setNull(6, Types.INTEGER)
                ps.setInt(7, sighting.rssiAvgDbm)
                ps.setInt(8, sighting.rssiMaxDbm)
                ps.setInt(9, sighting.sampleCount)
                if (sighting.observerLon != null && sighting.observerLat != null) {
                    ps.setDouble(10, sighting.observerLon)
                    ps.setDouble(11, sighting.observerLat)
                    ps.setDouble(12, sighting.observerLon)
                    ps.setDouble(13, sighting.observerLat)
                } else {
                    ps.setNull(10, Types.DOUBLE)
                    ps.setNull(11, Types.DOUBLE)
                    ps.setNull(12, Types.DOUBLE)
                    ps.setNull(13, Types.DOUBLE)
                }
                ps.setInt(14, sighting.observationAgeMin)
                ps.setLong(15, sighting.receivedAtEpochSec)
                ps.setLong(16, sighting.reconstructedEpochSec)
                ps.setBoolean(17, sighting.inconsistentWithTarget)
                ps.setBytes(18, sighting.rawBytes)
                return ps.executeUpdate() > 0
            }
        }
    }

    override fun findForTarget(messageIdHex: String?, kisaIdHex: String?): List<StoredSighting> {
        val list = mutableListOf<StoredSighting>()
        ds.connection.use { conn ->
            conn.prepareStatement(
                """
                SELECT id, dedup_key, observer_device_id_hex, target_message_id_hex, target_kisa_id_hex, target_seq,
                       rssi_avg_dbm, rssi_max_dbm, sample_count, ST_Y(observer_geom::geometry), ST_X(observer_geom::geometry),
                       observation_age_min, received_at_epoch_sec, reconstructed_epoch_sec, inconsistent_with_target, raw_bytes
                FROM sightings
                WHERE (? IS NOT NULL AND target_message_id_hex = ?)
                   OR (? IS NOT NULL AND target_kisa_id_hex = ?)
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, messageIdHex?.lowercase())
                ps.setString(2, messageIdHex?.lowercase())
                ps.setString(3, kisaIdHex?.lowercase())
                ps.setString(4, kisaIdHex?.lowercase())
                ps.executeQuery().use { rs ->
                    while (rs.next()) list.add(mapSighting(rs))
                }
            }
        }
        return list
    }

    override fun findAll(): List<StoredSighting> {
        val list = mutableListOf<StoredSighting>()
        ds.connection.use { conn ->
            conn.createStatement().use { st ->
                st.executeQuery(
                    """
                    SELECT id, dedup_key, observer_device_id_hex, target_message_id_hex, target_kisa_id_hex, target_seq,
                           rssi_avg_dbm, rssi_max_dbm, sample_count, ST_Y(observer_geom::geometry), ST_X(observer_geom::geometry),
                           observation_age_min, received_at_epoch_sec, reconstructed_epoch_sec, inconsistent_with_target, raw_bytes
                    FROM sightings
                    """.trimIndent()
                ).use { rs ->
                    while (rs.next()) list.add(mapSighting(rs))
                }
            }
        }
        return list
    }

    private fun mapSighting(rs: java.sql.ResultSet): StoredSighting = StoredSighting(
        id = rs.getString(1),
        dedupKey = rs.getString(2),
        observerDeviceIdHex = rs.getString(3),
        targetMessageIdHex = rs.getString(4),
        targetKisaIdHex = rs.getString(5),
        targetSeq = (rs.getObject(6) as? Number)?.toInt(),
        rssiAvgDbm = rs.getInt(7),
        rssiMaxDbm = rs.getInt(8),
        sampleCount = rs.getInt(9),
        observerLat = (rs.getObject(10) as? Number)?.toDouble(),
        observerLon = (rs.getObject(11) as? Number)?.toDouble(),
        observationAgeMin = rs.getInt(12),
        receivedAtEpochSec = rs.getLong(13),
        reconstructedEpochSec = rs.getLong(14),
        inconsistentWithTarget = rs.getBoolean(15),
        rawBytes = rs.getBytes(16)
    )
}

class PostgresIncidentStatusRepository(private val ds: DataSource) : IncidentStatusRepository {
    override fun getStatus(incidentId: String): String = ds.connection.use { conn ->
        conn.prepareStatement("SELECT status FROM incidents WHERE incident_id = ?").use { ps ->
            ps.setString(1, incidentId)
            ps.executeQuery().use { rs ->
                if (rs.next()) rs.getString(1) else "aranıyor"
            }
        }
    }

    override fun setStatus(incidentId: String, status: String, updatedAtEpochSec: Long) {
        ds.connection.use { conn ->
            conn.prepareStatement(
                """
                INSERT INTO incidents (incident_id, status, updated_at_epoch_sec)
                VALUES (?, ?, ?)
                ON CONFLICT (incident_id) DO UPDATE SET
                    status = EXCLUDED.status,
                    updated_at_epoch_sec = EXCLUDED.updated_at_epoch_sec
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, incidentId)
                ps.setString(2, status)
                ps.setLong(3, updatedAtEpochSec)
                ps.executeUpdate()
            }
        }
    }
}

class PostgresAckRepository(private val ds: DataSource) : AckRepository {
    override fun save(ack: SignedAckDto) {
        ds.connection.use { conn ->
            conn.prepareStatement(
                """
                INSERT INTO acks (ack_id, target_id, issued_at_epoch_sec, signature_b64)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (ack_id) DO NOTHING
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, ack.ackId)
                ps.setString(2, ack.targetId)
                ps.setLong(3, ack.issuedAtEpochSec)
                ps.setString(4, ack.signatureB64)
                ps.executeUpdate()
            }
        }
    }

    override fun findSince(sinceEpochSec: Long): List<SignedAckDto> {
        val list = mutableListOf<SignedAckDto>()
        ds.connection.use { conn ->
            conn.prepareStatement(
                "SELECT ack_id, target_id, issued_at_epoch_sec, signature_b64 FROM acks WHERE issued_at_epoch_sec >= ? ORDER BY issued_at_epoch_sec ASC"
            ).use { ps ->
                ps.setLong(1, sinceEpochSec)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        list.add(SignedAckDto(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getString(4)))
                    }
                }
            }
        }
        return list
    }
}

class PostgresAuditLogRepository(private val ds: DataSource) : AuditLogRepository {
    override fun append(entry: AuditLogEntry) {
        ds.connection.use { conn ->
            conn.prepareStatement(
                """
                INSERT INTO audit_log (id, actor_id, actor_role, action, target_id, details, ip_address, created_at_epoch_sec)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, entry.id)
                ps.setString(2, entry.actorId)
                ps.setString(3, entry.actorRole)
                ps.setString(4, entry.action)
                ps.setString(5, entry.targetId)
                ps.setString(6, entry.details)
                ps.setString(7, entry.ipAddress)
                ps.setLong(8, entry.createdAtEpochSec)
                ps.executeUpdate()
            }
        }
    }

    override fun findAll(): List<AuditLogEntry> {
        val list = mutableListOf<AuditLogEntry>()
        ds.connection.use { conn ->
            conn.createStatement().use { st ->
                st.executeQuery(
                    "SELECT id, actor_id, actor_role, action, target_id, details, ip_address, created_at_epoch_sec FROM audit_log ORDER BY created_at_epoch_sec ASC"
                ).use { rs ->
                    while (rs.next()) {
                        list.add(
                            AuditLogEntry(
                                id = rs.getString(1),
                                actorId = rs.getString(2),
                                actorRole = rs.getString(3),
                                action = rs.getString(4),
                                targetId = rs.getString(5),
                                details = rs.getString(6),
                                ipAddress = rs.getString(7),
                                createdAtEpochSec = rs.getLong(8)
                            )
                        )
                    }
                }
            }
        }
        return list
    }
}

class PostgresUnresolvedSightingRepository(private val ds: DataSource) : UnresolvedSightingRepository {
    override fun insertIfAbsent(item: UnresolvedSighting): Boolean {
        ds.connection.use { conn ->
            conn.prepareStatement(
                """
                INSERT INTO unresolved_sightings (
                    id, dedup_key, observer_device_id_hex, target_kisa_id_hex, target_seq,
                    rssi_avg_dbm, rssi_max_dbm, sample_count, observer_geom, claimed_lat, claimed_lon,
                    observation_age_min, received_at_epoch_sec, reconstructed_epoch_sec, resolved_to_message_id, raw_bytes
                ) VALUES (
                    ?, ?, ?, ?, ?,
                    ?, ?, ?, CASE WHEN ? IS NOT NULL AND ? IS NOT NULL THEN ST_SetSRID(ST_MakePoint(?, ?), 4326)::geography ELSE NULL END, ?, ?,
                    ?, ?, ?, ?, ?
                )
                ON CONFLICT (dedup_key) DO NOTHING
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, item.id)
                ps.setString(2, item.dedupKey)
                ps.setString(3, item.observerDeviceIdHex)
                ps.setString(4, item.targetKisaIdHex.lowercase())
                ps.setInt(5, item.targetSeq)
                ps.setInt(6, item.rssiAvgDbm)
                ps.setInt(7, item.rssiMaxDbm)
                ps.setInt(8, item.sampleCount)
                if (item.observerLon != null && item.observerLat != null) {
                    ps.setDouble(9, item.observerLon)
                    ps.setDouble(10, item.observerLat)
                    ps.setDouble(11, item.observerLon)
                    ps.setDouble(12, item.observerLat)
                } else {
                    ps.setNull(9, Types.DOUBLE)
                    ps.setNull(10, Types.DOUBLE)
                    ps.setNull(11, Types.DOUBLE)
                    ps.setNull(12, Types.DOUBLE)
                }
                if (item.claimedLat != null) ps.setDouble(13, item.claimedLat) else ps.setNull(13, Types.DOUBLE)
                if (item.claimedLon != null) ps.setDouble(14, item.claimedLon) else ps.setNull(14, Types.DOUBLE)
                ps.setInt(15, item.observationAgeMin)
                ps.setLong(16, item.receivedAtEpochSec)
                ps.setLong(17, item.reconstructedEpochSec)
                ps.setString(18, item.resolvedToMessageId)
                ps.setBytes(19, item.rawBytes)
                return ps.executeUpdate() > 0
            }
        }
    }

    override fun findUnresolvedByKisaId(kisaIdHex: String): List<UnresolvedSighting> =
        query("WHERE resolved_to_message_id IS NULL AND target_kisa_id_hex = ?", kisaIdHex.lowercase())

    override fun findAllUnresolved(): List<UnresolvedSighting> =
        query("WHERE resolved_to_message_id IS NULL", null)

    override fun markResolved(ids: List<String>, messageIdHex: String) {
        if (ids.isEmpty()) return
        ds.connection.use { conn ->
            conn.prepareStatement("UPDATE unresolved_sightings SET resolved_to_message_id = ? WHERE id = ?").use { ps ->
                for (id in ids) {
                    ps.setString(1, messageIdHex)
                    ps.setString(2, id)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
        }
    }

    private fun query(where: String, param: String?): List<UnresolvedSighting> {
        val list = mutableListOf<UnresolvedSighting>()
        ds.connection.use { conn ->
            conn.prepareStatement(
                """
                SELECT id, dedup_key, observer_device_id_hex, target_kisa_id_hex, target_seq,
                       rssi_avg_dbm, rssi_max_dbm, sample_count,
                       ST_Y(observer_geom::geometry), ST_X(observer_geom::geometry),
                       claimed_lat, claimed_lon, observation_age_min,
                       received_at_epoch_sec, reconstructed_epoch_sec, resolved_to_message_id, raw_bytes
                FROM unresolved_sightings $where
                """.trimIndent()
            ).use { ps ->
                if (param != null) ps.setString(1, param)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        list.add(
                            UnresolvedSighting(
                                id = rs.getString(1),
                                dedupKey = rs.getString(2),
                                observerDeviceIdHex = rs.getString(3),
                                targetKisaIdHex = rs.getString(4),
                                targetSeq = rs.getInt(5),
                                rssiAvgDbm = rs.getInt(6),
                                rssiMaxDbm = rs.getInt(7),
                                sampleCount = rs.getInt(8),
                                observerLat = (rs.getObject(9) as? Number)?.toDouble(),
                                observerLon = (rs.getObject(10) as? Number)?.toDouble(),
                                claimedLat = (rs.getObject(11) as? Number)?.toDouble(),
                                claimedLon = (rs.getObject(12) as? Number)?.toDouble(),
                                observationAgeMin = rs.getInt(13),
                                receivedAtEpochSec = rs.getLong(14),
                                reconstructedEpochSec = rs.getLong(15),
                                resolvedToMessageId = rs.getString(16),
                                rawBytes = rs.getBytes(17)
                            )
                        )
                    }
                }
            }
        }
        return list
    }
}

/**
 * Faz 3 B5 — Gerçek PostGIS ST_ClusterDBSCAN kümeleyicisi.
 * Ortalama enlemdeki Web Mercator (EPSG:3857) ölçek çarpanı (1 / cos(lat)) ile
 * metre cinsinden Haversine mesafesine birebir hizalı DBSCAN çalıştırır.
 */
class PostGisDbscanClusterer(private val ds: DataSource) : PointClusterer {
    override fun cluster(points: List<GeoClusterPoint>, epsMeters: Double, minPoints: Int): Map<String, Int?> {
        if (points.isEmpty()) return emptyMap()
        val meanLatRad = Math.toRadians(points.map { it.latitude }.average())
        val mercatorEps = epsMeters / cos(meanLatRad).coerceAtLeast(0.1)

        val placeholders = points.joinToString(",") { "(?, ?, ?)" }
        val sql = """
            WITH pts(id, lon, lat) AS (VALUES $placeholders)
            SELECT id,
                   ST_ClusterDBSCAN(
                       ST_Transform(ST_SetSRID(ST_MakePoint(lon::double precision, lat::double precision), 4326), 3857),
                       eps := ?,
                       minpoints := ?
                   ) OVER () AS cid
            FROM pts
            ORDER BY id
        """.trimIndent()

        val result = LinkedHashMap<String, Int?>()
        ds.connection.use { conn ->
            conn.prepareStatement(sql).use { ps ->
                var idx = 1
                for (p in points.sortedBy { it.id }) {
                    ps.setString(idx++, p.id)
                    ps.setDouble(idx++, p.longitude)
                    ps.setDouble(idx++, p.latitude)
                }
                ps.setDouble(idx++, mercatorEps)
                ps.setInt(idx, minPoints)
                ps.executeQuery().use { rs ->
                    while (rs.next()) {
                        val id = rs.getString(1)
                        val cidObj = rs.getObject(2) as? Number
                        result[id] = cidObj?.toInt()
                    }
                }
            }
        }
        return result
    }
}

class PostgresOperatorUserRepository(private val ds: DataSource) : OperatorUserRepository {
    override fun save(user: OperatorUserAccount) {
        ds.connection.use { conn ->
            conn.prepareStatement(
                """
                INSERT INTO operator_users (user_id, username, role, password_hash, created_at_epoch_sec, totp_enabled, totp_secret)
                VALUES (?, ?, ?, ?, ?, TRUE, ?)
                ON CONFLICT (username) DO UPDATE SET
                    role = EXCLUDED.role,
                    password_hash = EXCLUDED.password_hash,
                    totp_enabled = TRUE,
                    totp_secret = EXCLUDED.totp_secret
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, user.userId)
                ps.setString(2, user.username.trim())
                ps.setString(3, user.role.value)
                ps.setString(4, user.passwordHash)
                ps.setLong(5, user.createdAtEpochSec)
                ps.setString(6, user.totpSecret)
                ps.executeUpdate()
            }
        }
    }

    override fun findByUsername(username: String): OperatorUserAccount? {
        ds.connection.use { conn ->
            conn.prepareStatement(
                """
                SELECT user_id, username, role, password_hash, totp_secret, created_at_epoch_sec
                FROM operator_users
                WHERE LOWER(username) = LOWER(?)
                LIMIT 1
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, username.trim())
                ps.executeQuery().use { rs ->
                    if (!rs.next()) return null
                    val role = OperatorRole.fromString(rs.getString(3)) ?: return null
                    return OperatorUserAccount(
                        userId = rs.getString(1),
                        username = rs.getString(2),
                        role = role,
                        passwordHash = rs.getString(4),
                        totpSecret = rs.getString(5) ?: "",
                        createdAtEpochSec = rs.getLong(6)
                    )
                }
            }
        }
    }

    override fun findById(userId: String): OperatorUserAccount? {
        ds.connection.use { conn ->
            conn.prepareStatement(
                """
                SELECT user_id, username, role, password_hash, totp_secret, created_at_epoch_sec
                FROM operator_users
                WHERE user_id = ?
                LIMIT 1
                """.trimIndent()
            ).use { ps ->
                ps.setString(1, userId)
                ps.executeQuery().use { rs ->
                    if (!rs.next()) return null
                    val role = OperatorRole.fromString(rs.getString(3)) ?: return null
                    return OperatorUserAccount(
                        userId = rs.getString(1),
                        username = rs.getString(2),
                        role = role,
                        passwordHash = rs.getString(4),
                        totpSecret = rs.getString(5) ?: "",
                        createdAtEpochSec = rs.getLong(6)
                    )
                }
            }
        }
    }
}
