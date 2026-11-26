# CanBağı — Kapanış (Bölüm A) + Faz 2 (Bölüm B) Nihai Raporu (`FINAL_REPORT_2`)

- **Tarih:** 2026-11-26
- **Fiziksel Cihaz Durumu:** Cihaz bağlı DEĞİL; cihaz gerektiren tüm Android bileşenleri dürüstçe **`CİHAZ TESTİ BEKLİYOR`** olarak işaretlenmiştir.

---

## 1. Özet Tablosu

| Bileşen | Durum | Kanıt / Not |
|---------|-------|-------------|
| **A1** Mini-Beacon %7 Pil Adımı (ADR-011) | **DERLENDİ+TEST GEÇTİ** | `0,3,4,49,50,96,97,100` yuvarlama + sınır testleri geçti |
| **A2** `:protocol` Dal Kapsamı ≥%80 | **DERLENDİ+TEST GEÇTİ** | JaCoCo Dal **`84.38%`** (`562/666`), Satır **`98.58%`** (`832/844`) |
| **A3 & A4** 70 Altın Vektör + Bağımsız Python Çözücü | **DERLENDİ+TEST GEÇTİ** | Kotlin `70/70` + Python `70/70` (`0` fark; SightingRecord v1 dahil) |
| **A5** Ek Mutasyonlar (`M6..M14`) | **DERLENDİ+TEST GEÇTİ** | `9/9` yakalandı (M8 & M9 test boşlukları tespit edilip kapatıldı) |
| **A6** Release R8/ProGuard (`assembleStandardRelease`) | **DERLENDİ+TEST GEÇTİ** | `isMinifyEnabled=true`, `-keep com.canbagi.protocol/core.**`, imzasız APK + `verifyNoTestCryptoInRelease` geçti |
| **A7** ADR-010 Güncellemesi + TLV `0x05` (33 B P-256) | **DERLENDİ+TEST GEÇTİ** | Belge + kodlama/çözme testi; provisioning Faz 3'te |
| **B0** `SightingRecord` v1 Kanonik İkili Biçimi | **DERLENDİ+TEST GEÇTİ** | `SightingRecordCodec` + 10 altın vektör + Python doğrulama (hop imza dışında, RSSI'dan mesafe yok) |
| **B1** `:core` Saf Kotlin Modülü | **DERLENDİ+TEST GEÇTİ** | `PowerStateMachine`, `SosLifecycle`, `InMemoryMessageStore` (10k flood), `SightingAggregator`, `OutboxPolicy`; Dal **`88.59%`**, `C1..C5` `5/5` mutasyon |
| **B2** Android Bağımsız Soyutlamalar + Strateji (ADR-012) | **DERLENDİ+TEST GEÇTİ** | `CanBagiAbstractions`, `VictimSosController`, `OutboxUploader`, `Phase2DomainControllerTest` (SOS->BLE ve 112 bağımsızlığı kanıtlı) |
| **B3** Android Keystore, Room+SQLCipher, WorkManager, `ProtectionModeService`, BLE/GATT | **CİHAZ TESTİ BEKLİYOR** | Derlendi + R8 + lint 0 hata; `AndroidKeystoreAndSqlCipherInstrumentedTest` yazıldı, cihazda koşulmadı |
| **B4** Afetzede & Gönüllü Compose Arayüzü | **CİHAZ TESTİ BEKLİYOR** | `Phase2Screens.kt` + `MainActivity.kt` + Türkçe `strings.xml` + `contentDescription`; cihazda görsel/etkileşim testi bekleniyor |
| Sunucu, Panel, iOS, LoRa, Wi-Fi Aware, Mikrofon, Çok Atlama, REST, `BOOT_COMPLETED` | **YAPILMADI** | Kapsam dışı (dokunulmadı) |

---

## 2. Commit Listesi (Bu Çalışma Bloğu)

| Commit | Özet |
|--------|------|
| `e74030f` | `feat(protocol): A1 7% battery, A7 ADR-010 + TLV 0x05, A2 >=80% branch coverage (82.95%)` |
| `d1a99be` | `test(protocol): A3 60 golden vectors and A4 independent Python verifier (60/60 pass)` |
| `3ba98d3` | `chore(part-a): close M8/M9 mutation gaps, verify R8 release build and update AUDIT_PROTOCOL` |
| `8eef040` | `feat(protocol): B0 add SightingRecord v1 canonical codec, 70 golden vectors and Python verifier` |
| `6a01ecf` | `feat(core): B1 add pure Kotlin :core module (88.59% branch, 5/5 mutations, 10k flood test)` |
| `833fbbc` | `feat(app): B2 add Android-agnostic BLE/storage abstractions, runtime strategy and domain tests` |
| *(bu commit)* | `feat(app): B3/B4 Android Keystore, Room+SQLCipher, WorkManager, ProtectionModeService, Compose UI and FINAL_REPORT_2` |

---

## 3. Test, Kapsam ve Mutasyon Sonuçları

- **Toplam Birim Testi:** **64 / 64 GEÇTİ** (önceki `35` -> **`+29` test**):
  - `:protocol`: **28** test (`MiniBeaconCodecTest` 10, `FullPacketCodecTest` 5, `ProtocolBranchValidationTest` 5, `SightingRecordCodecTest` 3, `KisaIdAndSeqWrapTest` 3, `GoldenVectorsTest` 1 [70 vektör], `EcdsaSignatureFormatStressTest` 1 [500 imza])
  - `:core`: **16** test (`CoreEdgeAndBranchTest` 4, `MessageStoreTest` 3, `PowerStateMachineTest` 3, `SosLifecycleTest` 3, `OutboxPolicyTest` 2, `SightingAggregatorTest` 1)
  - `:app`: **20** test (`GattBenchmarkCoordinatorTest` 4, `Phase2DomainControllerTest` 3, `BleCapabilityFormatterTest` 3, `ScanRecordParserTest` 3, `BatteryBenchmarkRecorderTest` 2, `GattStatsTrackerTest` 2, `ExtendedBleHelperTest` 1, `FgsUptimeCalculatorTest` 1, `PendingScanLogFormatterTest` 1)
- **JaCoCo Kapsamı:**
  - `:protocol`: **Dal `84.38%`** (`562/666`), **Satır `98.58%`** (`832/844`)
  - `:core`: **Dal `88.59%`** (`163/184`), **Satır `97.57%`** (`401/411`)
- **Mutasyon Testleri (Toplam 19 / 19 Yakalandı):**
  - Önceki Tur (`M1..M5`): `5/5` yakalandı.
  - Kapanış A5 (`M6..M14`): `9/9` yakalandı (`M8` & `M9` ilk turda kaçtı -> geçerli HMAC+ECDSA'lı sahte kimlik testi eklendi -> yakalandı).
  - Faz 2 B1 `:core` (`C1..C5`): `5/5` yakalandı (histerezis, tombstone evict, flood koruması, replay dedup, outbox yeni-kimlik önceliği).
- **Altın Vektörler & Python Çapraz Testi:** `docs/golden/golden_vectors.json` -> Kotlin **70/70**, bağımsız Python (`tools/verify_py/verify_vectors.py`) **70/70** (`0` fark).
- **Yasak Taraması:** `AfetMesh=0`, `ACTION_CALL=0`, `CALL_PHONE=0` (kod/manifest), `neverForLocation` yalnızca `nflTest`, `AesGcmLocationSealer` ana/release kaynaklarında `0`, `BOOT_COMPLETED` manifestte `0`, JSON ile BLE `0`.

---

## 4. Spesifikasyon — Kotlin — Python Üçlü Uyum Denetimi

| Alan | Spec (`PROTOCOL_V1_1.md`) | Kotlin (`:protocol`) | Python (`verify_vectors.py`) | Durum |
|------|---------------------------|----------------------|------------------------------|-------|
| Mini-Beacon 20 B (%7 pil, 4b kişi, 1B log doğruluk, `1e-4°`) | Bölüm 2 | `MiniBeaconCodec` | `decode_mini_beacon` | **Uyumlu** (ADR-009, ADR-011) |
| Tam Paket ≤200 B (`device_id` 8 B, `sealed_key_id`, TLV `0x01..0x05`, `0.001°` floor) | Bölüm 3 | `FullPacketCodec` | `decode_full_packet` | **Uyumlu** (ADR-005, ADR-010) |
| `SightingRecord` v1 (86–109 B, hop imza dışında, RSSI'dan mesafe yok) | Bölüm 4 | `SightingRecordCodec` | `decode_sighting_record` | **Uyumlu** |
| Gradle 8.14 (8.9 yerine) | — | `gradle-wrapper.properties` | — | **Bilinçli sapma (ADR-008)** |

---

## 5. Kendi Bulduğum Hatalar ve Düzeltmeler

1. **M8 & M9 Mutasyon Boşluğu (A5):** Eski testler `kisa_id`/`device_id` baytını bozduğunda HMAC/ECDSA erken patladığı için `kisa_id`/`device_id` kontrolü kaldırıldığında testler geçiyordu. **Düzeltildi:** Geçerli HMAC+ECDSA ile yeniden imzalanmış sahte `kisa_id`/`device_id` paketi testi eklendi; M8 & M9 `EXIT=1` ile yakalandı.
2. **KSP KDoc Parantez Hatası (B3):** `ScanRecordParser.kt` KDoc satırındaki `[len][type][data...]` ifadesi KSP'yi kırdı. **Düzeltildi:** `` `<len><type><data...>` `` yapıldı.
3. **B0 Sonrası `:protocol` Dal Kapsamı Düşüşü:** `SightingRecordCodec` eklendikten sonra `:protocol` dal kapsamı `%78.53`'e düştü. **Düzeltildi:** `SightingRecordCodecTest`'e sınır/hata/hop-taşması testleri eklenerek `%84.38`'e çıkarıldı.
4. **İzlenmeyen `:core` Dosyalarında `git checkout` Mutasyon Geri Alma Hatası (B1):** İlk mutasyon betiği untracked `:core` dosyalarını `git checkout` ile geri alamadı; bellek içi `$raw` yedekle geri alma ile tüm `C1..C5` izole doğrulandı.

---

## 6. Doğrulanmayan Varsayımlar ve Riskler

Güncel risk kaydı: [docs/RISKS.md](RISKS.md) (R-01..R-10).
- **R-01..R-08:** Gerçek cihaz ölçümü bekliyor (`[DOĞRULANMADI]`).
- **T9 Güç Profili Hipotezi:** `PowerPolicyConfig` eşikleri ve görev döngüleri başlangıç hipotezidir; gerçek cihaz pil testleriyle kalibre edilmelidir.
- **Room + SQLCipher + StrongBox/TEE:** Gerçek cihaz enstrümantasyon testi (`AndroidKeystoreAndSqlCipherInstrumentedTest`) yazıldı ancak fiziksel cihaz olmadığı için koşulmadı.

---

## 7. Bekleyen Kararlar

1. **ADR-005 (Üretim `LOCATION_PRIVACY_MODE` & Asimetrik Mühür):** KVKK değerlendirmesi sonrası `PRECISE_PLAIN` vs `COARSE_PLAIN_PRECISE_SEALED` (Tink/libsodium) kesinleştirilecek. Öneri: Geliştirmede `PRECISE_PLAIN`, üretimde hukuki onaya göre 200 B tavanı içinde `COARSE_PLAIN_PRECISE_SEALED`.
2. **ADR-003 (Nordic BLE Library — Faz 2/3):** Faz 0 Modül 6 gerçek cihaz Hata 133 oranı >%15 çıkarsa `GattClientTransport` arayüzü arkasında Nordic'e geçilmesi önerilir.
3. **ADR-010 (Faz 3 Provisioning):** İki yollu mimari + TLV `0x05` kabul edildi; sunucu TLS provisioning endpoint'i Faz 3'te uygulanacak.

---

## 8. Cihazda Yapılacak Testler (Sıralı)

1. **Faz 0 Modül 1–7:** [MANUAL_TESTS_MODULE2.md](phase0/MANUAL_TESTS_MODULE2.md) .. [MANUAL_TESTS_MODULE7.md](phase0/MANUAL_TESTS_MODULE7.md) adımlarını `standard` ve `nflTest` APK'larıyla en az 2 cihazda koşup [device_matrix.csv](phase0/device_matrix.csv) doldurun.
2. **Faz 2 Enstrümantasyon (`AndroidKeystoreAndSqlCipherInstrumentedTest`):** `.\gradlew.bat connectedStandardDebugAndroidTest` -> StrongBox/TEE ECDSA P-256 imzalama + SQLCipher şifreli Room kayıt/ACK geçişi beklenir.
3. **Faz 2 `ProtectionModeService` Yaşam Döngüsü:** Afetzede sekmesinden "Enkazdayım / Yardım Çağrısı Oluştur" -> kalıcı bildirim + BLE yayını + ekran kapalı 30 dk canlılık nabzı (`PHASE2_PROTECTION_HB`) beklenir.
4. **Faz 2 A → B Uçtan Uca Demo:** Cihaz A Afetzede sekmesinde kişi sayısı `3` seçip SOS başlatır (112 düğmesine basıldığında telefon ekranı `ACTION_DIAL` ile açılmalı, geri dönüldüğünde BLE yayını kesilmemiş olmalıdır). Cihaz B'de Faz 0 Modül 2 / Gönüllü taramasıyla 20 B Mini-Beacon (27 B ≤ 31 B, `TEST` bayraklı) + GATT üzerinden Tam Paket yakalanmalı, "Cihazda Saklandı (İnternet Bekleniyor)" rozeti doğrulanmalıdır.

---

## 9. Protokol Sözleşmesi Güncel Özeti

Tam kaynak: [docs/PROTOCOL_V1_1.md](PROTOCOL_V1_1.md).
- **Mini-Beacon v1.1 (20 B yük, 3 B `Flags` ile 27 B ≤ 31 B):** `version_flags` (1 B), `people(4b)|battery_7pct(4b)` (1 B), `accuracy_log` (1 B, 1 m–10 km), `kisa_id` (4 B), `seq` (1 B), `age_min` (2 B), `lat_e4`/`lon_e4` (6 B, `1e-4°` ~11 m, ADR-009), `hmac_tag` (4 B).
- **Tam Paket v1.1 (129–200 B):** `version` (1 B), `flags` (1 B), `device_id` (8 B), `message_id` (16 B), `kisa_id` (4 B), `seq` (1 B), `age_min` (2 B), `created_epoch_sec_hint` (8 B, İPUCU), `battery` (1 B), `lat_e7`/`lon_e7` (8 B, kaba `0.001°` floor), `accuracy` (2 B), `people` (1 B), `sealed_key_id` (1 B), `sealed_len`/`note_len`/`tlv_len` (3 B), değişken bölüm (≤71 B: sealed + note + TLV `0x01..0x05`), `hmac_tag` (8 B), `ecdsa_sig` (64 B).
- **SightingRecord v1 (86–109 B):** `version` (1 B), `flags` (1 B, PHY dahil), `observer_device_id` (8 B), hedef (`kisa_id+seq` 5 B veya `message_id` 16 B), `rssi_avg`/`rssi_max`/`sample_count` (4 B), `observation_age_min` (2 B), opsiyonel gözlemci konumu (12 B, µ°), `ecdsa_sig` (64 B kanonik baytlar), `carrier_hop_count` (1 B, **imza dışında**).

---

## 10. Güvenmediğim 5 Nokta

1. **Android Keystore + SQLCipher + R8 Çalışma Zamanı Etkileşimi:** `assembleStandardRelease` R8 ile derlendi (`-keep class net.zetetic.**`), ancak SQLCipher JNI (`libsqlcipher.so`) + Room + Keystore StrongBox/TEE gerçek fiziksel cihazda henüz açılıp doğrulanmadı.
2. **Compose UI Otomatik Render Testi (Robolectric/UI Test):** SOS -> BLE başlatma ve 112 düğmesinin yayını durdurmadığı `Phase2DomainControllerTest` ile `VictimSosController` katmanında kanıtlandı, ancak Compose widget ağacı üzerinde Robolectric/AndroidComposeTestRule ile tıklama testi koşulmadı.
3. **`MainActivity` Geçici Test `deviceKey` ve `JvmEcdsaP256Signer` Bağlantısı:** Afetzede sekmesi cihazsız derleme/test kolaylığı için varsayılan olarak geçici test anahtarı ve `JvmEcdsaP256Signer` ile bağlıdır; gerçek cihazda `AndroidPacketSigner` + Faz 3 Keystore `k_cihaz` provisioning'e bağlanmalıdır.
4. **Gönüllü Ekranı Canlı Tarama Bağlantısı:** `VolunteerNearbySection` ve `AndroidBleScanner`/`SightingAggregator`/`RoomSqlCipherLocalStore` bileşenlerinin tamamı ayrı ayrı kodlandı ve derlendi; ancak ekran kapalı/arka plan `PendingIntent` -> `RoomSqlCipherLocalStore` -> `VolunteerNearbySection` canlı Flow bağlantısı gerçek iki cihaz arasında uçtan uca henüz çalıştırılmadı.
5. **İmzasız Release APK:** `assembleStandardRelease` imzalama anahtarı olmadan (`signingConfig` tanımsız) derlendi; cihaza kurulacak release testi için yerel debug/test keystore ile imzalama adımı gerekecektir.
