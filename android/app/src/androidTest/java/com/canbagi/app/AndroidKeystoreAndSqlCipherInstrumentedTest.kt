package com.canbagi.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.canbagi.app.platform.AndroidPacketSigner
import com.canbagi.app.platform.CanBagiDatabase
import com.canbagi.app.platform.RoomSqlCipherLocalStore
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import com.canbagi.core.UpsertResult
import com.canbagi.protocol.JvmEcdsaP256Verifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Faz 2 B3 — CİHAZ TESTİ BEKLİYOR (koşulmadı; gerçek Android cihazda androidTest olarak çalıştırılır).
 * Android Keystore ECDSA P-256 (StrongBox/TEE) ve Room + SQLCipher + Keystore AES-GCM anahtar sarmalamasını doğrular.
 */
class AndroidKeystoreAndSqlCipherInstrumentedTest {

    @Test
    fun androidKeystoreSigner_signsAndVerifiesWithProtocolVerifier() {
        val signer = AndroidPacketSigner(keyAlias = "canbagi_instrumented_test_ecdsa")
        val payload = "CANBAGI_KEYSTORE_TEST".toByteArray(Charsets.UTF_8)
        val rawSig64 = signer.sign(payload)
        assertEquals(64, rawSig64.size)
        assertTrue(JvmEcdsaP256Verifier.verify(payload, rawSig64, signer.publicKeyX509()))
    }

    @Test
    fun roomSqlCipherLocalStore_persistsEncryptedRecordAndAck() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = CanBagiDatabase.openEncrypted(context)
        try {
            val store = RoomSqlCipherLocalStore(db)
            val rec = StoredMessageRecord(
                key = "msg:instr_test_1",
                messageIdHex = "instr_test_1",
                kisaIdHex = "01020304",
                seq = 1,
                ageMinutes = 0,
                batteryPercent = 80,
                payloadBytes = ByteArray(140) { 0x55 },
                trustLevel = TrustLevel.HIGH_REGISTERED,
                isTombstone = false,
                firstSeenMs = 1_000L,
                lastUpdatedMs = 1_000L
            )
            assertEquals(UpsertResult.INSERTED, store.upsert(rec, 1_000L))
            store.recordServerAck(rec.key, 2_000L)
            assertTrue(store.isAcked(rec.key))
        } finally {
            db.close()
        }
    }
}
