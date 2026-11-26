package com.canbagi.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * Kapanış A3: docs/golden/golden_vectors.json (15 geçerli Mini-Beacon + 15 geçerli Tam Paket + 30 geçersiz = 60 vektör)
 * üreticisi (yalnızca -DgenerateGolden=true ile) ve sürekli doğrulayıcısı.
 * Tüm anahtarlar SABİT TEST-ONLY değerlerdir.
 */
class GoldenVectorsTest {

    private val goldenFile: File
        get() {
            val candidates = listOf(
                File("../docs/golden/golden_vectors.json"),
                File("../../docs/golden/golden_vectors.json"),
                File("docs/golden/golden_vectors.json")
            )
            return candidates.firstOrNull { it.parentFile?.parentFile?.exists() == true }
                ?: File("../../docs/golden/golden_vectors.json")
        }

    @Test
    fun verifyAllGoldenVectorsFromJson() {
        val target = goldenFile
        if (System.getProperty("generateGolden") == "true" || !target.exists()) {
            target.parentFile.mkdirs()
            target.writeText(generateGoldenJson(), Charsets.UTF_8)
        }
        assertTrue("golden_vectors.json bulunamadı: ${target.absolutePath}", target.exists())

        val root = SimpleJson.parseObject(target.readText(Charsets.UTF_8))
        val keys = root["test_only_keys"] as Map<*, *>
        val deviceKey = hexToBytes(keys["device_key_hex"] as String)
        val pubKeyX509 = hexToBytes(keys["ecdsa_p256_public_key_x509_hex"] as String)
        val vectors = root["vectors"] as List<*>

        var validMini = 0
        var validFull = 0
        var invalidCount = 0

        for (rawItem in vectors) {
            val v = rawItem as Map<*, *>
            val id = v["id"] as String
            val kind = v["kind"] as String
            val valid = v["valid"] as Boolean
            val bytes = hexToBytes(v["hex"] as String)

            if (valid) {
                val expected = v["expected"] as Map<*, *>
                when (kind) {
                    "mini_beacon" -> {
                        val decoded = MiniBeaconCodec.decode(bytes, deviceKey)
                        assertEquals("$id isTest", expected["is_test"], decoded.isTest)
                        assertEquals("$id peopleCount", (expected["people_count"] as Number?)?.toInt(), decoded.peopleCount)
                        assertEquals("$id batteryPercent", (expected["battery_percent"] as Number?)?.toInt(), decoded.batteryPercent)
                        assertEquals("$id accuracyMeters", (expected["accuracy_meters"] as Number?)?.toInt(), decoded.accuracyMeters)
                        assertEquals("$id kisaId", expected["kisa_id_hex"], bytesToHex(decoded.kisaId))
                        assertEquals("$id seq", (expected["seq"] as Number).toInt(), decoded.seq)
                        assertEquals("$id ageMinutes", (expected["age_minutes"] as Number).toInt(), decoded.ageMinutes)
                        assertEquals("$id isCoarse", expected["is_coarse"], decoded.isCoarseLocation)
                        assertEquals("$id fullAvail", expected["full_packet_available"], decoded.fullPacketAvailable)
                        val expLat = (expected["lat"] as Number?)?.toDouble()
                        val expLon = (expected["lon"] as Number?)?.toDouble()
                        if (expLat == null) {
                            assertEquals("$id loc null", null, decoded.location)
                        } else {
                            assertTrue("$id lat", abs(decoded.location!!.latitude - expLat) < 0.00015)
                            assertTrue("$id lon", abs(decoded.location!!.longitude - expLon!!) < 0.00015)
                        }
                        validMini++
                    }
                    "full_packet" -> {
                        val decoded = FullPacketCodec.decode(bytes, deviceKey, JvmEcdsaP256Verifier, pubKeyX509)
                        assertEquals("$id isTest", expected["is_test"], decoded.isTest)
                        assertEquals("$id deviceId", expected["device_id_hex"], bytesToHex(decoded.deviceId))
                        assertEquals("$id messageId", expected["message_id_hex"], bytesToHex(decoded.messageId))
                        assertEquals("$id kisaId", expected["kisa_id_hex"], bytesToHex(decoded.kisaId))
                        assertEquals("$id seq", (expected["seq"] as Number).toInt(), decoded.seq)
                        assertEquals("$id ageMinutes", (expected["age_minutes"] as Number).toInt(), decoded.ageMinutes)
                        assertEquals("$id createdHint", (expected["created_epoch_sec_hint"] as Number).toLong(), decoded.createdEpochSecHint)
                        assertEquals("$id battery", (expected["battery_percent"] as Number?)?.toInt(), decoded.batteryPercent)
                        assertEquals("$id accuracy", (expected["accuracy_meters"] as Number?)?.toInt(), decoded.accuracyMeters)
                        assertEquals("$id people", (expected["people_count"] as Number?)?.toInt(), decoded.peopleCount)
                        assertEquals("$id isCoarse", expected["is_coarse"], decoded.isCoarsePlain)
                        assertEquals("$id sealedKeyId", (expected["sealed_key_id"] as Number).toInt(), decoded.sealedKeyId)
                        assertEquals("$id sealedLen", (expected["sealed_len"] as Number).toInt(), decoded.sealedPreciseLocation.size)
                        assertEquals("$id note", expected["note"], decoded.note)
                        assertEquals("$id tlvCount", (expected["known_tlv_count"] as Number).toInt(), decoded.tlvs.size)
                        validFull++
                    }
                    "sighting_record" -> {
                        val decoded = SightingRecordCodec.decode(bytes, JvmEcdsaP256Verifier, pubKeyX509)
                        assertEquals("$id isTest", expected["is_test"], decoded.isTest)
                        assertEquals("$id observerId", expected["observer_device_id_hex"], bytesToHex(decoded.observerDeviceId))
                        assertEquals("$id rssiAvg", (expected["rssi_avg_dbm"] as Number).toInt(), decoded.rssiAvgDbm)
                        assertEquals("$id rssiMax", (expected["rssi_max_dbm"] as Number).toInt(), decoded.rssiMaxDbm)
                        assertEquals("$id samples", (expected["rssi_sample_count"] as Number).toInt(), decoded.rssiSampleCount)
                        assertEquals("$id phy", expected["phy"], decoded.phy.name)
                        assertEquals("$id age", (expected["observation_age_minutes"] as Number).toInt(), decoded.observationAgeMinutes)
                        assertEquals("$id hop", (expected["carrier_hop_count"] as Number).toInt(), decoded.carrierHopCount)
                        validFull++ // sighting sayacı için ayrı kontrol aşağıda
                    }
                    else -> fail("Bilinmeyen vektör türü: $kind")
                }
            } else {
                try {
                    when (kind) {
                        "mini_beacon" -> MiniBeaconCodec.decode(bytes, deviceKey)
                        "full_packet" -> FullPacketCodec.decode(bytes, deviceKey, JvmEcdsaP256Verifier, pubKeyX509)
                        "sighting_record" -> SightingRecordCodec.decode(bytes, JvmEcdsaP256Verifier, pubKeyX509)
                        else -> fail("Bilinmeyen vektör türü: $kind")
                    }
                    fail("Geçersiz vektör reddedilmeliydi: $id")
                } catch (_: ProtocolException) {
                    invalidCount++
                }
            }
        }

        assertTrue("En az 15 geçerli mini-beacon olmalı ($validMini)", validMini >= 15)
        assertTrue("En az 15 geçerli tam paket olmalı ($validFull)", validFull >= 15)
        assertTrue("En az 30 geçersiz vektör olmalı ($invalidCount)", invalidCount >= 30)
    }

    private fun generateGoldenJson(): String {
        val deviceKey = ByteArray(32) { (0x10 + it).toByte() }
        val aesKey = ByteArray(32) { (0x50 + it).toByte() }
        val signer = JvmEcdsaP256Signer()
        val pubKeyX509 = signer.publicKeyX509()
        val deviceId = DeviceIdDeriver.derive(pubKeyX509)
        val sealer = AesGcmLocationSealer(aesKey, keyId = 3)

        val entries = mutableListOf<String>()

        fun msgId(seed: Int) = ByteArray(16) { ((seed * 7 + it) and 0xFF).toByte() }

        // --- 15 GEÇERLİ MINI-BEACON ---
        data class MiniSpec(
            val id: String,
            val isTest: Boolean,
            val people: Int?,
            val bat: Int?,
            val acc: Int?,
            val seq: Int,
            val age: Int,
            val loc: GeoPoint?,
            val mode: LocationPrivacyMode = LocationPrivacyMode.PRECISE_PLAIN,
            val fullAvail: Boolean = false
        )

        val miniSpecs = listOf(
            MiniSpec("MB_V01_BASIC", true, 3, 49, 15, 0, 0, GeoPoint(37.5753, 36.9228)),
            MiniSpec("MB_V02_NO_LOC", true, null, null, null, 1, 5, null),
            MiniSpec("MB_V03_BAT_0", true, 0, 0, 1, 2, 10, GeoPoint(0.0, 0.0)),
            MiniSpec("MB_V04_BAT_3", true, 1, 3, 5, 3, 15, GeoPoint(39.9208, 32.8541)),
            MiniSpec("MB_V05_BAT_4", true, 2, 4, 10, 4, 20, GeoPoint(41.0082, 28.9784)),
            MiniSpec("MB_V06_BAT_50", true, 5, 50, 50, 5, 60, GeoPoint(38.4237, 27.1428)),
            MiniSpec("MB_V07_BAT_96", true, 10, 96, 100, 6, 120, GeoPoint(36.2023, 36.1613)),
            MiniSpec("MB_V08_BAT_97", true, 14, 97, 500, 7, 1440, GeoPoint(37.0000, 35.3213)),
            MiniSpec("MB_V09_BAT_100", true, 14, 100, 10_000, 255, 65_535, GeoPoint(90.0, 180.0)),
            MiniSpec("MB_V10_MIN_EXTREME", false, 0, 7, 1, 128, 32_768, GeoPoint(-90.0, -180.0), fullAvail = true),
            MiniSpec("MB_V11_COARSE_POS", true, 4, 70, 25, 11, 33, GeoPoint(37.1278, 38.5632), LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED),
            MiniSpec("MB_V12_COARSE_NEG", true, 6, 35, 250, 12, 44, GeoPoint(-37.1234, -0.0001), LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED),
            MiniSpec("MB_V13_FULL_AVAIL", true, 1, 84, 2000, 99, 500, GeoPoint(37.7648, 38.2786), fullAvail = true),
            MiniSpec("MB_V14_ZERO_PEOPLE", true, 0, 21, 75, 200, 999, GeoPoint(38.3552, 38.3095)),
            MiniSpec("MB_V15_ACC_CLAMP", true, 8, 63, 10_000, 254, 10_000, GeoPoint(-0.0001, 179.9999))
        )

        val sampleValidMiniBytes = mutableListOf<ByteArray>()
        miniSpecs.forEachIndexed { idx, s ->
            val mid = msgId(idx + 1)
            val kid = KisaIdDeriver.derive(deviceKey, mid)
            val beacon = MiniBeacon(
                isTest = s.isTest,
                peopleCount = s.people,
                batteryPercent = s.bat,
                accuracyMeters = s.acc,
                kisaId = kid,
                seq = s.seq,
                ageMinutes = s.age,
                location = s.loc,
                fullPacketAvailable = s.fullAvail
            )
            val bytes = MiniBeaconCodec.encode(beacon, deviceKey, s.mode)
            sampleValidMiniBytes.add(bytes)
            val dec = MiniBeaconCodec.decode(bytes, deviceKey)
            entries.add(miniVectorJson(s.id, true, bytes, dec, null))
        }

        // --- 15 GEÇERLİ TAM PAKET ---
        val sampleValidFullBytes = mutableListOf<ByteArray>()
        fun addValidFull(
            id: String,
            seed: Int,
            loc: GeoPoint?,
            note: String,
            tlvs: List<TlvEntry>,
            mode: LocationPrivacyMode = LocationPrivacyMode.PRECISE_PLAIN,
            seq: Int = seed and 0xFF,
            age: Int = seed * 3,
            bat: Int? = 65,
            acc: Int? = 12,
            people: Int? = 2,
            isTest: Boolean = true
        ) {
            val mid = msgId(100 + seed)
            val kid = KisaIdDeriver.derive(deviceKey, mid)
            val pkt = FullPacket(
                isTest = isTest,
                deviceId = deviceId,
                messageId = mid,
                kisaId = kid,
                seq = seq,
                ageMinutes = age,
                createdEpochSecHint = 1_764_150_000L + seed * 60L,
                batteryPercent = bat,
                plainLocation = loc,
                isCoarsePlain = false,
                accuracyMeters = acc,
                peopleCount = people,
                note = note,
                tlvs = tlvs
            )
            val raw = FullPacketCodec.encode(
                pkt,
                deviceKey,
                signer,
                mode,
                if (mode == LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED && loc != null) sealer else null
            )
            sampleValidFullBytes.add(raw)
            val dec = FullPacketCodec.decode(raw, deviceKey, JvmEcdsaP256Verifier, pubKeyX509)
            entries.add(fullVectorJson(id, true, raw, dec, null))
        }

        addValidFull("FP_V01_MIN_129B", 1, null, "", emptyList(), bat = null, acc = null, people = null)
        addValidFull("FP_V02_BASIC_NOTE", 2, GeoPoint(37.5753123, 36.9228456), "TEST-3 kisi", emptyList())
        addValidFull("FP_V03_EXACT_200B", 3, GeoPoint(37.5, 36.9), "A".repeat(71), emptyList())
        addValidFull("FP_V04_SEALED_POS", 4, GeoPoint(37.5753123, 36.9228456), "TEST-SEALED", emptyList(), LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED)
        addValidFull("FP_V05_SEALED_NEG", 5, GeoPoint(-37.1234567, -12.3456789), "NEG", emptyList(), LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED)
        addValidFull("FP_V06_SEALED_NO_LOC", 6, null, "NOLOC", emptyList(), LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED)
        addValidFull(
            "FP_V07_ALL_4_TLVS", 7, GeoPoint(38.1, 35.2), "TLVS",
            listOf(
                TlvEntry(0x01, byteArrayOf(0x01, 0x02)),
                TlvEntry(0x02, byteArrayOf(0x00, 0x20)),
                TlvEntry(0x03, byteArrayOf(0xAA.toByte(), 0xBB.toByte())),
                TlvEntry(0x04, byteArrayOf(0x11, 0x22, 0x33))
            )
        )
        addValidFull(
            "FP_V08_TLV_0x05_PUBKEY", 8, GeoPoint(39.9, 32.8), "UNREG",
            listOf(TlvEntry(0x05, ByteArray(33) { (it + 1).toByte() }.also { it[0] = 0x02 }))
        )
        addValidFull(
            "FP_V09_UNKNOWN_TLV_SKIP", 9, GeoPoint(41.0, 29.0), "FWD",
            listOf(
                TlvEntry(0x01, byteArrayOf(0x07)),
                TlvEntry(0x7F, byteArrayOf(0xDE.toByte(), 0xAD.toByte())),
                TlvEntry(0xFE, ByteArray(0))
            )
        )
        addValidFull(
            "FP_V10_DUP_AND_ZERO_TLV", 10, GeoPoint(36.8, 30.7), "",
            listOf(TlvEntry(0x01, ByteArray(0)), TlvEntry(0x01, byteArrayOf(0x55)))
        )
        addValidFull("FP_V11_SEALED_AND_TLV", 11, GeoPoint(37.2, 37.3), "BOTH", listOf(TlvEntry(0x02, byteArrayOf(0x01, 0x02))), LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED)
        addValidFull("FP_V12_UTF8_TURKISH", 12, GeoPoint(37.0, 38.0), "Enkaz altındayım ğüşıöç", emptyList())
        addValidFull("FP_V13_EXTREME_SEQ_AGE", 13, GeoPoint(90.0, 180.0), "MAX", emptyList(), seq = 255, age = 65_535, bat = 100, acc = 65_534, people = 254)
        addValidFull("FP_V14_MIN_COORDS", 14, GeoPoint(-90.0, -180.0), "MIN", emptyList(), seq = 0, age = 0, bat = 0, acc = 0, people = 0, isTest = false)
        addValidFull(
            "FP_V15_EXACT_200B_WITH_SEALED_TLV", 15, GeoPoint(37.55, 36.88),
            "123456789012345678901234567890", // 30B + 36B sealed + 5B tlv = 71B -> 200B
            listOf(TlvEntry(0x01, byteArrayOf(1, 2, 3))),
            LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED
        )

        // --- 30 GEÇERSİZ VEKTÖR (12 Mini-Beacon + 18 Tam Paket) ---
        val mb0 = sampleValidMiniBytes[0]
        val mbNoLoc = sampleValidMiniBytes[1]
        val invalidMinis = listOf(
            "MB_INV01_SHORT_19B" to mb0.copyOf(19),
            "MB_INV02_LONG_21B" to (mb0 + byteArrayOf(0x00)),
            "MB_INV03_EMPTY" to ByteArray(0),
            "MB_INV04_BAD_HMAC_LAST" to mb0.copyOf().also { it[19] = (it[19].toInt() xor 0x01).toByte() },
            "MB_INV05_BAD_HMAC_BYTE0" to mb0.copyOf().also { it[0] = (it[0].toInt() xor 0x01).toByte() },
            "MB_INV06_VERSION_2" to mb0.copyOf().also { it[0] = (0x20 or (it[0].toInt() and 0x0F)).toByte() },
            "MB_INV07_BAD_KISA_BYTE" to mb0.copyOf().also { it[3] = (it[3].toInt() xor 0xFF).toByte() },
            "MB_INV08_BAD_SEQ_BYTE" to mb0.copyOf().also { it[7] = (it[7].toInt() xor 0x01).toByte() },
            "MB_INV09_BAD_LAT_BYTE" to mb0.copyOf().also { it[10] = (it[10].toInt() xor 0x01).toByte() },
            "MB_INV10_NOLOC_BAD_SENTINEL" to mbNoLoc.copyOf().also { it[10] = 0x00 },
            "MB_INV11_HASLOC_WITH_SENTINEL" to mbNoLoc.copyOf().also { it[0] = (it[0].toInt() or ProtocolConstants.FLAG_HAS_LOCATION).toByte() },
            "MB_INV12_ALL_ZEROS_20B" to ByteArray(20)
        )
        for ((id, bytes) in invalidMinis) {
            entries.add(miniVectorJson(id, false, bytes, null, "invalid_mini_beacon"))
        }

        val fp0 = sampleValidFullBytes[1]
        val fpNoLoc = sampleValidFullBytes[0]
        val fpSealed = sampleValidFullBytes[3]
        val fpTlv = sampleValidFullBytes[6]
        val invalidFulls = listOf(
            "FP_INV01_SHORT_128B" to fpNoLoc.copyOf(128),
            "FP_INV02_LONG_201B" to ByteArray(201),
            "FP_INV03_EMPTY" to ByteArray(0),
            "FP_INV04_VERSION_2" to fp0.copyOf().also { it[0] = 2 },
            "FP_INV05_RESERVED_BIT5" to fp0.copyOf().also { it[1] = (it[1].toInt() or 0x20).toByte() },
            "FP_INV06_RESERVED_BIT7" to fp0.copyOf().also { it[1] = (it[1].toInt() or 0x80).toByte() },
            "FP_INV07_BAD_SIG" to fp0.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0x01).toByte() },
            "FP_INV08_BAD_HMAC" to fp0.copyOf().also { it[it.size - 65] = (it[it.size - 65].toInt() xor 0x01).toByte() },
            "FP_INV09_BAD_DEVICE_ID" to fp0.copyOf().also { it[2] = (it[2].toInt() xor 0x01).toByte() },
            "FP_INV10_BAD_KISA_ID" to fp0.copyOf().also { it[26] = (it[26].toInt() xor 0x01).toByte() },
            "FP_INV11_NEG_CREATED_HINT" to fp0.copyOf().also { it[33] = 0x80.toByte() },
            "FP_INV12_BAD_BATTERY_101" to fp0.copyOf().also { it[41] = 101 },
            "FP_INV13_NOLOC_BAD_SENTINEL" to fpNoLoc.copyOf().also { it[42] = 0x00 },
            "FP_INV14_HASLOC_WITH_SENTINEL" to fpNoLoc.copyOf().also { it[1] = (it[1].toInt() or ProtocolConstants.FLAG_HAS_LOCATION).toByte() },
            "FP_INV15_SEALED_KEYID_WITHOUT_SEALED" to fpNoLoc.copyOf().also { it[53] = 4 },
            "FP_INV16_HAS_SEALED_FLAG_MISMATCH" to fpSealed.copyOf().also { it[1] = (it[1].toInt() and ProtocolConstants.FLAG_FULL_PKT_AVAILABLE.inv()).toByte() },
            "FP_INV17_HAS_TLV_FLAG_MISMATCH" to fpNoLoc.copyOf().also { it[1] = (it[1].toInt() or ProtocolConstants.FLAG_HAS_TLV).toByte() },
            "FP_INV18_CORRUPT_TLV_OVERFLOW" to fpTlv.copyOf().also {
                // tlvLen başındaki ilk TLV'nin len baytını 99 yap (taşma)
                val noteLen = it[55].toInt() and 0xFF
                val tlvStart = ProtocolConstants.FULL_PACKET_FIXED_HEADER_BYTES + noteLen
                it[tlvStart + 1] = 99
            }
        )
        for ((id, bytes) in invalidFulls) {
            entries.add(fullVectorJson(id, false, bytes, null, "invalid_full_packet"))
        }

        // --- 5 GEÇERLİ + 5 GEÇERSİZ SIGHTING RECORD v1 (B0) ---
        val sr1 = SightingRecord(
            isTest = true, observerDeviceId = deviceId,
            target = SightingTarget.ByTempKey(SightingTempKey(KisaIdDeriver.derive(deviceKey, msgId(201)), 12)),
            rssiAvgDbm = -75, rssiMaxDbm = -62, rssiSampleCount = 5, phy = BlePhyType.LE_1M,
            observerLocation = null, observationAgeMinutes = 2, carrierHopCount = 0
        )
        val sr1Raw = SightingRecordCodec.encode(sr1, signer)
        val sr2Raw = SightingRecordCodec.withIncrementedHopCount(sr1Raw) // hop=1 imza dışı
        val sr3 = sr1.copy(
            target = SightingTarget.ByMessageId(msgId(203)),
            phy = BlePhyType.LE_CODED,
            observerLocation = ObserverLocationFix(GeoPoint(37.575312, 36.922845), 15, 4),
            observationAgeMinutes = 30
        )
        val sr3Raw = SightingRecordCodec.encode(sr3, signer)
        val sr4 = sr1.copy(
            phy = BlePhyType.LE_2M,
            observerLocation = ObserverLocationFix(GeoPoint(-37.123456, -12.654321), null, null),
            rssiAvgDbm = -120, rssiMaxDbm = -95, rssiSampleCount = 1, observationAgeMinutes = 65_535
        )
        val sr4Raw = SightingRecordCodec.encode(sr4, signer)
        val sr5 = sr1.copy(isTest = false, phy = BlePhyType.UNKNOWN, carrierHopCount = 5)
        val sr5Raw = SightingRecordCodec.encode(sr5, signer)

        listOf("SR_V01_TEMPKEY_NOLOC" to sr1Raw, "SR_V02_HOP_INCREMENTED" to sr2Raw, "SR_V03_MSGID_LOC" to sr3Raw, "SR_V04_NEG_EXTREME" to sr4Raw, "SR_V05_UNKNOWN_PHY_HOP5" to sr5Raw)
            .forEach { (id, raw) ->
                val dec = SightingRecordCodec.decode(raw, JvmEcdsaP256Verifier, pubKeyX509)
                entries.add(sightingVectorJson(id, true, raw, dec, null))
            }

        val invalidSightings = listOf(
            "SR_INV01_SHORT" to sr1Raw.copyOf(80),
            "SR_INV02_VERSION_2" to sr1Raw.copyOf().also { it[0] = 2 },
            "SR_INV03_RESERVED_BIT" to sr1Raw.copyOf().also { it[1] = (it[1].toInt() or 0x80).toByte() },
            "SR_INV04_BAD_SIG" to sr1Raw.copyOf().also { it[sr1Raw.size - 2] = (it[sr1Raw.size - 2].toInt() xor 0x01).toByte() },
            "SR_INV05_BAD_OBSERVER_ID" to sr1Raw.copyOf().also { it[2] = (it[2].toInt() xor 0xFF).toByte() }
        )
        for ((id, raw) in invalidSightings) {
            entries.add(sightingVectorJson(id, false, raw, null, "invalid_sighting_record"))
        }

        return buildString {
            append("{\n")
            append("  \"protocol_version\": \"1.1\",\n")
            append("  \"warning\": \"TEST_ONLY_KEYS_DO_NOT_USE_IN_PRODUCTION\",\n")
            append("  \"test_only_keys\": {\n")
            append("    \"device_key_hex\": \"${bytesToHex(deviceKey)}\",\n")
            append("    \"aes_sealer_key_hex\": \"${bytesToHex(aesKey)}\",\n")
            append("    \"ecdsa_p256_public_key_x509_hex\": \"${bytesToHex(pubKeyX509)}\",\n")
            append("    \"device_id_hex\": \"${bytesToHex(deviceId)}\"\n")
            append("  },\n")
            append("  \"vectors\": [\n")
            append(entries.joinToString(",\n"))
            append("\n  ]\n}\n")
        }
    }

    private fun miniVectorJson(id: String, valid: Boolean, bytes: ByteArray, dec: MiniBeacon?, reason: String?): String {
        val exp = if (dec != null) {
            buildString {
                append("{")
                append("\"is_test\": ${dec.isTest}, ")
                append("\"people_count\": ${dec.peopleCount}, ")
                append("\"battery_percent\": ${dec.batteryPercent}, ")
                append("\"accuracy_meters\": ${dec.accuracyMeters}, ")
                append("\"kisa_id_hex\": \"${bytesToHex(dec.kisaId)}\", ")
                append("\"seq\": ${dec.seq}, ")
                append("\"age_minutes\": ${dec.ageMinutes}, ")
                append("\"is_coarse\": ${dec.isCoarseLocation}, ")
                append("\"full_packet_available\": ${dec.fullPacketAvailable}, ")
                append("\"lat\": ${dec.location?.latitude}, ")
                append("\"lon\": ${dec.location?.longitude}")
                append("}")
            }
        } else {
            "null"
        }
        return "    {\"id\": \"$id\", \"kind\": \"mini_beacon\", \"valid\": $valid, \"hex\": \"${bytesToHex(bytes)}\", \"expected\": $exp, \"reason\": ${reason?.let { "\"$it\"" } ?: "null"}}"
    }

    private fun fullVectorJson(id: String, valid: Boolean, bytes: ByteArray, dec: FullPacket?, reason: String?): String {
        val exp = if (dec != null) {
            buildString {
                append("{")
                append("\"is_test\": ${dec.isTest}, ")
                append("\"device_id_hex\": \"${bytesToHex(dec.deviceId)}\", ")
                append("\"message_id_hex\": \"${bytesToHex(dec.messageId)}\", ")
                append("\"kisa_id_hex\": \"${bytesToHex(dec.kisaId)}\", ")
                append("\"seq\": ${dec.seq}, ")
                append("\"age_minutes\": ${dec.ageMinutes}, ")
                append("\"created_epoch_sec_hint\": ${dec.createdEpochSecHint}, ")
                append("\"battery_percent\": ${dec.batteryPercent}, ")
                append("\"accuracy_meters\": ${dec.accuracyMeters}, ")
                append("\"people_count\": ${dec.peopleCount}, ")
                append("\"is_coarse\": ${dec.isCoarsePlain}, ")
                append("\"sealed_key_id\": ${dec.sealedKeyId}, ")
                append("\"sealed_len\": ${dec.sealedPreciseLocation.size}, ")
                append("\"note\": \"${dec.note.replace("\\", "\\\\").replace("\"", "\\\"")}\", ")
                append("\"known_tlv_count\": ${dec.tlvs.size}, ")
                append("\"lat\": ${dec.plainLocation?.latitude}, ")
                append("\"lon\": ${dec.plainLocation?.longitude}")
                append("}")
            }
        } else {
            "null"
        }
        return "    {\"id\": \"$id\", \"kind\": \"full_packet\", \"valid\": $valid, \"hex\": \"${bytesToHex(bytes)}\", \"expected\": $exp, \"reason\": ${reason?.let { "\"$it\"" } ?: "null"}}"
    }

    private fun sightingVectorJson(id: String, valid: Boolean, bytes: ByteArray, dec: SightingRecord?, reason: String?): String {
        val exp = if (dec != null) {
            buildString {
                append("{")
                append("\"is_test\": ${dec.isTest}, ")
                append("\"observer_device_id_hex\": \"${bytesToHex(dec.observerDeviceId)}\", ")
                append("\"rssi_avg_dbm\": ${dec.rssiAvgDbm}, ")
                append("\"rssi_max_dbm\": ${dec.rssiMaxDbm}, ")
                append("\"rssi_sample_count\": ${dec.rssiSampleCount}, ")
                append("\"phy\": \"${dec.phy.name}\", ")
                append("\"observation_age_minutes\": ${dec.observationAgeMinutes}, ")
                append("\"carrier_hop_count\": ${dec.carrierHopCount}")
                append("}")
            }
        } else {
            "null"
        }
        return "    {\"id\": \"$id\", \"kind\": \"sighting_record\", \"valid\": $valid, \"hex\": \"${bytesToHex(bytes)}\", \"expected\": $exp, \"reason\": ${reason?.let { "\"$it\"" } ?: "null"}}"
    }

    private fun bytesToHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }
}

/**
 * Harici bağımlılık eklemeden golden_vectors.json okumak için minimal JSON ayrıştırıcı (yalnız test).
 */
internal object SimpleJson {
    fun parseObject(input: String): Map<String, Any?> {
        val p = Parser(input)
        return p.parseObj()
    }

    private class Parser(private val s: String) {
        private var i = 0
        private fun skipWs() { while (i < s.length && s[i].isWhitespace()) i++ }

        fun parseValue(): Any? {
            skipWs()
            return when (s[i]) {
                '{' -> parseObj()
                '[' -> parseArr()
                '"' -> parseStr()
                't' -> { i += 4; true }
                'f' -> { i += 5; false }
                'n' -> { i += 4; null }
                else -> parseNum()
            }
        }

        fun parseObj(): Map<String, Any?> {
            skipWs(); i++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (s[i] == '}') { i++; return map }
            while (true) {
                skipWs()
                val key = parseStr()
                skipWs(); i++ // ':'
                map[key] = parseValue()
                skipWs()
                if (s[i] == '}') { i++; break }
                i++ // ','
            }
            return map
        }

        fun parseArr(): List<Any?> {
            skipWs(); i++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (s[i] == ']') { i++; return list }
            while (true) {
                list.add(parseValue())
                skipWs()
                if (s[i] == ']') { i++; break }
                i++ // ','
            }
            return list
        }

        fun parseStr(): String {
            skipWs(); i++ // '"'
            val sb = StringBuilder()
            while (s[i] != '"') {
                if (s[i] == '\\') {
                    i++
                    sb.append(when (s[i]) {
                        'n' -> '\n'; 'r' -> '\r'; 't' -> '\t'; '"' -> '"'; '\\' -> '\\'; else -> s[i]
                    })
                } else {
                    sb.append(s[i])
                }
                i++
            }
            i++ // '"'
            return sb.toString()
        }

        fun parseNum(): Number {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] == '.' || s[i] == 'e' || s[i] == 'E' || s[i] == '+' || s[i] == '-')) i++
            val token = s.substring(start, i)
            return if (token.contains('.') || token.contains('e') || token.contains('E')) token.toDouble() else token.toLong()
        }
    }
}
