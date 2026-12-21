package com.canbagi.server.crypto

import com.canbagi.protocol.DeviceIdDeriver
import com.canbagi.protocol.JvmEcdsaP256Signer
import com.canbagi.protocol.JvmEcdsaP256Verifier
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPair
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import org.bouncycastle.jce.ECNamedCurveTable
import org.bouncycastle.math.ec.FixedPointCombMultiplier
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * k_cihaz anahtar sarma soyutlaması (KMS sonra bağlanır; testte AES-256-GCM kullanılır).
 */
interface KeyWrapper {
    val keyVersion: String
    fun wrap(plainKey: ByteArray): ByteArray
    fun unwrap(wrappedBlob: ByteArray): ByteArray
}

/**
 * Yerel/test amaçlı AES-256-GCM anahtar sarıcı (12 B IV + CT||TAG).
 */
class AesGcmKeyWrapper(
    masterKeyBytes: ByteArray,
    override val keyVersion: String = "test-aes256-v1"
) : KeyWrapper {
    private val secretKey: SecretKeySpec
    private val random = SecureRandom()

    init {
        require(masterKeyBytes.size == 32) { "Anahtar sarma master key 32 bayt olmalıdır" }
        secretKey = SecretKeySpec(masterKeyBytes, "AES")
    }

    companion object {
        val INSECURE_DEV_DEFAULT_KEY: ByteArray = ByteArray(32) { (0x33 + it).toByte() }
    }

    override fun wrap(plainKey: ByteArray): ByteArray {
        val iv = ByteArray(12).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plainKey)
        return iv + ct
    }

    override fun unwrap(wrappedBlob: ByteArray): ByteArray {
        require(wrappedBlob.size > 12 + 16) { "Bozuk sarılmış anahtar verisi" }
        val iv = wrappedBlob.copyOfRange(0, 12)
        val ct = wrappedBlob.copyOfRange(12, wrappedBlob.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        return cipher.doFinal(ct)
    }
}

/**
 * Sunucu ACK imzalayıcı soyutlaması (ayrı sunucu anahtarı; HSM/KMS sonra).
 */
interface AckSigner {
    fun publicKeyX509(): ByteArray
    fun signAck(ackId: String, targetId: String, issuedAtEpochSec: Long): ByteArray
    fun signRaw(payload: ByteArray): ByteArray
}

class EcdsaAckSigner(
    private val signer: JvmEcdsaP256Signer = JvmEcdsaP256Signer()
) : AckSigner {
    override fun publicKeyX509(): ByteArray = signer.publicKeyX509()

    override fun signAck(ackId: String, targetId: String, issuedAtEpochSec: Long): ByteArray {
        val canonical = "CANBAGI_ACK_V1|$ackId|$targetId|$issuedAtEpochSec".toByteArray(Charsets.UTF_8)
        return signer.sign(canonical)
    }

    override fun signRaw(payload: ByteArray): ByteArray = signer.sign(payload)

    companion object {
        fun fromPkcs8Base64(pkcs8B64: String): EcdsaAckSigner {
            val der = Base64.getDecoder().decode(pkcs8B64.trim())
            val kf = KeyFactory.getInstance("EC")
            val priv = kf.generatePrivate(PKCS8EncodedKeySpec(der)) as? ECPrivateKey
                ?: throw IllegalArgumentException("P-256 EC özel anahtarı bekleniyor")
            val bcSpec = ECNamedCurveTable.getParameterSpec("secp256r1")
            val q = FixedPointCombMultiplier().multiply(bcSpec.g, priv.s).normalize()
            val pubPoint = ECPoint(q.affineXCoord.toBigInteger(), q.affineYCoord.toBigInteger())
            val params = AlgorithmParameters.getInstance("EC").apply {
                init(ECGenParameterSpec("secp256r1"))
            }.getParameterSpec(ECParameterSpec::class.java)
            val pub = kf.generatePublic(ECPublicKeySpec(pubPoint, params)) as ECPublicKey
            return EcdsaAckSigner(JvmEcdsaP256Signer(KeyPair(pub, priv)))
        }

        fun verifyAck(
            ackId: String,
            targetId: String,
            issuedAtEpochSec: Long,
            signature64: ByteArray,
            serverPublicKeyX509: ByteArray
        ): Boolean {
            val canonical = "CANBAGI_ACK_V1|$ackId|$targetId|$issuedAtEpochSec".toByteArray(Charsets.UTF_8)
            return JvmEcdsaP256Verifier.verify(canonical, signature64, serverPublicKeyX509)
        }
    }
}

/**
 * P-256 (secp256r1) 33 B sıkıştırılmış SEC1 <-> 91 B X.509 SPKI DER dönüştürücü.
 * Standart JCA EC parametrelerini kullanır; kendi kriptosunu icat etmez.
 */
object P256KeyUtils {
    private val p256Params: ECParameterSpec by lazy {
        val params = AlgorithmParameters.getInstance("EC")
        params.init(ECGenParameterSpec("secp256r1"))
        params.getParameterSpec(ECParameterSpec::class.java)
    }

    private val P: BigInteger = BigInteger(
        "FFFFFFFF00000001000000000000000000000000FFFFFFFFFFFFFFFFFFFFFFFF", 16
    )
    private val A: BigInteger = P.subtract(BigInteger.valueOf(3))
    private val B: BigInteger = BigInteger(
        "5AC635D8AA3A93E7B3EBBD55769886BC651D06B0CC53B0F63BCE3C3E27D2604B", 16
    )
    // P ≡ 3 (mod 4) olduğundan karekök: rhs^((P+1)/4) mod P
    private val SQRT_EXP: BigInteger = P.add(BigInteger.ONE).shiftRight(2)

    data class ParsedP256Key(
        val x509Spki: ByteArray,
        val compressed33: ByteArray,
        val deviceIdFromSpki: ByteArray,
        val deviceIdFromCompressed: ByteArray
    )

    fun parsePublicKey(rawBytes: ByteArray): ParsedP256Key {
        val ecPub: ECPublicKey = when (rawBytes.size) {
            33 -> decompress33ToEcPublicKey(rawBytes)
            else -> {
                val kf = KeyFactory.getInstance("EC")
                val pub = kf.generatePublic(X509EncodedKeySpec(rawBytes)) as? ECPublicKey
                    ?: throw IllegalArgumentException("P-256 EC açık anahtarı bekleniyor")
                validateOnCurve(pub.w)
                pub
            }
        }
        val spki = ecPub.encoded
        val compressed = compressEcPublicKey(ecPub)
        return ParsedP256Key(
            x509Spki = spki,
            compressed33 = compressed,
            deviceIdFromSpki = DeviceIdDeriver.derive(spki),
            deviceIdFromCompressed = DeviceIdDeriver.derive(compressed)
        )
    }

    fun decompress33ToX509(compressed33: ByteArray): ByteArray =
        decompress33ToEcPublicKey(compressed33).encoded

    private fun decompress33ToEcPublicKey(compressed: ByteArray): ECPublicKey {
        require(compressed.size == 33) { "Sıkıştırılmış P-256 anahtarı 33 bayt olmalıdır" }
        val prefix = compressed[0].toInt() and 0xFF
        require(prefix == 0x02 || prefix == 0x03) { "Geçersiz SEC1 sıkıştırma öneki: $prefix" }

        val x = BigInteger(1, compressed.copyOfRange(1, 33))
        require(x < P) { "x koordinatı alan dışı" }

        val rhs = x.modPow(BigInteger.valueOf(3), P)
            .add(A.multiply(x))
            .add(B)
            .mod(P)
        var y = rhs.modPow(SQRT_EXP, P)
        require(y.modPow(BigInteger.TWO, P) == rhs) { "Nokta P-256 eğrisi üzerinde değil" }

        val wantOdd = (prefix == 0x03)
        if (y.testBit(0) != wantOdd) {
            y = P.subtract(y)
        }

        val point = ECPoint(x, y)
        validateOnCurve(point)
        val kf = KeyFactory.getInstance("EC")
        return kf.generatePublic(ECPublicKeySpec(point, p256Params)) as ECPublicKey
    }

    private fun compressEcPublicKey(pub: ECPublicKey): ByteArray {
        val xBytes = toFixed32(pub.w.affineX)
        val prefix: Byte = if (pub.w.affineY.testBit(0)) 0x03 else 0x02
        return byteArrayOf(prefix) + xBytes
    }

    private fun validateOnCurve(point: ECPoint) {
        val x = point.affineX
        val y = point.affineY
        require(x >= BigInteger.ZERO && x < P && y >= BigInteger.ZERO && y < P) { "Koordinat aralık dışı" }
        val lhs = y.modPow(BigInteger.TWO, P)
        val rhs = x.modPow(BigInteger.valueOf(3), P).add(A.multiply(x)).add(B).mod(P)
        require(lhs == rhs) { "Nokta P-256 eğrisi üzerinde değil" }
    }

    private fun toFixed32(v: BigInteger): ByteArray {
        val raw = v.toByteArray()
        return when {
            raw.size == 32 -> raw
            raw.size == 33 && raw[0] == 0.toByte() -> raw.copyOfRange(1, 33)
            raw.size < 32 -> ByteArray(32 - raw.size) + raw
            else -> throw IllegalArgumentException("Koordinat 32 bayttan büyük")
        }
    }
}

object HexUtils {
    fun toHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    fun fromHex(hex: String): ByteArray {
        require(hex.length % 2 == 0) { "Hex uzunluğu çift olmalıdır" }
        return ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
