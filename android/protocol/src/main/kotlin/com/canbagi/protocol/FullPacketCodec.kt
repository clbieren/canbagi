package com.canbagi.protocol

import java.nio.ByteBuffer
import kotlin.math.roundToLong

/**
 * Tam Paket ikili kodlayıcı / çözücü (sıkı <= 160 bayt sınırı, Extended Adv veya GATT üzerinden taşınır).
 *
 * Bayt düzeni (Big-Endian):
 *  0      : version (1 B) = 1
 *  1      : flags (1 B) — bit0=TEST, bit1=HAS_LOC, bit2=COARSE_PLAIN, bit3=HAS_SEALED_LOC, bit4..6=urgency, bit7=0
 *  2..17  : message_id (16 B)
 *  18..21 : kisa_id (4 B) = HMAC-SHA256(k_cihaz, message_id)[0..3]
 *  22     : seq (1 B, uint8)
 *  23..24 : age_min (2 B, uint16)
 *  25..32 : created_epoch_sec (8 B, int64)
 *  33     : battery_pct (1 B, 0..100 veya 0xFF)
 *  34..37 : lat_e7 (4 B, int32; 0x7FFFFFFF = yok)
 *  38..41 : lon_e7 (4 B, int32; 0x7FFFFFFF = yok)
 *  42..43 : accuracy_m (2 B, uint16; 0xFFFF = yok)
 *  44     : people_count (1 B, uint8; 0xFF = yok)
 *  45     : sealed_loc_len (1 B)
 *  46     : note_len (1 B)
 *  47..   : sealed_loc (sealed_loc_len B) + note_utf8 (note_len B)
 *  son-72 : hmac_tag (8 B) = HMAC-SHA256(k_cihaz, header+variable)[0..7]
 *  son-64 : ecdsa_sig (64 B ham R||S, header+variable+hmac_tag üzerinden)
 */
object FullPacketCodec {

    fun encode(
        packet: FullPacket,
        deviceKey: ByteArray,
        signer: PacketSigner,
        privacyMode: LocationPrivacyMode = LocationPrivacyMode.PRECISE_PLAIN,
        locationSealer: LocationSealer? = null
    ): ByteArray {
        val expectedKisaId = KisaIdDeriver.derive(deviceKey, packet.messageId)
        if (!expectedKisaId.contentEquals(packet.kisaId)) {
            throw ProtocolException("kisa_id değeri HMAC(k_cihaz, message_id)[0..3] ile uyuşmuyor")
        }

        val effectivePlainLocation: GeoPoint?
        val effectiveCoarse: Boolean
        val effectiveSealed: ByteArray

        when (privacyMode) {
            LocationPrivacyMode.PRECISE_PLAIN -> {
                effectivePlainLocation = packet.plainLocation
                effectiveCoarse = false
                effectiveSealed = packet.sealedPreciseLocation
            }
            LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED -> {
                if (packet.plainLocation != null) {
                    effectivePlainLocation = packet.plainLocation.toCoarse()
                    effectiveCoarse = true
                    effectiveSealed = if (packet.sealedPreciseLocation.isNotEmpty()) {
                        packet.sealedPreciseLocation
                    } else {
                        val sealer = locationSealer
                            ?: throw ProtocolException("COARSE_PLAIN_PRECISE_SEALED modu için LocationSealer gereklidir")
                        sealer.seal(packet.plainLocation, packet.messageId)
                    }
                } else {
                    effectivePlainLocation = null
                    effectiveCoarse = false
                    effectiveSealed = ByteArray(0)
                }
            }
        }

        val noteBytes = packet.note.toByteArray(Charsets.UTF_8)
        val variableLen = effectiveSealed.size + noteBytes.size
        val totalLen = ProtocolConstants.FULL_PACKET_MIN_BYTES + variableLen
        if (totalLen > ProtocolConstants.FULL_PACKET_MAX_BYTES) {
            throw ProtocolException(
                "Tam paket ${ProtocolConstants.FULL_PACKET_MAX_BYTES} bayt sınırını aşıyor: $totalLen bayt " +
                    "(sealed=${effectiveSealed.size}, note=${noteBytes.size})"
            )
        }
        if (effectiveSealed.size > 255 || noteBytes.size > 255) {
            throw ProtocolException("Değişken alan uzunluğu 255 baytı aşamaz")
        }

        val headerAndVarLen = ProtocolConstants.FULL_PACKET_FIXED_HEADER_BYTES + variableLen
        val buf = ByteBuffer.allocate(totalLen)

        buf.put(packet.version.toByte())

        var flags = (packet.urgency.code and 0x07) shl 4
        if (packet.isTest) flags = flags or ProtocolConstants.FLAG_IS_TEST
        if (effectivePlainLocation != null) flags = flags or ProtocolConstants.FLAG_HAS_LOCATION
        if (effectiveCoarse) flags = flags or ProtocolConstants.FLAG_IS_COARSE_LOCATION
        if (effectiveSealed.isNotEmpty()) flags = flags or ProtocolConstants.FLAG_FULL_PKT_AVAILABLE
        buf.put(flags.toByte())

        buf.put(packet.messageId)
        buf.put(packet.kisaId)
        buf.put((packet.seq and 0xFF).toByte())
        buf.putShort((packet.ageMinutes and 0xFFFF).toShort())
        buf.putLong(packet.createdEpochSec)
        buf.put((packet.batteryPercent ?: ProtocolConstants.BATTERY_UNKNOWN).toByte())

        if (effectivePlainLocation != null) {
            val latE7 = (effectivePlainLocation.latitude * ProtocolConstants.FULL_COORD_SCALE).roundToLong().toInt()
            val lonE7 = (effectivePlainLocation.longitude * ProtocolConstants.FULL_COORD_SCALE).roundToLong().toInt()
            buf.putInt(latE7)
            buf.putInt(lonE7)
        } else {
            buf.putInt(ProtocolConstants.FULL_COORD_SENTINEL)
            buf.putInt(ProtocolConstants.FULL_COORD_SENTINEL)
        }

        buf.putShort((packet.accuracyMeters ?: ProtocolConstants.ACCURACY_UNKNOWN).toShort())
        buf.put((packet.peopleCount ?: ProtocolConstants.PEOPLE_COUNT_UNKNOWN).toByte())
        buf.put(effectiveSealed.size.toByte())
        buf.put(noteBytes.size.toByte())
        buf.put(effectiveSealed)
        buf.put(noteBytes)

        val rawBytes = buf.array()
        val macInput = rawBytes.copyOfRange(0, headerAndVarLen)
        val hmacTag = HmacSha256.computeTruncated(deviceKey, macInput, ProtocolConstants.FULL_HMAC_TAG_BYTES)
        buf.put(hmacTag)

        val signInput = rawBytes.copyOfRange(0, headerAndVarLen + ProtocolConstants.FULL_HMAC_TAG_BYTES)
        val rawSig = signer.sign(signInput)
        if (rawSig.size != ProtocolConstants.ECDSA_RAW_SIG_BYTES) {
            throw ProtocolException(
                "ECDSA imzası ${ProtocolConstants.ECDSA_RAW_SIG_BYTES} bayt olmalıdır, gelen: ${rawSig.size}"
            )
        }
        buf.put(rawSig)

        return rawBytes
    }

    /**
     * Ham tam paketi çözer.
     * - [deviceKey] verilirse hem 8B HMAC etiketi hem de kisa_id == HMAC(k_cihaz, message_id)[0..3] doğrulanır.
     * - [verifier] ve [publicKeyX509] verilirse 64B ECDSA imzası doğrulanır.
     */
    fun decode(
        bytes: ByteArray,
        deviceKey: ByteArray? = null,
        verifier: PacketVerifier? = null,
        publicKeyX509: ByteArray? = null
    ): FullPacket {
        if (bytes.size < ProtocolConstants.FULL_PACKET_MIN_BYTES) {
            throw ProtocolException(
                "Tam paket en az ${ProtocolConstants.FULL_PACKET_MIN_BYTES} bayt olmalıdır, gelen: ${bytes.size}"
            )
        }
        if (bytes.size > ProtocolConstants.FULL_PACKET_MAX_BYTES) {
            throw ProtocolException(
                "Tam paket ${ProtocolConstants.FULL_PACKET_MAX_BYTES} bayt sınırını aşıyor: ${bytes.size}"
            )
        }

        val buf = ByteBuffer.wrap(bytes)
        val version = buf.get().toInt() and 0xFF
        if (version != ProtocolConstants.PROTOCOL_VERSION) {
            throw ProtocolException("Desteklenmeyen Tam Paket sürümü: $version")
        }

        val flags = buf.get().toInt() and 0xFF
        if ((flags and 0x80) != 0) {
            throw ProtocolException("Ayrılmış bayrak biti (bit 7) 0 olmalıdır")
        }
        val isTest = (flags and ProtocolConstants.FLAG_IS_TEST) != 0
        val hasLocation = (flags and ProtocolConstants.FLAG_HAS_LOCATION) != 0
        val isCoarsePlain = (flags and ProtocolConstants.FLAG_IS_COARSE_LOCATION) != 0
        val hasSealedLoc = (flags and ProtocolConstants.FLAG_FULL_PKT_AVAILABLE) != 0
        val urgency = UrgencyLevel.fromCode((flags ushr 4) and 0x07)

        val messageId = ByteArray(ProtocolConstants.MESSAGE_ID_BYTES).also { buf.get(it) }
        val kisaId = ByteArray(ProtocolConstants.KISA_ID_BYTES).also { buf.get(it) }
        val seq = buf.get().toInt() and 0xFF
        val ageMinutes = buf.short.toInt() and 0xFFFF
        val createdEpochSec = buf.long
        if (createdEpochSec < 0L) {
            throw ProtocolException("createdEpochSec negatif olamaz: $createdEpochSec")
        }

        val batteryRaw = buf.get().toInt() and 0xFF
        val batteryPercent = when {
            batteryRaw == ProtocolConstants.BATTERY_UNKNOWN -> null
            batteryRaw in 0..100 -> batteryRaw
            else -> throw ProtocolException("Geçersiz pil değeri: $batteryRaw")
        }

        val latE7 = buf.int
        val lonE7 = buf.int
        val plainLocation = if (!hasLocation) {
            if (latE7 != ProtocolConstants.FULL_COORD_SENTINEL || lonE7 != ProtocolConstants.FULL_COORD_SENTINEL) {
                throw ProtocolException("HAS_LOCATION=0 iken koordinat sentinel değil")
            }
            null
        } else {
            if (latE7 == ProtocolConstants.FULL_COORD_SENTINEL || lonE7 == ProtocolConstants.FULL_COORD_SENTINEL) {
                throw ProtocolException("HAS_LOCATION=1 iken koordinat sentinel olamaz")
            }
            GeoPoint(
                latitude = latE7 / ProtocolConstants.FULL_COORD_SCALE,
                longitude = lonE7 / ProtocolConstants.FULL_COORD_SCALE
            )
        }

        val accuracyRaw = buf.short.toInt() and 0xFFFF
        val accuracyMeters = if (accuracyRaw == ProtocolConstants.ACCURACY_UNKNOWN) null else accuracyRaw

        val peopleRaw = buf.get().toInt() and 0xFF
        val peopleCount = if (peopleRaw == ProtocolConstants.PEOPLE_COUNT_UNKNOWN) null else peopleRaw

        val sealedLen = buf.get().toInt() and 0xFF
        val noteLen = buf.get().toInt() and 0xFF

        val expectedTotalLen = ProtocolConstants.FULL_PACKET_MIN_BYTES + sealedLen + noteLen
        if (bytes.size != expectedTotalLen) {
            throw ProtocolException(
                "Tam paket uzunluk tutarsızlığı: beklenen=$expectedTotalLen, gelen=${bytes.size} " +
                    "(sealed=$sealedLen, note=$noteLen)"
            )
        }
        if (hasSealedLoc != (sealedLen > 0)) {
            throw ProtocolException("HAS_SEALED_LOC bayrağı ile sealed_loc_len=$sealedLen tutarsız")
        }

        val sealedBytes = ByteArray(sealedLen).also { buf.get(it) }
        val noteBytes = ByteArray(noteLen).also { buf.get(it) }
        val hmacTag = ByteArray(ProtocolConstants.FULL_HMAC_TAG_BYTES).also { buf.get(it) }
        val rawSig = ByteArray(ProtocolConstants.ECDSA_RAW_SIG_BYTES).also { buf.get(it) }

        val headerAndVarLen = ProtocolConstants.FULL_PACKET_FIXED_HEADER_BYTES + sealedLen + noteLen

        if (deviceKey != null) {
            val macInput = bytes.copyOfRange(0, headerAndVarLen)
            if (!HmacSha256.verifyTruncated(deviceKey, macInput, hmacTag)) {
                throw ProtocolException("Tam paket HMAC etiketi doğrulanamadı")
            }
            if (!KisaIdDeriver.matches(deviceKey, messageId, kisaId)) {
                throw ProtocolException("Tam paket kisa_id alanı HMAC(k_cihaz, message_id)[0..3] ile uyuşmuyor")
            }
        }

        if (verifier != null || publicKeyX509 != null) {
            if (verifier == null || publicKeyX509 == null) {
                throw ProtocolException("İmza doğrulaması için hem verifier hem publicKeyX509 verilmelidir")
            }
            val signInput = bytes.copyOfRange(0, headerAndVarLen + ProtocolConstants.FULL_HMAC_TAG_BYTES)
            if (!verifier.verify(signInput, rawSig, publicKeyX509)) {
                throw ProtocolException("Tam paket ECDSA imzası doğrulanamadı")
            }
        }

        return FullPacket(
            version = version,
            isTest = isTest,
            urgency = urgency,
            messageId = messageId,
            kisaId = kisaId,
            seq = seq,
            ageMinutes = ageMinutes,
            createdEpochSec = createdEpochSec,
            batteryPercent = batteryPercent,
            plainLocation = plainLocation,
            isCoarsePlain = isCoarsePlain,
            accuracyMeters = accuracyMeters,
            peopleCount = peopleCount,
            sealedPreciseLocation = sealedBytes,
            note = String(noteBytes, Charsets.UTF_8)
        )
    }
}
