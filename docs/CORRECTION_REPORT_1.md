# CanBağı — Düzeltme Turu 1 Raporu (`CORRECTION_REPORT_1`)

- **Tarih:** 2026-11-26
- **Kapsam:** Yalnızca Düzeltme Turu 1 maddeleri (Ortam/ADR, Protokol Sözleşmesi v1.1, Modül 6 eşzamanlılık düzeltmesi, JaCoCo + 500x ECDSA + mutasyon testleri + test envanteri, dürüst denetim). **Faz 2'ye GEÇİLMEDİ.**

---

## 1. Yapılanlar (Commit Bazlı)

| Commit | İçerik |
|--------|--------|
| `f8f36a4` | Ortam yol denetimi (izlenen dosyalarda makineye özgü yol = **0**), [README.md](../README.md) JDK/araç sürüm belgesi, **ADR-008** (Gradle 8.14 sapması), **ADR-009** (Mini-Beacon `1e-4°` ~11 m bilinçli sapması), **ADR-010** (`k_cihaz` provisioning Faz 3 açık sorusu) |
| `ee3fb2e` | [PROTOCOL_V1_1.md](PROTOCOL_V1_1.md) ve `:protocol` v1.1 uygulaması: `device_id` (8 B), `0.001°` (~110 m) kaba ızgara, Mini-Beacon'dan `urgency` kaldırılıp `people_count` (4 bit) + `pil` (4 bit %6 adım) + `accuracy_log` (1 B, 1 m–10 km) eklenmesi (20 B yük / 27 B ≤ 31 B), Tam Paket 200 B sınırı + `sealed_key_id` (1 B) + isteğe bağlı TLV (`0x01..0x04`, bilinmeyen atlama / bozuk reddi), `createdEpochSecHint` (İPUCU), `AesGcmLocationSealer`'ın yalnızca test kaynak setine taşınması + `:app:verifyNoTestCryptoInRelease` görevi, JaCoCo, 500x ECDSA stres testi |
| `9a60deb` | Modül 6 GATT eşzamanlılık düzeltmesi: Android'den bağımsız, tek seri yürütücü üzerinde çalışan `GattBenchmarkCoordinator` (`attemptToken` + `attemptActive` çift bitirme koruması) + `GattBenchmarkCoordinatorTest` (50 tekrarlı çok-threadli timeout+callback yarışı dahil 4 test) |
| *(bu commit)* | 5/5 mutasyon testi kanıtı, baştan dürüst yazılmış [AUDIT_PROTOCOL.md](phase0/AUDIT_PROTOCOL.md), tam [TEST_INVENTORY.md](phase0/TEST_INVENTORY.md), güncel [RISKS.md](RISKS.md), [DEVLOG.md](DEVLOG.md) ve `CORRECTION_REPORT_1.md` |

### Araç Zinciri Sürümleri
- **Gradle:** `8.14` *(ilk istenen `8.9`'dan bilinçli sapma — bkz. ADR-008)*
- **AGP:** `8.7.3` | **Kotlin:** `2.0.21` | **Compose BOM:** `2024.12.01` | **Java Hedefi:** `17` | **minSdk/compileSdk/targetSdk:** `26 / 35 / 35`
- **Makineye Özgü Yol:** Repoda (`android/gradle.properties`, kaynaklar, `README.md`) **0 eşleşme** (`android/local.properties` `.gitignore` altındadır).

---

## 2. Test Sonuçları, JaCoCo ve Mutasyon Kanıtları

### Temiz Derleme, Birim Test ve Lint
Komut: `.\gradlew.bat clean :protocol:test :protocol:jacocoTestReport :app:verifyNoTestCryptoInRelease assembleStandardDebug assembleNflTestDebug testStandardDebugUnitTest lintStandardDebug --no-daemon`
- **Derleme:** `BUILD SUCCESSFUL` (98/98 görev, çıkış `0`).
- **Lint (`lintStandardDebug`):** `0 hata`.
- **Release Sealer Koruması (`:app:verifyNoTestCryptoInRelease`):** GEÇTİ.
- **Birim Test Karşılaştırması (Eski 28 vs Yeni 35 -> +7 test):**
  - `:protocol`: **18 / 18 GEÇTİ** *(eski 15 -> +3: `accuracyLogCodec`, `tlv` ileri uyumluluk/bozuk reddi, `EcdsaSignatureFormatStressTest` 500 döngü)*
  - `:app`: **17 / 17 GEÇTİ** *(eski 13 -> +4: `GattBenchmarkCoordinatorTest` yarış testleri)*
  - **Toplam:** **35 / 35 GEÇTİ** (0 kalan, 0 hata, 0 atlanan). Tam liste: [TEST_INVENTORY.md](phase0/TEST_INVENTORY.md).

### JaCoCo Kapsam Raporu (`:protocol`)
- **Satır (LINE):** **`79.79%`** (521 kapsanan / 132 kapsanmayan)
- **Dal (BRANCH):** **`58.33%`** (301 kapsanan / 215 kapsanmayan)
- **Komut (INSTRUCTION):** `74.14%` | **Metot (METHOD):** `87.38%` | **Sınıf (CLASS):** `100.0%`

### Mutasyon Testleri ("Testleri Test Et")
Her mutasyon kasıtlı enjekte edildi, Gradle koşuldu, kırılma doğrulandı ve `git checkout` ile geri alındı:

| ID | Kasıtlı Hata / İhlal | Çıkış | Yakalayan Test / Görev |
|----|----------------------|-------|------------------------|
| **M1** | `ProtocolConstants.COARSE_GRID_DEGREES`: `0.001` -> `0.01` | `1` (KIRILDI) | `FullPacketCodecTest.privacyMode_coarse0001DegAndSealedKeyId_roundTripAndTamperCheck` ve `MiniBeaconCodecTest.privacyMode_coarseQuantizesTo0001DegApprox110m` |
| **M2** | `FullPacketCodec`: `totalLen > FULL_PACKET_MAX_BYTES` -> `> 999` | `1` (KIRILDI) | `FullPacketCodecTest.fullPacketSizeBoundary_200PassesAnd201Fails` |
| **M3** | `MiniBeaconCodec`: `peopleNibble shl 4` -> `shl 3` | `1` (KIRILDI) | `MiniBeaconCodecTest` (3 test: `encodeDecode_extremeValidValues`, `encodeDecode_unknownSentinels...`, `encodeDecode_roundTrip_v11...`) |
| **M4** | `FullPacketCodec`: TLV taşma kontrolü `valueEnd > tlvBytes.size` -> `+ 99` | `1` (KIRILDI) | `FullPacketCodecTest.tlv_skipsUnknownTypesForForwardCompatibilityAndRejectsMalformedTlvs` |
| **M5** | `app/src/main/.../SpikeConfig.kt` içine `AesGcmLocationSealer` referansı ekleme | `1` (KIRILDI) | `:app:verifyNoTestCryptoInRelease` (`Release crypto guard failed`) |

---

## 3. Bulunan / Yeni Sapmalar ve Düzeltilen Uyum İddiaları

Detaylı madde madde tablo: [AUDIT_PROTOCOL.md](phase0/AUDIT_PROTOCOL.md).
- **Düzeltilen Eski Yanlış İddia:** İlk rapordaki "Rapora uyum: UYUMLU" tablosu v1.0'daki eksikleri (`device_id` eksikliği, `0.01°` kaba ızgara, `urgency` alanı, `people_count`/`accuracy_log` eksikliği, TLV eksikliği, 160 B tavanı, test sealer'ın ana kaynak setinde olması) gizlemişti. Tamamı v1.1 ile düzeltildi ve sapmalar açıkça ADR'ye bağlandı.
- **Kalan Bilinçli Sapmalar:**
  1. **ADR-008:** Gradle `8.9` yerine `8.14`.
  2. **ADR-009:** Mini-Beacon `lat/lon` çözünürlüğü ~1.2–2.4 m hedefi yerine `1e-4°` (~11 m); hassas `1e-7°` Tam Paket'te.
- **Açık Sapma (Karar Bekliyor):**
  3. **ADR-010:** `k_cihaz` sağlama (çevrimdışı ilk kurulumda HMAC doğrulama sorunu — Faz 3'te karara bağlanacak).

---

## 4. Bekleyen Kararlar

1. **ADR-005 (Üretim `LOCATION_PRIVACY_MODE` & Asimetrik Mühür):** KVKK değerlendirmesi sonrası üretim varsayılanı ve sunucu açık anahtarlı mühür kütüphanesi (Tink / libsodium) seçilecek. v1.1'de Tam Paket tavanı 200 B'a çıkarıldığı için (71 B değişken alan) 56 B asimetrik mühür artık sığmaktadır.
2. **ADR-010 (`k_cihaz` Provisioning — Faz 3):** Afet öncesi çevrimiçi ön-kayıt + internetsiz ilk kurulumda düşük güven dereceli fallback (Seçenek 1 önerilir).
3. **ADR-003 (Nordic BLE Library — Faz 2):** Faz 0 Modül 6 gerçek cihaz sonuçlarına göre karar verilecek.

---

## 5. Güvenmediğim 5 Nokta

1. **`:protocol` Dal (Branch) Kapsamı `%58.33`:** Satır kapsamı `%79.79` olsa da `ProtocolModels` `equals`/`hashCode` kolları ve bazı nadir `FullPacketCodec.decode` hata dalları (ör. ayrılmış bayrak bit 5..7 set edilmiş ham bayt, `sealedLen==0 && sealedKeyId!=0` ham bayt, `HAS_TLV` bayrak tutarsızlığı) henüz dal düzeyinde tam kapatılmadı.
2. **`MiniBeacon` 4-Bit Pil Nicemlemesi (%6 Adım Üst Tavanı):** `0..14` arası 15 adım `%6` ile `0%..84%` aralığını kapsar (`14` -> `%84–%100` arası tüm değerleri temsil eder). `%85` ile `%100` birbirinden ayırt edilemez; bu tasarım tercihi v1.1 belgesine yazıldı ama operasyonel olarak onaylanmalıdır.
3. **Gerçek Cihaz Kanıtı Hâlâ Yok:** Modül 1–7 (özellikle Modül 6'nın Android `BluetoothGattCallback` katmanı) yalnızca JVM birim testleri, derleme ve lint ile doğrulandı; fiziksel cihaz testleri bekleniyor (`KODLANDI, CİHAZDA TEST EDİLMEDİ`).
4. **Release Build Testi (`assembleStandardRelease`) Koşulmadı:** `verifyNoTestCryptoInRelease` görevi doğrudan koşuldu ve M5 mutasyonuyla kırıldığı kanıtlandı; ancak imzalı release APK derlemesi (R8/ProGuard kuralları dahil) henüz denenmedi.
5. **Sunucu Çapraz Bayt Vektörü Eksikliği:** v1.1 bayt düzeni yalnızca Kotlin kodlayıcı/çözücü arasında kendi kendini doğruluyor; Faz 3'te farklı bir dilde (sunucu) çözümlenecek ortak altın test vektörleri (golden hex vectors) henüz üretilmedi.
