package com.canbagi.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

enum class CommandType(val code: Int, val scopeBit: Int) {
    BEEP(0x01, 0x01),
    FLASH(0x02, 0x02),
    VIBRATE(0x03, 0x04),
    QUIET(0x04, 0x08);

    companion object {
        fun fromCode(code: Int): CommandType = entries.firstOrNull { it.code == code }
            ?: throw ProtocolException("Bilinmeyen komut tipi: $code")
    }
}

object CommandConstants {
    const val CERT_MAGIC_0: Byte = 0x43 // 'C'
    const val CERT_MAGIC_1: Byte = 0x52 // 'R'
    const val CMD_MAGIC_0: Byte = 0x43  // 'C'
    const val CMD_MAGIC_1: Byte = 0x4D  // 'M'
    const val VERSION: Int = 1
    const val ALLOWED_SCOPE_MASK: Int = 0x0F
    const val MAX_CERT_TTL_SECONDS: Long = 43_200L // 12 saat
    const val COMMAND_TOTAL_BYTES: Int = 90
    const val DEFAULT_MAX_COMMAND_AGE_SEC: Int = 300
    val CERT_SIG_DOMAIN: ByteArray = "CB_RESP_CERT_V1".toByteArray(Charsets.US_ASCII)
    val CMD_SIG_DOMAIN: ByteArray = "CB_CMD_V1".toByteArray(Charsets.US_ASCII)
}

data class ResponderCertificate(
    val responderId: ByteArray,
    val scopeMask: Int,
    val issuedAtEpochSec: Long,
    val ttlSeconds: Long,
    val responderPublicKeyX509: ByteArray,
    val serverSig: ByteArray
) {
    init {
        if (responderId.size != 8) throw ProtocolException("responderId 8 bayt olmalidir")
        if ((scopeMask and CommandConstants.ALLOWED_SCOPE_MASK.inv()) != 0 || scopeMask == 0) {
            throw ProtocolException("Gecersiz scopeMask: 0x${scopeMask.toString(16)}")
        }
        if (ttlSeconds !in 1L..CommandConstants.MAX_CERT_TTL_SECONDS) {
            throw ProtocolException("Sertifika TTL 1..43200 sn olmalidir: $ttlSeconds")
        }
        if (responderPublicKeyX509.size !in 32..256) {
            throw ProtocolException("responderPublicKeyX509 boyutu gecersiz: ${responderPublicKeyX509.size}")
        }
        if (serverSig.size != 64) throw ProtocolException("serverSig 64 bayt olmalidir")
    }
}

data class CommandPacket(
    val commandType: CommandType,
    val targetKisaId: ByteArray,
    val nonce: ByteArray,
    val ageSeconds: Int,
    val responderId: ByteArray,
    val responderSig: ByteArray
) {
    init {
        if (targetKisaId.size != 4) throw ProtocolException("targetKisaId 4 bayt olmalidir")
        if (nonce.size != 8) throw ProtocolException("nonce 8 bayt olmalidir")
        if (ageSeconds !in 0..0xFFFF) throw ProtocolException("ageSeconds 0..65535 olmalidir")
        if (responderId.size != 8) throw ProtocolException("responderId 8 bayt olmalidir")
        if (responderSig.size != 64) throw ProtocolException("responderSig 64 bayt olmalidir")
    }
}

enum class CommandVerifyStatus {
    ACCEPTED,
    REJECTED_LAST_BREATH_MODE,
    REJECTED_BAD_CERT_SIG,
    REJECTED_RESPONDER_MISMATCH,
    REJECTED_OUT_OF_SCOPE,
    REJECTED_EXPIRED_AGE,
    REJECTED_BAD_CMD_SIG,
    REJECTED_REPLAY_NONCE,
    REJECTED_RATE_LIMITED
}

object CommandPacketCodec {

    fun encodeAndSignCert(
        responderId: ByteArray,
        scopeMask: Int,
        issuedAtEpochSec: Long,
        ttlSeconds: Long,
        responderPublicKeyX509: ByteArray,
        serverSigner: PacketSigner
    ): ByteArray {
        val body = buildCertBody(responderId, scopeMask, issuedAtEpochSec, ttlSeconds, responderPublicKeyX509)
        val sig = serverSigner.sign(CommandConstants.CERT_SIG_DOMAIN + body)
        return body + sig
    }

    fun decodeCert(bytes: ByteArray): ResponderCertificate {
        if (bytes.size < 22 + 32 + 64) throw ProtocolException("Sertifika cok kisa: ${bytes.size}")
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        if (buf.get() != CommandConstants.CERT_MAGIC_0 || buf.get() != CommandConstants.CERT_MAGIC_1) {
            throw ProtocolException("Gecersiz sertifika magic")
        }
        val ver = buf.get().toInt() and 0xFF
        if (ver != CommandConstants.VERSION) throw ProtocolException("Desteklenmeyen sertifika surumu: $ver")
        val responderId = ByteArray(8); buf.get(responderId)
        val scopeMask = buf.get().toInt() and 0xFF
        val issuedAt = buf.int.toLong() and 0xFFFFFFFFL
        val ttl = buf.int.toLong() and 0xFFFFFFFFL
        val pubLen = buf.short.toInt() and 0xFFFF
        val expectedTotal = 22 + pubLen + 64
        if (bytes.size != expectedTotal) {
            throw ProtocolException("Sertifika boyut uyusmazligi: beklenen=$expectedTotal, gelen=${bytes.size}")
        }
        val pubKey = ByteArray(pubLen); buf.get(pubKey)
        val sig = ByteArray(64); buf.get(sig)
        return ResponderCertificate(responderId, scopeMask, issuedAt, ttl, pubKey, sig)
    }

    fun encodeAndSignCommand(
        commandType: CommandType,
        targetKisaId: ByteArray,
        nonce: ByteArray,
        ageSeconds: Int,
        responderId: ByteArray,
        responderSigner: PacketSigner
    ): ByteArray {
        val body = buildCommandBody(commandType, targetKisaId, nonce, ageSeconds, responderId)
        val sig = responderSigner.sign(CommandConstants.CMD_SIG_DOMAIN + body)
        return body + sig
    }

    fun decodeCommand(bytes: ByteArray): CommandPacket {
        if (bytes.size != CommandConstants.COMMAND_TOTAL_BYTES) {
            throw ProtocolException("Komut paketi 90 bayt olmalidir: ${bytes.size}")
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        if (buf.get() != CommandConstants.CMD_MAGIC_0 || buf.get() != CommandConstants.CMD_MAGIC_1) {
            throw ProtocolException("Gecersiz komut magic")
        }
        val ver = buf.get().toInt() and 0xFF
        if (ver != CommandConstants.VERSION) throw ProtocolException("Desteklenmeyen komut surumu: $ver")
        val type = CommandType.fromCode(buf.get().toInt() and 0xFF)
        val targetKisa = ByteArray(4); buf.get(targetKisa)
        val nonce = ByteArray(8); buf.get(nonce)
        val ageSec = buf.short.toInt() and 0xFFFF
        val responderId = ByteArray(8); buf.get(responderId)
        val sig = ByteArray(64); buf.get(sig)
        return CommandPacket(type, targetKisa, nonce, ageSec, responderId, sig)
    }

    internal fun buildCertBody(
        responderId: ByteArray,
        scopeMask: Int,
        issuedAtEpochSec: Long,
        ttlSeconds: Long,
        responderPublicKeyX509: ByteArray
    ): ByteArray {
        val buf = ByteBuffer.allocate(22 + responderPublicKeyX509.size).order(ByteOrder.BIG_ENDIAN)
        buf.put(CommandConstants.CERT_MAGIC_0)
        buf.put(CommandConstants.CERT_MAGIC_1)
        buf.put(CommandConstants.VERSION.toByte())
        buf.put(responderId)
        buf.put(scopeMask.toByte())
        buf.putInt(issuedAtEpochSec.toInt())
        buf.putInt(ttlSeconds.toInt())
        buf.putShort(responderPublicKeyX509.size.toShort())
        buf.put(responderPublicKeyX509)
        return buf.array()
    }

    internal fun buildCommandBody(
        commandType: CommandType,
        targetKisaId: ByteArray,
        nonce: ByteArray,
        ageSeconds: Int,
        responderId: ByteArray
    ): ByteArray {
        val buf = ByteBuffer.allocate(26).order(ByteOrder.BIG_ENDIAN)
        buf.put(CommandConstants.CMD_MAGIC_0)
        buf.put(CommandConstants.CMD_MAGIC_1)
        buf.put(CommandConstants.VERSION.toByte())
        buf.put(commandType.code.toByte())
        buf.put(targetKisaId)
        buf.put(nonce)
        buf.putShort(ageSeconds.toShort())
        buf.put(responderId)
        return buf.array()
    }
}

/**
 * Afetzede cihazinda cevrimdisi komut dogrulayici:
 * - Son nefes modunda reddeder
 * - Sunucu sertifika imzasi + yas tabanli sure + kapsam + kurtarici imzasi dogrular
 * - Nonce replay onbellegi ve hiz siniri uygular
 */
class OfflineCommandVerifier(
    private val serverPublicKeyX509: ByteArray,
    private val maxCommandAgeSec: Int = CommandConstants.DEFAULT_MAX_COMMAND_AGE_SEC,
    private val minIntervalMs: Long = 10_000L,
    private val maxNonceCache: Int = 512,
    private val verifier: PacketVerifier = JvmEcdsaP256Verifier
) {
    private val seenNonces = LinkedHashSet<String>()
    private val lastAcceptedAtByResponder = HashMap<String, Long>()

    fun verify(
        certBytes: ByteArray,
        cmdBytes: ByteArray,
        nowMonoMs: Long,
        isLastBreathMode: Boolean
    ): CommandVerifyStatus {
        if (isLastBreathMode) return CommandVerifyStatus.REJECTED_LAST_BREATH_MODE

        val cert = CommandPacketCodec.decodeCert(certBytes)
        val certBody = certBytes.copyOfRange(0, certBytes.size - 64)
        if (!verifier.verify(CommandConstants.CERT_SIG_DOMAIN + certBody, cert.serverSig, serverPublicKeyX509)) {
            return CommandVerifyStatus.REJECTED_BAD_CERT_SIG
        }

        val cmd = CommandPacketCodec.decodeCommand(cmdBytes)
        if (!MessageDigest.isEqual(cmd.responderId, cert.responderId)) {
            return CommandVerifyStatus.REJECTED_RESPONDER_MISMATCH
        }
        if ((cert.scopeMask and cmd.commandType.scopeBit) == 0) {
            return CommandVerifyStatus.REJECTED_OUT_OF_SCOPE
        }
        if (cmd.ageSeconds > maxCommandAgeSec || cmd.ageSeconds.toLong() > cert.ttlSeconds) {
            return CommandVerifyStatus.REJECTED_EXPIRED_AGE
        }

        val cmdBody = cmdBytes.copyOfRange(0, 26)
        if (!verifier.verify(CommandConstants.CMD_SIG_DOMAIN + cmdBody, cmd.responderSig, cert.responderPublicKeyX509)) {
            return CommandVerifyStatus.REJECTED_BAD_CMD_SIG
        }

        val nonceKey = cmd.nonce.joinToString("") { "%02x".format(it) }
        if (seenNonces.contains(nonceKey)) {
            return CommandVerifyStatus.REJECTED_REPLAY_NONCE
        }

        val respKey = cmd.responderId.joinToString("") { "%02x".format(it) }
        val prevAt = lastAcceptedAtByResponder[respKey]
        if (prevAt != null && (nowMonoMs - prevAt) < minIntervalMs) {
            return CommandVerifyStatus.REJECTED_RATE_LIMITED
        }

        if (seenNonces.size >= maxNonceCache) {
            seenNonces.iterator().let { it.next(); it.remove() }
        }
        seenNonces += nonceKey
        lastAcceptedAtByResponder[respKey] = nowMonoMs
        return CommandVerifyStatus.ACCEPTED
    }
}
