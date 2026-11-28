package com.canbagi.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Faz 4.2 C1(a) & C3:
 * - Her mutasyon (CMD_M1..CMD_M6) YALNIZCA kendi tek sorumluluklu testiyle yakalanir.
 * - 30 altin vektor (15 gecerli + 15 gecersiz/saldiri) docs/golden/command_vectors.json'a uretilir.
 */
class CommandPacketCodecTest {

    private val serverSigner = JvmEcdsaP256Signer()
    private val responderSigner = JvmEcdsaP256Signer()
    private val responderId = DeviceIdDeriver.derive(responderSigner.publicKeyX509())
    private val targetKisa = byteArrayOf(0x11, 0x22, 0x33, 0x44)

    private fun makeCert(scopeMask: Int = CommandType.BEEP.scopeBit or CommandType.FLASH.scopeBit, ttl: Long = 43_200L): ByteArray =
        CommandPacketCodec.encodeAndSignCert(
            responderId = responderId,
            scopeMask = scopeMask,
            issuedAtEpochSec = 1_764_200_000L,
            ttlSeconds = ttl,
            responderPublicKeyX509 = responderSigner.publicKeyX509(),
            serverSigner = serverSigner
        )

    @Test
    fun c1_acceptsValidSignedCommand() {
        val cert = makeCert()
        val cmd = CommandPacketCodec.encodeAndSignCommand(CommandType.BEEP, targetKisa, ByteArray(8) { 1 }, 15, responderId, responderSigner)
        val v = OfflineCommandVerifier(serverSigner.publicKeyX509())
        assertEquals(CommandVerifyStatus.ACCEPTED, v.verify(cert, cmd, 10_000L, isLastBreathMode = false))
    }

    @Test
    fun c1_m6_rejectsInLastBreathMode() {
        val cert = makeCert()
        val cmd = CommandPacketCodec.encodeAndSignCommand(CommandType.BEEP, targetKisa, ByteArray(8) { 2 }, 10, responderId, responderSigner)
        val v = OfflineCommandVerifier(serverSigner.publicKeyX509())
        assertEquals(CommandVerifyStatus.REJECTED_LAST_BREATH_MODE, v.verify(cert, cmd, 10_000L, isLastBreathMode = true))
    }

    @Test
    fun c1_m1_rejectsInvalidCommandSignature() {
        val cert = makeCert()
        val cmd = CommandPacketCodec.encodeAndSignCommand(CommandType.BEEP, targetKisa, ByteArray(8) { 3 }, 10, responderId, responderSigner)
        val badCmd = cmd.copyOf().apply { this[size - 1] = (this[size - 1].toInt() xor 0xFF).toByte() }
        val v = OfflineCommandVerifier(serverSigner.publicKeyX509())
        assertEquals(CommandVerifyStatus.REJECTED_BAD_CMD_SIG, v.verify(cert, badCmd, 10_000L, isLastBreathMode = false))
    }

    @Test
    fun c1_rejectsInvalidCertSignature() {
        val cert = makeCert()
        val badCert = cert.copyOf().apply { this[size - 1] = (this[size - 1].toInt() xor 0xFF).toByte() }
        val cmd = CommandPacketCodec.encodeAndSignCommand(CommandType.BEEP, targetKisa, ByteArray(8) { 4 }, 10, responderId, responderSigner)
        val v = OfflineCommandVerifier(serverSigner.publicKeyX509())
        assertEquals(CommandVerifyStatus.REJECTED_BAD_CERT_SIG, v.verify(badCert, cmd, 10_000L, isLastBreathMode = false))
    }

    @Test
    fun c1_m2_rejectsExpiredCommandAge() {
        val cert = makeCert()
        val cmd = CommandPacketCodec.encodeAndSignCommand(CommandType.BEEP, targetKisa, ByteArray(8) { 5 }, 301, responderId, responderSigner)
        val v = OfflineCommandVerifier(serverSigner.publicKeyX509(), maxCommandAgeSec = 300)
        assertEquals(CommandVerifyStatus.REJECTED_EXPIRED_AGE, v.verify(cert, cmd, 10_000L, isLastBreathMode = false))
    }

    @Test
    fun c1_m4_rejectsOutOfScopeCommand() {
        val cert = makeCert(scopeMask = CommandType.BEEP.scopeBit)
        val cmd = CommandPacketCodec.encodeAndSignCommand(CommandType.VIBRATE, targetKisa, ByteArray(8) { 6 }, 5, responderId, responderSigner)
        val v = OfflineCommandVerifier(serverSigner.publicKeyX509())
        assertEquals(CommandVerifyStatus.REJECTED_OUT_OF_SCOPE, v.verify(cert, cmd, 10_000L, isLastBreathMode = false))
    }

    @Test
    fun c1_m3_rejectsReplayedNonce() {
        val cert = makeCert()
        val cmd = CommandPacketCodec.encodeAndSignCommand(CommandType.BEEP, targetKisa, ByteArray(8) { 7 }, 5, responderId, responderSigner)
        val v = OfflineCommandVerifier(serverSigner.publicKeyX509(), minIntervalMs = 1_000L)
        assertEquals(CommandVerifyStatus.ACCEPTED, v.verify(cert, cmd, 10_000L, isLastBreathMode = false))
        assertEquals(CommandVerifyStatus.REJECTED_REPLAY_NONCE, v.verify(cert, cmd, 25_000L, isLastBreathMode = false))
    }

    @Test
    fun c1_m5_rejectsRateLimitedBurst() {
        val cert = makeCert()
        val cmd1 = CommandPacketCodec.encodeAndSignCommand(CommandType.BEEP, targetKisa, ByteArray(8) { 8 }, 5, responderId, responderSigner)
        val cmd2 = CommandPacketCodec.encodeAndSignCommand(CommandType.FLASH, targetKisa, ByteArray(8) { 9 }, 5, responderId, responderSigner)
        val v = OfflineCommandVerifier(serverSigner.publicKeyX509(), minIntervalMs = 10_000L)
        assertEquals(CommandVerifyStatus.ACCEPTED, v.verify(cert, cmd1, 10_000L, isLastBreathMode = false))
        assertEquals(CommandVerifyStatus.REJECTED_RATE_LIMITED, v.verify(cert, cmd2, 15_000L, isLastBreathMode = false))
        assertEquals(CommandVerifyStatus.ACCEPTED, v.verify(cert, cmd2, 21_000L, isLastBreathMode = false))
    }

    @Test
    fun c3_generate30CommandGoldenVectorsJson() {
        val outFile = File("../../docs/golden/command_vectors.json")
        outFile.parentFile?.mkdirs()

        val allScopeCert = makeCert(scopeMask = 0x0F, ttl = 43_200L)
        val beepOnlyCert = makeCert(scopeMask = CommandType.BEEP.scopeBit, ttl = 60L)
        val otherResponder = JvmEcdsaP256Signer()
        val otherRespId = DeviceIdDeriver.derive(otherResponder.publicKeyX509())

        fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
        val entries = ArrayList<String>()

        // 15 valid vectors across all 4 command types, boundary ages (0, 1, 299, 300), different nonces/kisaIds
        val validSpecs = listOf(
            Triple(CommandType.BEEP, 0, allScopeCert),
            Triple(CommandType.FLASH, 1, allScopeCert),
            Triple(CommandType.VIBRATE, 15, allScopeCert),
            Triple(CommandType.QUIET, 30, allScopeCert),
            Triple(CommandType.BEEP, 60, beepOnlyCert),
            Triple(CommandType.BEEP, 299, allScopeCert),
            Triple(CommandType.FLASH, 300, allScopeCert),
            Triple(CommandType.VIBRATE, 120, allScopeCert),
            Triple(CommandType.QUIET, 45, allScopeCert),
            Triple(CommandType.BEEP, 5, beepOnlyCert),
            Triple(CommandType.FLASH, 10, allScopeCert),
            Triple(CommandType.VIBRATE, 25, allScopeCert),
            Triple(CommandType.QUIET, 250, allScopeCert),
            Triple(CommandType.BEEP, 180, allScopeCert),
            Triple(CommandType.FLASH, 90, allScopeCert)
        )
        validSpecs.forEachIndexed { idx, (type, age, cert) ->
            val kisa = byteArrayOf(idx.toByte(), 0x22, 0x33, (0x40 + idx).toByte())
            val nonce = ByteArray(8) { (idx * 7 + it).toByte() }
            val cmd = CommandPacketCodec.encodeAndSignCommand(type, kisa, nonce, age, responderId, responderSigner)
            entries += """    {"id": "CMD_V${"%02d".format(idx + 1)}_${type.name}_AGE$age", "cert_hex": "${cert.hex()}", "cmd_hex": "${cmd.hex()}", "expected": "ACCEPTED"}"""
        }

        // 15 invalid/attack vectors
        val baseCmd = CommandPacketCodec.encodeAndSignCommand(CommandType.BEEP, targetKisa, ByteArray(8) { 99 }, 20, responderId, responderSigner)
        val invalids = listOf(
            Triple("CMD_INV01_OUT_OF_SCOPE_FLASH", beepOnlyCert, CommandPacketCodec.encodeAndSignCommand(CommandType.FLASH, targetKisa, ByteArray(8) { 1 }, 10, responderId, responderSigner)) to "REJECTED_OUT_OF_SCOPE",
            Triple("CMD_INV02_OUT_OF_SCOPE_VIBRATE", beepOnlyCert, CommandPacketCodec.encodeAndSignCommand(CommandType.VIBRATE, targetKisa, ByteArray(8) { 2 }, 10, responderId, responderSigner)) to "REJECTED_OUT_OF_SCOPE",
            Triple("CMD_INV03_OUT_OF_SCOPE_QUIET", beepOnlyCert, CommandPacketCodec.encodeAndSignCommand(CommandType.QUIET, targetKisa, ByteArray(8) { 3 }, 10, responderId, responderSigner)) to "REJECTED_OUT_OF_SCOPE",
            Triple("CMD_INV04_EXPIRED_AGE_301", allScopeCert, CommandPacketCodec.encodeAndSignCommand(CommandType.BEEP, targetKisa, ByteArray(8) { 4 }, 301, responderId, responderSigner)) to "REJECTED_EXPIRED_AGE",
            Triple("CMD_INV05_EXPIRED_GT_CERT_TTL", beepOnlyCert, CommandPacketCodec.encodeAndSignCommand(CommandType.BEEP, targetKisa, ByteArray(8) { 5 }, 61, responderId, responderSigner)) to "REJECTED_EXPIRED_AGE",
            Triple("CMD_INV06_BAD_CMD_SIG_LAST_BYTE", allScopeCert, baseCmd.copyOf().apply { this[89] = (this[89].toInt() xor 0x01).toByte() }) to "REJECTED_BAD_CMD_SIG",
            Triple("CMD_INV07_BAD_CMD_SIG_FIRST_BYTE", allScopeCert, baseCmd.copyOf().apply { this[26] = (this[26].toInt() xor 0x80).toByte() }) to "REJECTED_BAD_CMD_SIG",
            Triple("CMD_INV08_BAD_CERT_SIG", allScopeCert.copyOf().apply { this[size - 1] = (this[size - 1].toInt() xor 0x01).toByte() }, baseCmd) to "REJECTED_BAD_CERT_SIG",
            Triple("CMD_INV09_RESPONDER_ID_MISMATCH", allScopeCert, CommandPacketCodec.encodeAndSignCommand(CommandType.BEEP, targetKisa, ByteArray(8) { 6 }, 10, otherRespId, otherResponder)) to "REJECTED_RESPONDER_MISMATCH",
            Triple("CMD_INV10_BAD_CERT_MAGIC", allScopeCert.copyOf().apply { this[0] = 0x00 }, baseCmd) to "BAD_CERT_HDR",
            Triple("CMD_INV11_BAD_CMD_MAGIC", allScopeCert, baseCmd.copyOf().apply { this[0] = 0x00 }) to "BAD_CMD_HDR",
            Triple("CMD_INV12_BAD_CMD_VERSION", allScopeCert, baseCmd.copyOf().apply { this[2] = 0x02 }) to "BAD_CMD_HDR",
            Triple("CMD_INV13_UNKNOWN_CMD_TYPE", allScopeCert, baseCmd.copyOf().apply { this[3] = 0x7F }) to "BAD_CMD_TYPE",
            Triple("CMD_INV14_TRUNCATED_CMD", allScopeCert, baseCmd.copyOfRange(0, 80)) to "BAD_CMD_HDR",
            Triple("CMD_INV15_TRAILING_BYTE_CMD", allScopeCert, baseCmd + byteArrayOf(0x00)) to "BAD_CMD_HDR"
        )
        for ((triple, exp) in invalids) {
            val (id, cert, cmd) = triple
            entries += """    {"id": "$id", "cert_hex": "${cert.hex()}", "cmd_hex": "${cmd.hex()}", "expected": "$exp"}"""
        }

        val json = "{\n  \"spec\": \"COMMAND_V1\",\n  \"warning\": \"TEST_ONLY_FIXED_KEYS_NEVER_USE_IN_PROD\",\n  \"server_pub_x509_hex\": \"${serverSigner.publicKeyX509().hex()}\",\n  \"vectors\": [\n" +
            entries.joinToString(",\n") + "\n  ]\n}\n"
        outFile.writeText(json, Charsets.UTF_8)
        assertEquals(30, entries.size)
        assertTrue(outFile.exists())
    }
}
