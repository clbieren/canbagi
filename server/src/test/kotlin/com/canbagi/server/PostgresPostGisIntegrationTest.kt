package com.canbagi.server

import com.canbagi.server.clustering.GeoClusterPoint
import com.canbagi.server.clustering.PureKotlinDbscanClusterer
import com.canbagi.server.model.AuditLogEntry
import com.canbagi.server.model.RegisteredDevice
import com.canbagi.server.model.SignedAckDto
import com.canbagi.server.model.StoredSighting
import com.canbagi.server.model.StoredSosMessage
import com.canbagi.server.model.UnresolvedSighting
import com.canbagi.server.storage.PostGisDbscanClusterer
import com.canbagi.server.storage.PostgresAckRepository
import com.canbagi.server.storage.PostgresAuditLogRepository
import com.canbagi.server.storage.PostgresDatabaseFactory
import com.canbagi.server.storage.PostgresDeviceRepository
import com.canbagi.server.storage.PostgresIncidentStatusRepository
import com.canbagi.server.storage.PostgresSightingRepository
import com.canbagi.server.storage.PostgresSosMessageRepository
import com.canbagi.server.storage.PostgresUnresolvedSightingRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.ClassRule
import org.junit.Test
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName

/**
 * Faz 3 B4/B5 — Gerçek PostgreSQL + PostGIS Testcontainers entegrasyon testleri.
 * Doğrulananlar:
 *  1) Flyway sıfırdan kurulum (V1 + V2)
 *  2) Flyway önceki sürümden yükseltme (V1 -> veri ekle -> V2'ye yükselt -> veri korunumu)
 *  3) Tüm Postgres/PostGIS depoları (devices, device_keys, sos_messages, sightings, incidents, acks, audit_log)
 *  4) PostGIS ST_ClusterDBSCAN ile saf Kotlin DBSCAN kümelemesinin BİREBİR aynı bölümlemeyi ürettiği
 */
class PostgresPostGisIntegrationTest {

    companion object {
        private val postgisImage = DockerImageName.parse("postgis/postgis:16-3.4-alpine")
            .asCompatibleSubstituteFor("postgres")

        @JvmField
        @ClassRule
        val postgres: PostgreSQLContainer<*> = PostgreSQLContainer(postgisImage)
            .withDatabaseName("canbagi_test")
            .withUsername("canbagi")
            .withPassword("canbagi_test_pw")
    }

    private fun createIsolatedDatabase(dbName: String): String {
        PostgresDatabaseFactory.createDataSource(postgres.jdbcUrl, postgres.username, postgres.password).use { adminDs ->
            adminDs.connection.use { conn ->
                conn.autoCommit = true
                conn.createStatement().use { st ->
                    st.execute("DROP DATABASE IF EXISTS $dbName")
                    st.execute("CREATE DATABASE $dbName")
                }
            }
        }
        return postgres.jdbcUrl.replace("/canbagi_test", "/$dbName")
    }

    @Test
    fun flywayFreshInstall_andAllPostgresRepositoriesRoundTrip() {
        val url = createIsolatedDatabase("canbagi_fresh")
        PostgresDatabaseFactory.createDataSource(url, postgres.username, postgres.password).use { ds ->
            PostgresDatabaseFactory.migrate(ds)

            val devRepo = PostgresDeviceRepository(ds)
            val msgRepo = PostgresSosMessageRepository(ds)
            val sightRepo = PostgresSightingRepository(ds)
            val statusRepo = PostgresIncidentStatusRepository(ds)
            val ackRepo = PostgresAckRepository(ds)
            val auditRepo = PostgresAuditLogRepository(ds)

            devRepo.save(
                RegisteredDevice(
                    deviceIdHex = "0102030405060708",
                    altDeviceIdHex = "a1a2a3a4a5a6a7a8",
                    publicKeyX509 = ByteArray(91) { 1 },
                    publicKeyCompressed33 = ByteArray(33) { 2 },
                    wrappedKCihaz = ByteArray(60) { 3 },
                    keyVersion = "test-v1",
                    platform = "android",
                    appVersion = "0.1.0",
                    registeredAtEpochSec = 1_760_000_000L
                )
            )
            assertNotNull(devRepo.findByDeviceId("0102030405060708"))
            assertNotNull(devRepo.findByDeviceId("a1a2a3a4a5a6a7a8"))
            assertEquals(1, devRepo.count())

            val msg = StoredSosMessage(
                id = "fp-1",
                kind = "full_packet",
                deviceIdHex = "0102030405060708",
                messageIdHex = "00112233445566778899aabbccddeeff",
                kisaIdHex = "deadbeef",
                seq = 0,
                ageMinutes = 4,
                createdEpochHintSec = 1_760_000_000L,
                receivedAtEpochSec = 1_760_000_240L,
                reconstructedEpochSec = 1_760_000_000L,
                latitude = 39.9207,
                longitude = 32.8541,
                isCoarseLocation = false,
                peopleCount = 3,
                batteryPercent = 45,
                accuracyMeters = 12,
                isTombstone = false,
                isUnregistered = false,
                isMockLocation = false,
                isAutoTriggered = false,
                hasInconsistentSighting = false,
                signatureValid = true,
                trustScore = 55,
                trustLevel = "Orta",
                trustReasons = listOf("imza geçerli (+35)", "kayıtlı cihaz (+20)"),
                rawBytes = ByteArray(122) { 7 }
            )
            assertTrue(msgRepo.insertIfAbsent(msg))
            assertFalse("Aynı (message_id, seq) idempotent reddedilmeli", msgRepo.insertIfAbsent(msg))
            val loaded = msgRepo.findAll().single()
            assertEquals(39.9207, loaded.latitude!!, 1e-6)
            assertEquals(32.8541, loaded.longitude!!, 1e-6)

            val sighting = StoredSighting(
                id = "sg-1",
                dedupKey = "obs1|msg1|0",
                observerDeviceIdHex = "1122334455667788",
                targetMessageIdHex = msg.messageIdHex,
                targetKisaIdHex = null,
                targetSeq = 0,
                rssiAvgDbm = -70,
                rssiMaxDbm = -65,
                sampleCount = 3,
                observerLat = 39.9208,
                observerLon = 32.8542,
                observationAgeMin = 1,
                receivedAtEpochSec = 1_760_000_240L,
                reconstructedEpochSec = 1_760_000_180L,
                inconsistentWithTarget = false,
                rawBytes = ByteArray(90) { 9 }
            )
            assertTrue(sightRepo.insertIfAbsent(sighting))
            assertFalse(sightRepo.insertIfAbsent(sighting))
            assertEquals(1, sightRepo.findForTarget(msg.messageIdHex, null).size)

            statusRepo.setStatus("inc-0102030405060708", "kurtarıldı", 1_760_000_300L)
            assertEquals("kurtarıldı", statusRepo.getStatus("inc-0102030405060708"))

            ackRepo.save(SignedAckDto("ack-1", "target-1", 1_760_000_240L, "AAAA"))
            assertEquals(1, ackRepo.findSince(1_760_000_000L).size)

            auditRepo.append(
                AuditLogEntry("au-1", "op1", "operator", "UPDATE_INCIDENT_STATUS", "inc-1", "status=kurtarıldı", "127.0.0.1", 1_760_000_300L)
            )
            assertEquals(1, auditRepo.findAll().size)

            // Faz 3.1 A5: audit_log DB düzeyinde ekleme-sadece (UPDATE ve DELETE tetikleyici ile engellenir!)
            var updateBlocked = false
            try {
                ds.connection.use { c ->
                    c.createStatement().use { st -> st.executeUpdate("UPDATE audit_log SET details='tampered' WHERE id='au-1'") }
                }
            } catch (e: Exception) {
                updateBlocked = e.message?.contains("append-only", ignoreCase = true) == true
            }
            assertTrue("audit_log UPDATE DB düzeyinde reddedilmeli", updateBlocked)

            var deleteBlocked = false
            try {
                ds.connection.use { c ->
                    c.createStatement().use { st -> st.executeUpdate("DELETE FROM audit_log WHERE id='au-1'") }
                }
            } catch (e: Exception) {
                deleteBlocked = e.message?.contains("append-only", ignoreCase = true) == true
            }
            assertTrue("audit_log DELETE DB düzeyinde reddedilmeli", deleteBlocked)

            // Faz 3.1 A4: unresolved_sightings Postgres round-trip ve çözümleme
            val unrRepo = PostgresUnresolvedSightingRepository(ds)
            val unr = UnresolvedSighting(
                id = "unr-1",
                dedupKey = "obs1|deadbeef:1|0",
                observerDeviceIdHex = "1122334455667788",
                targetKisaIdHex = "deadbeef",
                targetSeq = 1,
                rssiAvgDbm = -75,
                rssiMaxDbm = -70,
                sampleCount = 2,
                observerLat = 39.9207,
                observerLon = 32.8541,
                claimedLat = 39.9208,
                claimedLon = 32.8542,
                observationAgeMin = 3,
                receivedAtEpochSec = 1_760_000_240L,
                reconstructedEpochSec = 1_760_000_060L,
                resolvedToMessageId = null,
                rawBytes = ByteArray(80) { 5 }
            )
            assertTrue(unrRepo.insertIfAbsent(unr))
            assertFalse(unrRepo.insertIfAbsent(unr))
            assertEquals(1, unrRepo.findUnresolvedByKisaId("deadbeef").size)
            unrRepo.markResolved(listOf("unr-1"), msg.messageIdHex)
            assertEquals(0, unrRepo.findUnresolvedByKisaId("deadbeef").size)
        }
    }

    @Test
    fun flywayUpgradeFromV1ToV2_preservesExistingDataAndAddsV2Schema() {
        val url = createIsolatedDatabase("canbagi_upgrade")
        PostgresDatabaseFactory.createDataSource(url, postgres.username, postgres.password).use { ds ->
            // Önce yalnızca V1 kur
            PostgresDatabaseFactory.migrate(ds, targetVersion = "1")

            // V1 şemasına bir operatör ekle
            ds.connection.use { conn ->
                conn.createStatement().use { st ->
                    st.execute(
                        "INSERT INTO operator_users (user_id, username, role, password_hash, created_at_epoch_sec) " +
                            "VALUES ('u1', 'op_test', 'operator', 'hash_placeholder', 1760000000)"
                    )
                }
            }

            // V2'ye yükselt
            PostgresDatabaseFactory.migrate(ds)

            // Eski satır korunmuş + V2 sütunu (totp_enabled) ve rate_limit_events tablosu eklenmiş olmalı
            ds.connection.use { conn ->
                conn.createStatement().use { st ->
                    st.executeQuery("SELECT username, totp_enabled FROM operator_users WHERE user_id='u1'").use { rs ->
                        assertTrue(rs.next())
                        assertEquals("op_test", rs.getString(1))
                        assertFalse(rs.getBoolean(2))
                    }
                    st.execute("INSERT INTO rate_limit_events (bucket_key, event_epoch_sec) VALUES ('dev:1', 1760000000)")
                }
            }
        }
    }

    @Test
    fun postgisStClusterDbscan_matchesPureKotlinDbscanEquivalence() {
        val url = createIsolatedDatabase("canbagi_cluster")
        PostgresDatabaseFactory.createDataSource(url, postgres.username, postgres.password).use { ds ->
            PostgresDatabaseFactory.migrate(ds)

            // Sentetik Ankara koordinatları: 3 ayrı küme (iç mesafe ~15-25 m, kümeler arası >400 m) + 1 izole nokta
            val points = listOf(
                // Küme A
                GeoClusterPoint("d1", 39.92070, 32.85410),
                GeoClusterPoint("d2", 39.92082, 32.85420),
                GeoClusterPoint("d3", 39.92075, 32.85430),
                // Küme B (~500 m kuzey)
                GeoClusterPoint("d4", 39.92520, 32.85410),
                GeoClusterPoint("d5", 39.92530, 32.85422),
                // Küme C (~600 m doğu)
                GeoClusterPoint("d6", 39.92070, 32.86150),
                GeoClusterPoint("d7", 39.92080, 32.86160),
                // İzole nokta (~1 km güneybatı)
                GeoClusterPoint("d8", 39.91200, 32.84500)
            )

            val pureMap = PureKotlinDbscanClusterer().cluster(points, epsMeters = 50.0, minPoints = 2)
            val pgMap = PostGisDbscanClusterer(ds).cluster(points, epsMeters = 50.0, minPoints = 2)

            // Küme kimliği numaraları farklı sıralanabilir; küme BÖLÜMLEMESİ (equivalence classes) birebir aynı olmalı!
            fun toCanonicalPartition(m: Map<String, Int?>): Set<Set<String>> {
                val clusters = m.entries.filter { it.value != null }
                    .groupBy { it.value }
                    .values
                    .map { group -> group.map { it.key }.toSet() }
                    .toSet()
                return clusters
            }

            fun noiseIds(m: Map<String, Int?>): Set<String> =
                m.entries.filter { it.value == null }.map { it.key }.toSet()

            assertEquals("PostGIS ST_ClusterDBSCAN ile saf Kotlin DBSCAN küme bölümlemesi birebir aynı olmalı", toCanonicalPartition(pureMap), toCanonicalPartition(pgMap))
            assertEquals("Gürültü noktaları birebir aynı olmalı", noiseIds(pureMap), noiseIds(pgMap))
            assertEquals(setOf(setOf("d1", "d2", "d3"), setOf("d4", "d5"), setOf("d6", "d7")), toCanonicalPartition(pgMap))
            assertEquals(setOf("d8"), noiseIds(pgMap))
        }
    }

    @Test
    fun retentionJob_anonymizes30dAndDeletes180dClosedIncidents_preservesAuditLogWithoutCoords_andIsIdempotent() {
        val url = createIsolatedDatabase("canbagi_retention")
        PostgresDatabaseFactory.createDataSource(url, postgres.username, postgres.password).use { ds ->
            PostgresDatabaseFactory.migrate(ds)
            val msgRepo = PostgresSosMessageRepository(ds)
            val statusRepo = PostgresIncidentStatusRepository(ds)
            val auditRepo = PostgresAuditLogRepository(ds)
            val now = 1_800_000_000L
            val day = 86_400L

            // 1) 45 gün önce kapanmış olay -> konum anonimleştirilmeli (geom=NULL), kayıt 180 günden genç olduğundan SİLİNMEMELİ
            statusRepo.setStatus("inc-1111111111111111", "kapatıldı", now - 45 * day)
            msgRepo.insertIfAbsent(
                StoredSosMessage(
                    id = "m-45d", kind = "full_packet", deviceIdHex = "1111111111111111",
                    messageIdHex = "aa000000000000000000000000000001", kisaIdHex = "11111111", seq = 0,
                    ageMinutes = 1, createdEpochHintSec = now - 45 * day, receivedAtEpochSec = now - 45 * day,
                    reconstructedEpochSec = now - 45 * day, latitude = 38.51, longitude = 35.51,
                    isCoarseLocation = false, peopleCount = 2, batteryPercent = 50, accuracyMeters = 15,
                    isTombstone = false, isUnregistered = false, isMockLocation = false, isAutoTriggered = false,
                    hasInconsistentSighting = false, signatureValid = true, trustScore = 55, trustLevel = "Orta",
                    trustReasons = emptyList(), rawBytes = ByteArray(129) { 1 }
                )
            )
            // 2) 200 gün önce kapanmış olay -> kalıcı SİLİNMELİ
            statusRepo.setStatus("inc-2222222222222222", "kapatıldı", now - 200 * day)
            msgRepo.insertIfAbsent(
                StoredSosMessage(
                    id = "m-200d", kind = "full_packet", deviceIdHex = "2222222222222222",
                    messageIdHex = "aa000000000000000000000000000002", kisaIdHex = "22222222", seq = 0,
                    ageMinutes = 1, createdEpochHintSec = now - 200 * day, receivedAtEpochSec = now - 200 * day,
                    reconstructedEpochSec = now - 200 * day, latitude = 38.52, longitude = 35.52,
                    isCoarseLocation = false, peopleCount = 1, batteryPercent = 40, accuracyMeters = 20,
                    isTombstone = false, isUnregistered = false, isMockLocation = false, isAutoTriggered = false,
                    hasInconsistentSighting = false, signatureValid = true, trustScore = 55, trustLevel = "Orta",
                    trustReasons = emptyList(), rawBytes = ByteArray(129) { 2 }
                )
            )
            // 3) 200 gün önce yazılmış audit_log -> HARİÇ tutulur (SİLİNMEZ) ve koordinat içermez
            auditRepo.append(
                AuditLogEntry("au-old", "op1", "operator", "UPDATE_INCIDENT_STATUS", "inc-2222222222222222", "new_status=kapatıldı", "127.0.0.1", now - 200 * day)
            )

            val job = com.canbagi.server.retention.RetentionJob(ds)
            val run1 = job.runOnce(now)
            assertEquals(2, run1.anonymizedMessageCount)
            assertEquals(1, run1.deletedMessageCount)

            val remaining = msgRepo.findAll()
            assertEquals(1, remaining.size)
            assertEquals("m-45d", remaining[0].id)
            assertEquals("45 günlük kapalı olayın konumu anonimleştirilmiş olmalı", null, remaining[0].latitude)

            // audit_log korunmuş ve koordinat içermiyor
            val audits = auditRepo.findAll()
            assertEquals(1, audits.size)
            assertFalse(audits[0].details.contains("38.5"))

            // İdempotent: 2. kez koşunca 0 değişiklik
            val run2 = job.runOnce(now)
            assertEquals(0, run2.anonymizedMessageCount)
            assertEquals(0, run2.deletedMessageCount)
        }
    }

    @Test
    fun c2_s26_sqlInjectionPayloadsSafeAcrossAllPostgresQueries() {
        val url = createIsolatedDatabase("canbagi_sqli")
        PostgresDatabaseFactory.createDataSource(url, postgres.username, postgres.password).use { ds ->
            PostgresDatabaseFactory.migrate(ds)
            val deviceRepo = PostgresDeviceRepository(ds)
            val msgRepo = PostgresSosMessageRepository(ds)
            val sightingRepo = PostgresSightingRepository(ds)
            val auditRepo = PostgresAuditLogRepository(ds)

            // 1 geçerli cihaz kaydet
            deviceRepo.save(
                RegisteredDevice(
                    deviceIdHex = "1122334455667788",
                    altDeviceIdHex = null,
                    publicKeyX509 = ByteArray(91) { 1 },
                    publicKeyCompressed33 = ByteArray(33) { 2 },
                    wrappedKCihaz = ByteArray(48) { 3 },
                    keyVersion = "v1",
                    platform = "android",
                    appVersion = "0.4.2",
                    registeredAtEpochSec = 1_760_000_000L
                )
            )

            val payloads = listOf(
                "' OR '1'='1",
                "1122334455667788' OR '1'='1' --",
                "'; DROP TABLE devices; --",
                "' UNION SELECT 'x','y',NULL,NULL,NULL,'v','p','a',0 --",
                "admin'--"
            )
            for (p in payloads) {
                assertEquals("SQLi payload cihaz döndürmemeli: $p", null, deviceRepo.findByDeviceId(p))
                assertTrue("SQLi payload mesaj döndürmemeli: $p", msgRepo.findByMessageId(p).isEmpty())
                assertTrue("SQLi payload kisa_id döndürmemeli: $p", msgRepo.findByKisaId(p).isEmpty())
                assertTrue("SQLi payload sighting döndürmemeli: $p", sightingRepo.findForTarget(p, p).isEmpty())
                auditRepo.append(
                    AuditLogEntry(
                        id = "sqli-${p.hashCode()}",
                        actorId = "tester",
                        actorRole = "admin",
                        action = "SEARCH_FILTER_TEST",
                        targetId = p,
                        details = "filter=$p",
                        ipAddress = "127.0.0.1",
                        createdAtEpochSec = 1_760_000_001L
                    )
                )
            }
            // Tablo hâlâ sağlam ve 1 kayıt duruyor
            assertEquals(1, deviceRepo.count())
            assertEquals(payloads.size, auditRepo.findAll().size)
        }
    }
}
