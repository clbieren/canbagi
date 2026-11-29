package com.canbagi.app.domain

enum class HmacImportMode {
    KEYSTORE_DIRECT,
    AES_GCM_WRAPPED_FILE,
    UNREGISTERED_FALLBACK
}

data class HmacImportOutcome(
    val mode: HmacImportMode,
    val userMessage: String?,
    val errorNote: String?
)

/**
 * Faz 9.5 G7 — Keystore HMAC içe aktarım yedek zinciri (çökmez):
 * (0) Doğrudan Android Keystore HMAC içe aktarımı
 * (1) Başarısızsa: AES-GCM Keystore anahtarıyla sarılı uygulama içi dosya anahtarı
 * (2) O da başarısızsa: kayıtsız yerel mod (uygulama çökmez, kullanıcıya kısa mesaj + Seans Raporu kaydı)
 */
class ResilientHmacKeyImporter(
    private val importDirectKeystore: (ByteArray) -> Unit,
    private val importAesGcmWrappedFile: (ByteArray) -> Unit,
    private val onFallbackLogged: (HmacImportMode, String) -> Unit = { _, _ -> }
) {
    fun importKey(rawKey32: ByteArray): HmacImportOutcome {
        require(rawKey32.size == 32) { "k_cihaz tam 32 bayt olmalıdır" }
        val directErr = runCatching { importDirectKeystore(rawKey32.copyOf()) }.exceptionOrNull()
        if (directErr == null) {
            rawKey32.fill(0)
            return HmacImportOutcome(HmacImportMode.KEYSTORE_DIRECT, userMessage = null, errorNote = null)
        }
        val wrappedErr = runCatching { importAesGcmWrappedFile(rawKey32.copyOf()) }.exceptionOrNull()
        rawKey32.fill(0)
        if (wrappedErr == null) {
            val detail = "direct_hmac_failed:${directErr.javaClass.simpleName}"
            onFallbackLogged(HmacImportMode.AES_GCM_WRAPPED_FILE, detail)
            return HmacImportOutcome(
                mode = HmacImportMode.AES_GCM_WRAPPED_FILE,
                userMessage = "Cihaz anahtarı yedek modda çalışıyor.",
                errorNote = detail
            )
        }
        val detail = "direct=${directErr.javaClass.simpleName};wrapped=${wrappedErr.javaClass.simpleName}"
        onFallbackLogged(HmacImportMode.UNREGISTERED_FALLBACK, detail)
        return HmacImportOutcome(
            mode = HmacImportMode.UNREGISTERED_FALLBACK,
            userMessage = "Cihaz kaydı yapılamadı; yerel modda çalışıyor.",
            errorNote = detail
        )
    }
}

data class LocalStoreOpenOutcome(
    val store: LocalStore,
    val isPersistentEncrypted: Boolean,
    val userMessage: String?,
    val errorNote: String?
)

/**
 * Faz 9.5 G7 — SQLCipher/Room açılamazsa uygulama ÇÖKMEZ; bellek içi yedek depoya düşer,
 * "Kayıtlar açılamadı" mesajı döner ve SOS yayını çalışmaya devam eder.
 */
class ResilientLocalStoreOpener(
    private val openEncryptedStore: () -> LocalStore,
    private val createInMemoryFallback: () -> LocalStore,
    private val onStoreFallbackLogged: (String) -> Unit = {}
) {
    fun openSafely(): LocalStoreOpenOutcome {
        return try {
            LocalStoreOpenOutcome(
                store = openEncryptedStore(),
                isPersistentEncrypted = true,
                userMessage = null,
                errorNote = null
            )
        } catch (t: Throwable) {
            val detail = "sqlcipher_open_failed:${t.javaClass.simpleName}"
            onStoreFallbackLogged(detail)
            LocalStoreOpenOutcome(
                store = createInMemoryFallback(),
                isPersistentEncrypted = false,
                userMessage = "Kayıtlar açılamadı. Yardım çağrınız yine de yayınlanabilir.",
                errorNote = detail
            )
        }
    }
}
