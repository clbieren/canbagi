package com.canbagi.protocol

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.roundToLong

/**
 * Tam Paket v1.1 ikili kodlayıcı / çözücü (129..200 B, Extended Adv veya GATT üzerinden taşınır).
 * Bayt düzeni için bkz. docs/PROTOCOL_V1_1.md.
 */
object FullPacketCodec {

    fun encode(
        packet: FullPacket,
        deviceKey: ByteArray,
        signer: PacketSigner,
        privacyMode: LocationPrivacyMode = LocationPrivacyMode.PRECISE_PLAIN,
        locationSealer: LocationSealer? = null
    ): ByteArray {
        val expectedDeviceId = DeviceIdDeriver.derive(signer.publicKeyX509())
        if (!expectedDeviceId.contentEquals(packet.deviceId)) {
            throw ProtocolException("device_id değeri SHA-256(publicKey)[0..7] ile uyuşmuyor")
        }
        val expectedKisaId = KisaIdDeriver.derive(deviceKey, packet.messageId)
        if (!expectedKisaId.contentEquals(packet.kisaId)) {
            throw ProtocolException("kisa_id değeri HMAC(k_cihaz, message_id)[0..3] ile uyuşmuyor")
        }

        val effectivePlainLocation: GeoPoint?
        val effectiveCoarse: Boolean
        val effectiveSealed: ByteArray
        val effectiveSealedKeyId: Int

        when (privacyMode) {
            LocationPrivacyMode.PRECISE_PLAIN -> {
                effectivePlainLocation = packet.plainLocation
                effectiveCoarse = false
                effectiveSealed = packet.sealedPreciseLocation
                effectiveSealedKeyId = if (effectiveSealed.isNotEmpty()) packet.sealedKeyId else ProtocolConstants.SEALED_KEY_ID_NONE
            }
            LocationPrivacyMode.COARSE_PLAIN_PRECISE_SEALED -> {
                if (packet.plainLocation != null) {
                    effectivePlainLocation = packet.plainLocation.toCoarse()
                    effectiveCoarse = true
                    if (packet.sealedPreciseLocation.isNotEmpty()) {
                        effectiveSealed = packet.sealedPreciseLocation
                        effectiveSealedKeyId = packet.sealedKeyId
                    } else {
                        val sealer = locationSealer
                            ?: throw ProtocolException("COARSE_PLAIN_PRECISE_SEALED modu için LocationSealer gereklidir")
                        if (sealer.keyId !in 0..255) {
                            throw ProtocolException("LocationSealer keyId 0..255 aralığında olmalıdır: ${sealer.keyId}")
                        }
                        effectiveSealed = sealer.seal(packet.plainLocation, packet.messageId)
                        effectiveSealedKeyId = sealer.keyId
                    }
                } else {
                    effectivePlainLocation = null
                    effectiveCoarse = false
                    effectiveSealed = ByteArray(0)
                    effectiveSealedKeyId = ProtocolConstants.SEALED_KEY_ID_NONE
                }
            }
        }

        val noteBytes = packet.note.toByteArray(Charsets.UTF_8)
        val tlvBytes = encodeTlvs(packet.tlvs)
        val variableLen = effectiveSealed.size + noteBytes.size + tlvBytes.size
        val totalLen = ProtocolConstants.FULL_PACKET_MIN_BYTES + variableLen

        if (totalLen > ProtocolConstants.FULL_PACKET_MAX_BYTES) {
            throw ProtocolException(
                "Tam paket ${ProtocolConstants.FULL_PACKET_MAX_BYTES} bayt sınırını aşıyor: $totalLen bayt " +
                    "(sealed=${effectiveSealed.size}, note=${noteBytes.size}, tlv=${tlvBytes.size})"
            )
        }
        if (effectiveSealed.size > 255 || noteBytes.size > 255 || tlvBytes.size > 255) {
            throw ProtocolException("Değişken bölüm uzunluğu 255 baytı aşamaz")
        }

        val headerAndVarLen = ProtocolConstants.FULL_PACKET_FIXED_HEADER_BYTES + variableLen
        val buf = ByteBuffer.allocate(totalLen)

        buf.put(packet.version.toByte())

        var flags = 0
        if (packet.isTest) flags = flags or ProtocolConstants.FLAG_IS_TEST
        if (effectivePlainLocation != null) flags = flags or ProtocolConstants.FLAG_HAS_LOCATION
        if (effectiveCoarse) flags = flags or ProtocolConstants.FLAG_IS_COARSE_LOCATION
        if (effectiveSealed.isNotEmpty()) flags = flags or ProtocolConstants.FLAG_FULL_PKT_AVAILABLE
        if (tlvBytes.isNotEmpty()) flags = flags or ProtocolConstants.FLAG_HAS_TLV
        buf.put(flags.toByte())

        buf.put(packet.deviceId)
        buf.put(packet.messageId)
        buf.put(packet.kisaId)
        buf.put((packet.seq and 0xFF).toByte())
        buf.putShort((packet.ageMinutes and 0xFFFF).toShort())
        buf.putLong(packet.createdEpochSecHint)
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
        buf.put((effectiveSealedKeyId and 0xFF).toByte())
        buf.put(effectiveSealed.size.toByte())
        buf.put(noteBytes.size.toByte())
        buf.put(tlvBytes.size.toByte())
        buf.put(effectiveSealed)
        buf.put(noteBytes)
        buf.put(tlvBytes)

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
     * Ham Tam Paket v1.1'i çözer.
     * - Bilinmeyen TLV tipleri ileri uyumluluk gereği güvenle atlanır; bozuk/kesik TLV reddedilir.
     * - [deviceKey] verilirse 8B HMAC ve kisa_id doğrulanır.
     * - [verifier] ve [publicKeyX509] verilirse hem 64B ECDSA imzası hem de device_id doğrulanır.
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
        if ((flags and ProtocolConstants.FULL_PACKET_RESERVED_FLAGS_MASK) != 0) {
            throw ProtocolException("Ayrılmış bayrak bitleri (bit 5..7) 0 olmalıdır")
        }
        val isTest = (flags and ProtocolConstants.FLAG_IS_TEST) != 0
        val hasLocation = (flags and ProtocolConstants.FLAG_HAS_LOCATION) != 0
        val isCoarsePlain = (flags and ProtocolConstants.FLAG_IS_COARSE_LOCATION) != 0
        val hasSealedLoc = (flags and ProtocolConstants.FLAG_FULL_PKT_AVAILABLE) != 0
        val hasTlv = (flags and ProtocolConstants.FLAG_HAS_TLV) != 0

        val deviceId = ByteArray(ProtocolConstants.DEVICE_ID_BYTES).also { buf.get(it) }
        val messageId = ByteArray(ProtocolConstants.MESSAGE_ID_BYTES).also { buf.get(it) }
        val kisaId = ByteArray(ProtocolConstants.KISA_ID_BYTES).also { buf.get(it) }
        val seq = buf.get().toInt() and 0xFF
        val ageMinutes = buf.short.toInt() and 0xFFFF
        val createdEpochSecHint = buf.long
        if (createdEpochSecHint < 0L) {
            throw ProtocolException("createdEpochSecHint negatif olamaz: $createdEpochSecHint")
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

        val sealedKeyId = buf.get().toInt() and 0xFF
        val sealedLen = buf.get().toInt() and 0xFF
        val noteLen = buf.get().toInt() and 0xFF
        val tlvLen = buf.get().toInt() and 0xFF

        val expectedTotalLen = ProtocolConstants.FULL_PACKET_MIN_BYTES + sealedLen + noteLen + tlvLen
        if (bytes.size != expectedTotalLen) {
            throw ProtocolException(
                "Tam paket uzunluk tutarsızlığı: beklenen=$expectedTotalLen, gelen=${bytes.size} " +
                    "(sealed=$sealedLen, note=$noteLen, tlv=$tlvLen)"
            )
        }
        if (hasSealedLoc != (sealedLen > 0)) {
            throw ProtocolException("HAS_SEALED_LOC bayrağı ile sealed_loc_len=$sealedLen tutarsız")
        }
        if (sealedLen == 0 && sealedKeyId != ProtocolConstants.SEALED_KEY_ID_NONE) {
            throw ProtocolException("Mühürlü konum yokken sealed_key_id=0 olmalıdır, gelen=$sealedKeyId")
        }
        if (hasTlv != (tlvLen > 0)) {
            throw ProtocolException("HAS_TLV bayrağı ile tlv_bytes_len=$tlvLen tutarsız")
        }

        val sealedBytes = ByteArray(sealedLen).also { buf.get(it) }
        val noteBytes = ByteArray(noteLen).also { buf.get(it) }
        val tlvBytes = ByteArray(tlvLen).also { buf.get(it) }
        val hmacTag = ByteArray(ProtocolConstants.FULL_HMAC_TAG_BYTES).also { buf.get(it) }
        val rawSig = ByteArray(ProtocolConstants.ECDSA_RAW_SIG_BYTES).also { buf.get(it) }

        val knownTlvs = decodeTlvsSkippingUnknown(tlvBytes)

        val headerAndVarLen = ProtocolConstants.FULL_PACKET_FIXED_HEADER_BYTES + sealedLen + noteLen + tlvLen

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
            if (!DeviceIdDeriver.matches(publicKeyX509, deviceId)) {
                throw ProtocolException("Tam paket device_id alanı SHA-256(publicKey)[0..7] ile uyuşmuyor")
            }
            val signInput = bytes.copyOfRange(0, headerAndVarLen + ProtocolConstants.FULL_HMAC_TAG_BYTES)
            if (!verifier.verify(signInput, rawSig, publicKeyX509)) {
                throw ProtocolException("Tam paket ECDSA imzası doğrulanamadı")
            }
        }

        return FullPacket(
            version = version,
            isTest = isTest,
            deviceId = deviceId,
            messageId = messageId,
            kisaId = kisaId,
            seq = seq,
            ageMinutes = ageMinutes,
            createdEpochSecHint = createdEpochSecHint,
            batteryPercent = batteryPercent,
            plainLocation = plainLocation,
            isCoarsePlain = isCoarsePlain,
            accuracyMeters = accuracyMeters,
            peopleCount = peopleCount,
            sealedKeyId = sealedKeyId,
            sealedPreciseLocation = sealedBytes,
            note = String(noteBytes, Charsets.UTF_8),
            tlvs = knownTlvs
        )
    }

    internal fun encodeTlvs(tlvs: List<TlvEntry>): ByteArray {
        if (tlvs.isEmpty()) return ByteArray(0)
        val out = ByteArrayOutputStream()
        for (entry in tlvs) {
            out.write(entry.type and 0xFF)
            out.write(entry.value.size and 0xFF)
            out.write(entry.value)
        }
        return out.toByteArray()
    }

    /**
     * TLV bölümünü ayrıştırır: bilinen tipleri döndürür, bilinmeyen tipleri ileri uyumluluk
     * gereği güvenle atlar, kesik/taşan TLV kayıtlarını ProtocolException ile reddeder.
     */
    internal fun decodeTlvsSkippingUnknown(tlvBytes: ByteArray): List<TlvEntry> {
        val result = mutableListOf<TlvEntry>()
        var offset = 0
        while (offset < tlvBytes.size) {
            if (offset + 2 > tlvBytes.size) {
                throw ProtocolException("Kesik TLV başlığı (ofset=$offset, toplam=${tlvBytes.size})")
            }
            val type = tlvBytes[offset].toInt() and 0xFF
            val len = tlvBytes[offset + 1].toInt() and 0xFF
            val valueStart = offset + 2
            val valueEnd = valueStart + len
            if (valueEnd > tlvBytes.size) {
                throw ProtocolException("TLV uzunluk taşması (tip=$type, len=$len, kalan=${tlvBytes.size - valueStart})")
            }
            if (TlvType.fromCodeOrNull(type) != null) {
                result.add(TlvEntry(type = type, value = tlvBytes.copyOfRange(valueStart, valueEnd)))
            }
            offset = valueEnd
        }
        return result
    }
}
