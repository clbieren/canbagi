package com.canbagi.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CommandPacketCodecTest {

    private val serverSigner = JvmEcdsaP256Signer()
    private val responderSigner = JvmEcdsaP256Signer()
    private val responderId = DeviceIdDeriver.derive(responderSigner.publicKeyX509())
    private val targetKisa = byteArrayOf(0x11, 0x22, 0x33, 0x44)

    @Test
    fun offlineVerify_acceptsValid_andRejectsLastBreath_badSig_expired_scope_replay_rateLimit() {
        val certBytes = CommandPacketCodec.encodeAndSignCert(
            responderId = responderId,
            scopeMask = CommandType.BEEP.scopeBit or CommandType.FLASH.scopeBit,
            issuedAtEpochSec = 1_764_200_000L,
            ttlSeconds = 43_200L,
            responderPublicKeyX509 = responderSigner.publicKeyX509(),
            serverSigner = serverSigner
        )
        val n1 = ByteArray(8) { (it + 1).toByte() }
        val cmdBeep = CommandPacketCodec.encodeAndSignCommand(CommandType.BEEP, targetKisa, n1, 15, responderId, responderSigner)
        val verifier = OfflineCommandVerifier(serverSigner.publicKeyX509(), maxCommandAgeSec = 300, minIntervalMs = 10_000L)

        // 1) Son nefes modunda reddet
        assertEquals(CommandVerifyStatus.REJECTED_LAST_BREATH_MODE, verifier.verify(certBytes, cmdBeep, 10_000L, isLastBreathMode = true))

        // 2) Gecerli komut kabul
        assertEquals(CommandVerifyStatus.ACCEPTED, verifier.verify(certBytes, cmdBeep, 10_000L, isLastBreathMode = false))

        // 3) Replay nonce reddi
        assertEquals(CommandVerifyStatus.REJECTED_REPLAY_NONCE, verifier.verify(certBytes, cmdBeep, 25_000L, isLastBreathMode = false))

        // 4) Hiz siniri (<10 sn icinde yeni nonce)
        val n2 = ByteArray(8) { (it + 20).toByte() }
        val cmdFlashFast = CommandPacketCodec.encodeAndSignCommand(CommandType.FLASH, targetKisa, n2, 5, responderId, responderSigner)
        assertEquals(CommandVerifyStatus.REJECTED_RATE_LIMITED, verifier.verify(certBytes, cmdFlashFast, 15_000L, isLastBreathMode = false))
        assertEquals(CommandVerifyStatus.ACCEPTED, verifier.verify(certBytes, cmdFlashFast, 25_000L, isLastBreathMode = false))

        // 5) Kapsam disi (VIBRATE sertifikada yok)
        val n3 = ByteArray(8) { (it + 30).toByte() }
        val cmdVibrate = CommandPacketCodec.encodeAndSignCommand(CommandType.VIBRATE, targetKisa, n3, 5, responderId, responderSigner)
        assertEquals(CommandVerifyStatus.REJECTED_OUT_OF_SCOPE, verifier.verify(certBytes, cmdVibrate, 40_000L, isLastBreathMode = false))

        // 6) Yas tabanli sure asimi (age > 300s)
        val n4 = ByteArray(8) { (it + 40).toByte() }
        val cmdOld = CommandPacketCodec.encodeAndSignCommand(CommandType.BEEP, targetKisa, n4, 301, responderId, responderSigner)
        assertEquals(CommandVerifyStatus.REJECTED_EXPIRED_AGE, verifier.verify(certBytes, cmdOld, 60_000L, isLastBreathMode = false))

        // 7) Bozuk komut imzasi
        val badCmdSig = cmdBeep.copyOf().apply { this[this.size - 1] = (this[this.size - 1].toInt() xor 0xFF).toByte() }
        assertEquals(CommandVerifyStatus.REJECTED_BAD_CMD_SIG, verifier.verify(certBytes, badCmdSig, 80_000L, isLastBreathMode = false))

        // 8) Bozuk sertifika imzasi
        val badCertSig = certBytes.copyOf().apply { this[this.size - 1] = (this[this.size - 1].toInt() xor 0xFF).toByte() }
        assertEquals(CommandVerifyStatus.REJECTED_BAD_CERT_SIG, verifier.verify(badCertSig, cmdBeep, 90_000L, isLastBreathMode = false))
    }

    @Test
    fun generateCommandGoldenVectorsJson() {
        val outFile = File("../../docs/golden/command_vectors.json")
        outFile.parentFile?.mkdirs()

        val certBytes = CommandPacketCodec.encodeAndSignCert(
            responderId = responderId,
            scopeMask = CommandType.BEEP.scopeBit or CommandType.FLASH.scopeBit,
            issuedAtEpochSec = 1_764_200_000L,
            ttlSeconds = 43_200L,
            responderPublicKeyX509 = responderSigner.publicKeyX509(),
            serverSigner = serverSigner
        )
        val cmdOk = CommandPacketCodec.encodeAndSignCommand(CommandType.BEEP, targetKisa, ByteArray(8) { 1 }, 20, responderId, responderSigner)
        val cmdScope = CommandPacketCodec.encodeAndSignCommand(CommandType.QUIET, targetKisa, ByteArray(8) { 2 }, 20, responderId, responderSigner)
        val cmdExp = CommandPacketCodec.encodeAndSignCommand(CommandType.BEEP, targetKisa, ByteArray(8) { 3 }, 350, responderId, responderSigner)
        val cmdBadSig = cmdOk.copyOf().apply { this[89] = (this[89].toInt() xor 0x01).toByte() }
        val certBadSig = certBytes.copyOf().apply { this[this.size - 1] = (this[this.size - 1].toInt() xor 0x01).toByte() }

        fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
        val json = buildString {
            appendLine("{")
            appendLine("  \"spec\": \"COMMAND_V1\",")
            appendLine("  \"warning\": \"TEST_ONLY_FIXED_KEYS_NEVER_USE_IN_PROD\",")
            appendLine("  \"server_pub_x509_hex\": \"${serverSigner.publicKeyX509().hex()}\",")
            appendLine("  \"vectors\": [")
            appendLine("    {\"id\": \"CMD_V01_VALID_BEEP\", \"cert_hex\": \"${certBytes.hex()}\", \"cmd_hex\": \"${cmdOk.hex()}\", \"expected\": \"ACCEPTED\"},")
            appendLine("    {\"id\": \"CMD_INV01_OUT_OF_SCOPE\", \"cert_hex\": \"${certBytes.hex()}\", \"cmd_hex\": \"${cmdScope.hex()}\", \"expected\": \"REJECTED_OUT_OF_SCOPE\"},")
            appendLine("    {\"id\": \"CMD_INV02_EXPIRED_AGE\", \"cert_hex\": \"${certBytes.hex()}\", \"cmd_hex\": \"${cmdExp.hex()}\", \"expected\": \"REJECTED_EXPIRED_AGE\"},")
            appendLine("    {\"id\": \"CMD_INV03_BAD_CMD_SIG\", \"cert_hex\": \"${certBytes.hex()}\", \"cmd_hex\": \"${cmdBadSig.hex()}\", \"expected\": \"REJECTED_BAD_CMD_SIG\"},")
            appendLine("    {\"id\": \"CMD_INV04_BAD_CERT_SIG\", \"cert_hex\": \"${certBadSig.hex()}\", \"cmd_hex\": \"${cmdOk.hex()}\", \"expected\": \"REJECTED_BAD_CERT_SIG\"}")
            appendLine("  ]")
            appendLine("}")
        }
        outFile.writeText(json, Charsets.UTF_8)
        assertTrue(outFile.exists())
    }
}
