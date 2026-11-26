# Denetim Notu — Faz 1 Protokol Modülü (`:protocol`)

- **Durum:** DERLENDİ + TEST GEÇTİ (cihazsız tam doğrulandı — saf Kotlin JVM modülü, Android bağımlılığı yok)
- **Kapsam:** `ProtocolConstants`, `ProtocolModels`, `ProtocolCrypto`, `MiniBeaconCodec`, `FullPacketCodec`, `SeqWrapHelper` + 15 birim testi (`MiniBeaconCodecTest`, `FullPacketCodecTest`, `KisaIdAndSeqWrapTest`).

## 1. Neyi Doğruladım
- **31 Bayt Legacy Adv Sınırı (R-03):** Mini-Beacon üretici yükü sabit **19 bayt**; 3B otomatik `Flags` + 2B AD başlığı + 2B Company ID ile toplam **26 bayt** (`<= 26 B` hedefi, 31 B sınırının 5 B altında). `24B -> 31B` (geçer) ve `25B -> 32B` (kalır) sınır testiyle kanıtlandı.
- **160 Bayt Tam Paket Sınırı:** Sabit başlık (47B) + HMAC (8B) + ham ECDSA P-256 (64B) = 119B; değişken alan üst sınırı 41B. `160 B` (41B ASCII not) geçer, `161 B` (42B ASCII veya 21 Türkçe `ğ` = 42 UTF-8 bayt) `ProtocolException` fırlatır — birim testle kanıtlandı.
- **`kisa_id` ve `(kisa_id, seq)` Geçici Anahtarı (ADR-004):** `HMAC-SHA256(k_cihaz, message_id)[0..3]` deterministik ve oturuma özel; `SightingTempKey` içerik tabanlı `equals`/`hashCode` ile harita anahtarı olarak doğrulandı; `SeqWrapHelper` mod-256 `255 -> 0` taşmasını ve `age_min` önceliğini kanıtladı.
- **Standart Kriptografi:** Kendi kriptomuz yazılmadı; yalnızca standart JCA `HmacSHA256` (sabit zamanlı `MessageDigest.isEqual`), `SHA256withECDSA` (P-256 `secp256r1`, sabit 64B R||S biçimi) ve test `LocationSealer` için `AES/GCM/NoPadding` kullanıldı.
- **`LOCATION_PRIVACY_MODE` (ADR-005):** `PRECISE_PLAIN` ve `COARSE_PLAIN_PRECISE_SEALED` her iki kodekte de uygulandı; kaba modda açık koordinat 0.01° (~1.1 km) ızgarasına yuvarlanıyor, hassas koordinat `message_id` AAD ile mühürlenip geri açılabiliyor; bozulmuş mühür veya yanlış AAD reddediliyor.
- **Kötü Niyetli / Hatalı Girdi Testleri:** Kısa/uzun bayt dizisi, her baytta tek bit çevirme, yanlış anahtar, yanlış açık anahtar, bozuk imza, uyumsuz `kisa_id`, sürüm/pil/koordinat uç ve sınır dışı değerleri (`±90.0001`, `±180.0001`, `NaN`, `Infinity`, `seq=-1/256`, `age=-1/65536`) birim testle reddedildi.

## 2. Neyi Doğrulayamadım
- **Android Keystore `PacketSigner` Somut Sınıfı:** Faz 1 saf JVM arayüzü (`PacketSigner`) tanımlandı; Android Keystore (`AndroidKeyStore`, StrongBox/TEE) somut adaptörü gerçek cihaz gerektirdiği için Faz 2'ye bırakıldı.
- **Üretim Asimetrik Konum Mühürleme:** `COARSE_PLAIN_PRECISE_SEALED` modunda şu an test/referans amaçlı simetrik `AesGcmLocationSealer` var; üretimde yetkili sunucu açık anahtarıyla (ör. HPKE / Tink / libsodium sealed box) mühürleme ve KVKK varsayılanı karar bekliyor (ADR-005).
- **Sunucu Tarafı (Node/Python/Go) Çapraz Test Vektörleri:** Sunucu Faz 3 kapsamında olduğundan aynı bayt vektörlerinin sunucu tarafında çözülmesi henüz yapılmadı.

## 3. Kalan Riskler
- `COARSE_PLAIN_PRECISE_SEALED` modunda 36B mühürlü konum kullanıldığında 160B sınırı içinde not alanı 5 UTF-8 baytla sınırlı kalır; üretimde asimetrik mühür (ör. libsodium sealed box = 48B + 8B = 56B) kullanılacaksa 160B tam paket bütçesinin yeniden gözden geçirilmesi veya not alanının ayrı önceliklendirilmesi gerekir.
- Android API 26–35 gerçek cihazlarında `ScanRecord.bytes` içindeki üretici verisi kesiti Faz 0 Modül 2'de doğrulandıktan sonra kodek doğrudan bağlanmalıdır.
