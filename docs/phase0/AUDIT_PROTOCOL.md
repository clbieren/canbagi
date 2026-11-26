# Dürüst Denetim Notu — Faz 1 Protokol Modülü v1.1 (`:protocol`)

- **Durum:** DERLENDİ + TEST GEÇTİ (Saf Kotlin JVM modülü, Android bağımlılığı yok; bkz. [docs/PROTOCOL_V1_1.md](../PROTOCOL_V1_1.md))
- **Önceki Hata Düzeltmesi:** 2026-11-26 ilk nihai rapordaki "Rapora uyum: UYUMLU" tablosu yanlıştı; çünkü v1.0 kodunda `device_id` yoktu, kaba ızgara `0.01°` (~1.1 km) idi, Mini-Beacon'da tasarım dışı `urgency` vardı, `people_count`/`accuracy_log` yoktu, TLV yoktu, Tam Paket tavanı 160 B idi ve test sealer ana kaynak setindeydi. Bu belgede her madde **kanıtıyla birlikte** yeniden değerlendirilmiştir.

---

## 1. Tasarım Belgesi vs Protokol v1.1 Madde Madde Uyum Tablosu

| Bölüm | Gereksinim / Tasarım Maddesi | v1.1 Durumu | Kanıt / Gerekçe |
|-------|------------------------------|-------------|-----------------|
| **10.2** | Proje adı CanBağı, `com.canbagi.app`, ASCII yol, `ACTION_CALL`/`CALL_PHONE` yok, TEST bayrağı | **uyumlu** | `ProtocolConstants.FLAG_IS_TEST`, `git grep` taramasında `AfetMesh=0`, `ACTION_CALL=0`, `CALL_PHONE=0` (kod/manifest) |
| **10.3** | Mini-Beacon 31 B BLE Legacy sınırı (3 B otomatik `Flags` dahil) | **uyumlu** | 20 B yük + 7 B çerçeve = **27 B ≤ 31 B**; `MiniBeaconCodecTest.legacyAdvByteLimits_v11Payload20BFits31BAndOverflowFails` (31 B geçer, 32 B kalır) |
| **10.3** | Mini-Beacon alanları: `people_count` (4 bit, 15=yok), `pil` (4 bit, %6 adım, 15=yok), `accuracy_log` (1 B, 1 m–10 km), `urgency` yok | **uyumlu** | `MiniBeaconCodec.kt`, `AccuracyLogCodec`, `MiniBeaconCodecTest` (round-trip + sentinel + sınır testleri) |
| **10.3** | Mini-Beacon konum çözünürlüğü (tasarım hedefi ~1.2–2.4 m vs v1.1 `1e-4°` ~11 m) | **bilinçli sapma (ADR-009)** | 31 B bütçesinde 4 B pay bırakmak ve açık Legacy yayında santimetre hassasiyeti ifşa etmemek için `int24` `1e-4°` (~11 m) seçildi; hassas `1e-7°` Tam Paket'tedir |
| **10.3** | Tam Paket `device_id` (8 B = `SHA-256(pubKey)[0..7]`) | **uyumlu** | `DeviceIdDeriver.derive`, `FullPacketCodec.encode/decode` doğrulaması, `FullPacketCodecTest` |
| **10.3** | Tam Paket üst sınırı 200 B, `sealed_key_id` (1 B), `note` + isteğe bağlı TLV (`0x01..0x04`) | **uyumlu** | `FULL_PACKET_MAX_BYTES=200`; `FullPacketCodecTest.fullPacketSizeBoundary_200PassesAnd201Fails` (200 B geçer, 201 B kalır); `tlv_skipsUnknownTypesForForwardCompatibilityAndRejectsMalformedTlvs` |
| **10.3** | `created_epoch_sec` yalnızca İPUCU; mutlak zamanı sunucu kurar | **uyumlu** | Alan `createdEpochSecHint` olarak adlandırıldı ve `docs/PROTOCOL_V1_1.md` + KDoc içinde belgelendi |
| **10.3** | `kisa_id = HMAC-SHA256(k_cihaz, message_id)[0..3]`, `(kisa_id, seq)` geçici anahtarı, `age_min` + mod-256 taşma | **uyumlu** | `KisaIdDeriver`, `SightingTempKey`, `SeqWrapHelper`, `KisaIdAndSeqWrapTest` |
| **10.3 / 10.5** | `k_cihaz` sağlama (provisioning) ve çevrimdışı ilk kurulumda HMAC üretimi | **sapma, karar bekliyor (ADR-010)** | Keystore simetrik anahtar dışa aktarılamaz; çevrimiçi ön-kayıt vs çevrimdışı fallback Faz 3'te karara bağlanacak |
| **10.5 / 5.2** | `LOCATION_PRIVACY_MODE` ve kaba konum ızgarası `0.001°` (~110 m) | **uyumlu (üretim varsayılanı karar bekliyor — ADR-005)** | `COARSE_GRID_DEGREES = 0.001` (`GeoPoint.toCoarse()`), her iki kodekte testli; üretim KVKK varsayılanı karar bekliyor |
| **10.5 / 5.2** | Test amaçlı 36 B AES-GCM sealer'ın üretim/release derlemesinde yasaklanması | **uyumlu** | `AesGcmLocationSealer` yalnızca `protocol/src/test/kotlin` içindedir + `:app:verifyNoTestCryptoInRelease` ihlalde derlemeyi kırar (M5 mutasyon testiyle kanıtlandı) |
| **5.2** | Standart kriptografi (kendi kriptosu yok), gerçek konum/kişisel veri yok | **uyumlu** | Yalnızca JCA `HmacSHA256`, `SHA256withECDSA` (P-256), `SHA-256`; Android Keystore adaptörü Faz 2'de |
| **Araç Zinciri** | Gradle 8.9 yerine 8.14 kullanımı | **bilinçli sapma (ADR-008)** | AGP 8.7.3 + JDK 21 uyumu için Gradle 8.14 sabitlendi |

---

## 2. Doğrulanan Test ve Kapsam Kanıtları
- **500x ECDSA Stres Testi:** `EcdsaSignatureFormatStressTest` — 500 rastgele P-256 imzada DER <-> 64 B ham `R||S` dönüşümü ve doğrulama geçti.
- **Mutasyon Testleri ("Testleri Test Et"):** 4 kasıtlı protokol hatası + 1 release sealer ihlali enjekte edildi; 5/5'i ilgili test/görev tarafından yakalandı (`EXIT=1`) ve geri alındı.
- **Kalan Riskler:** Android Keystore `PacketSigner` somut sınıfı Faz 2'de gerçek cihazda doğrulanacak; sunucu (Faz 3) çapraz bayt vektörü testleri henüz yok.
