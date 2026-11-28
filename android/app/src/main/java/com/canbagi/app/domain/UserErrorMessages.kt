package com.canbagi.app.domain

/**
 * Faz 9.1 Görev 8 — Panik anında kısa (<=120 karakter), teknik jargonsuz ve "ne yapmalıyım" içeren
 * Türkçe kullanıcı hata mesajları kataloğu.
 */
enum class UserErrorCase {
    SERVER_UNREACHABLE,
    REGISTRATION_RATE_LIMITED_429,
    REGISTRATION_REJECTED_400,
    UPLOAD_PERMANENT_REJECTED,
    BLUETOOTH_OFF_ON_SOS,
    PERMISSION_DENIED_PERMANENT,
    STORAGE_FULL,
    KEYSTORE_FAILURE,
    CONSENT_REVOKED_DURING_SOS
}

object UserErrorMessages {
    const val MAX_LENGTH: Int = 120

    fun messageFor(case: UserErrorCase): String = when (case) {
        UserErrorCase.SERVER_UNREACHABLE ->
            "Sunucuya ulaşılamadı. İnternet bağlantısını kontrol edin; çağrınız telefonda saklanır."
        UserErrorCase.REGISTRATION_RATE_LIMITED_429 ->
            "Çok sık deneme yapıldı. Bir dakika bekleyin ve yeniden deneyin."
        UserErrorCase.REGISTRATION_REJECTED_400 ->
            "Cihaz kaydı kabul edilmedi. Sunucu adresini kontrol edin veya yerel modda devam edin."
        UserErrorCase.UPLOAD_PERMANENT_REJECTED ->
            "Kayıt sunucu tarafından reddedildi. Tekrar gönderilmeyecek; yeni durum varsa tekrar deneyin."
        UserErrorCase.BLUETOOTH_OFF_ON_SOS ->
            "Bluetooth kapalı. Yardım yayını için Bluetooth'u açın veya 112'yi arayın."
        UserErrorCase.PERMISSION_DENIED_PERMANENT ->
            "Gerekli izinler kapalı. Ayarlar'dan Bluetooth ve konum izinlerini açın."
        UserErrorCase.STORAGE_FULL ->
            "Telefon depolaması dolu. Eski dosyaları temizleyin, ardından uygulamayı yeniden deneyin."
        UserErrorCase.KEYSTORE_FAILURE ->
            "Güvenlik anahtarı açılamadı. Telefonu yeniden başlatın ve tekrar deneyin; acilse 112'yi arayın."
        UserErrorCase.CONSENT_REVOKED_DURING_SOS ->
            "Açık rıza geri çekildiği için yayın durduruldu. Yeniden yayın için rızayı onaylayın veya 112'yi arayın."
    }
}
