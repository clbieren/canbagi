# CanBağı — Otonom Çalışma Bloğu Nihai Raporu (2026-11-26)

Bu rapor; **Faz 1 saf Kotlin protokol modülü (`:protocol`)** ve **Faz 0 CanBağı Spike Modül 2–7** çalışmasının dürüst, kanıta dayalı özetidir. Gerçek fiziksel Android cihaz bağlı olmadığı için BLE/FGS/GATT/Pil modüllerinin hiçbiri "cihazda çalışıyor" şeklinde raporlanmamıştır.

---

## 1. Özet: Ne Yapıldı, Ne Yapılmadı

| Bileşen | Durum | Not |
|---------|-------|-----|
| Ortam Doğrulaması (JDK, ADB, Gradle, Modül 1) | **DERLENDİ+TEST GEÇTİ** | `D:\AndroidStudio\jbr` (OpenJDK 21.0.10, `jlink.exe` mevcut), Gradle 8.14, ADB 1.0.41 |
| Faz 1: `:protocol` (Saf Kotlin JVM Modülü) | **DERLENDİ+TEST GEÇTİ** | Android bağımsız; 15/15 birim test geçti (sınır + saldırı + round-trip) |
| Faz 0 Modül 1 (Donanım & BLE Yetenekleri) | **CİHAZ TESTİ BEKLİYOR** | Derlendi + 3/3 birim test geçti + lint 0 hata; cihazda henüz ölçülmedi |
| Faz 0 Modül 2 (Legacy Adv ≤31 B, Scan Resp, `nflTest`) | **CİHAZ TESTİ BEKLİYOR** | Kodlandı + derlendi + 3/3 birim test geçti; cihazda henüz ölçülmedi |
| Faz 0 Modül 3 (Extended Adv & Coded PHY) | **CİHAZ TESTİ BEKLİYOR** | Kodlandı + derlendi + 1/1 birim test geçti; cihazda henüz ölçülmedi |
| Faz 0 Modül 4 (FGS `connectedDevice`, Ekran Kapalı) | **CİHAZ TESTİ BEKLİYOR** | Kodlandı + derlendi + 1/1 birim test geçti; cihazda henüz ölçülmedi |
| Faz 0 Modül 5 (`PendingIntent` Arka Plan Taraması) | **CİHAZ TESTİ BEKLİYOR** | Kodlandı + derlendi + 1/1 birim test geçti; cihazda henüz ölçülmedi |
| Faz 0 Modül 6 (GATT Bağlantı & Hata 133 / Status 8) | **CİHAZ TESTİ BEKLİYOR** | Kodlandı + derlendi + 2/2 birim test geçti; cihazda henüz ölçülmedi |
| Faz 0 Modül 7 (1 Saat Pil Ölçüm Altyapısı + UI Bağlantısı) | **CİHAZ TESTİ BEKLİYOR** | Kodlandı + derlendi + 2/2 birim test geçti; cihazda henüz ölçülmedi |
| Sunucu, Panel, iOS, LoRa, Wi-Fi Aware, Mikrofon, Çok Atlama, P2/P3 | **YAPILMADI** | Kapsam dışı (kural gereği dokunulmadı) |

---

## 2. Yapılan İşlerin Dosya / Commit Listesi

| Commit | Özet | Temel Dosyalar |
|--------|------|----------------|
| `69217c3` | Ortam doğrulaması ve Modül 1 taban çizgisi | `android/gradle.properties`, `docs/DEVLOG.md`, `docs/phase0/PHASE0_REPORT.md` |
| `7d5f82e` | Faz 1 saf Kotlin `:protocol` modülü + 15 birim test | `android/protocol/**`, `docs/phase0/AUDIT_PROTOCOL.md` |
| `6dd9fad` | Faz 0 Modül 2 (Legacy Adv, ScanRecord ayrıştırıcı) | `ScanRecordParser.kt`, `LegacyBleTester.kt`, `ScanRecordParserTest.kt`, `MANUAL_TESTS_MODULE2.md`, `AUDIT_MODULE2.md` |
| `172cae6` | Faz 0 Modül 3 (Extended Adv & Coded PHY) | `ExtendedBleTester.kt`, `ExtendedBleHelperTest.kt`, `MANUAL_TESTS_MODULE3.md`, `AUDIT_MODULE3.md` |
| `bba1655` | Faz 0 Modül 4 (FGS `connectedDevice`) | `SpikeBleForegroundService.kt`, `FgsUptimeCalculatorTest.kt`, `AndroidManifest.xml`, `MANUAL_TESTS_MODULE4.md`, `AUDIT_MODULE4.md` |
| `29afa6d` | Faz 0 Modül 5 (`PendingIntent` arka plan taraması) | `PendingIntentScanManager.kt`, `PendingScanLogFormatterTest.kt`, `.gitignore`, `MANUAL_TESTS_MODULE5.md`, `AUDIT_MODULE5.md` |
| `0a00dfe` | Faz 0 Modül 6 (GATT 10x test & Hata 133/Status 8) | `GattStatsTracker.kt`, `GattSpikeTester.kt`, `GattStatsTrackerTest.kt`, `SpikeConfig.kt`, `MANUAL_TESTS_MODULE6.md`, `AUDIT_MODULE6.md` |
| `ab9a6d1` | Faz 0 Modül 7 (Pil ölçümü + Modül 2–7 UI bağlantısı) | `BatteryBenchmarkRecorder.kt`, `BatteryBenchmarkRecorderTest.kt`, `MainActivity.kt`, `MANUAL_TESTS_MODULE7.md`, `AUDIT_MODULE7.md` |

---

## 3. Test Sonuçları, Lint ve Derleme Özeti

Tam temiz komut:
`.\gradlew.bat clean :protocol:test assembleStandardDebug assembleNflTestDebug testStandardDebugUnitTest lintStandardDebug --no-daemon`

- **Derleme:** `BUILD SUCCESSFUL` (96/96 görev, çıkış kodu `0`). Hem `standard` hem `nflTest` APK'ları üretildi.
- **Birim Testler:** **28 / 28 GEÇTİ** (0 kalan, 0 hata, 0 atlanan):
  - `:protocol` (15 test): `MiniBeaconCodecTest` (8), `FullPacketCodecTest` (4), `KisaIdAndSeqWrapTest` (3)
  - `:app` (13 test): `BleCapabilityFormatterTest` (3), `ScanRecordParserTest` (3), `GattStatsTrackerTest` (2), `BatteryBenchmarkRecorderTest` (2), `ExtendedBleHelperTest` (1), `FgsUptimeCalculatorTest` (1), `PendingScanLogFormatterTest` (1)
- **Lint (`lintStandardDebug`):** `abortOnError = true` ile **0 hata**, temiz geçti.
- **Yasak İfade ve Ad Taraması:**
  - `AfetMesh`: **0 eşleşme**
  - `ACTION_CALL`: **0 eşleşme**
  - `CALL_PHONE`: **0 kod/manifest kullanımı** (yalnızca `BlePermissions.kt` KDoc içinde yasak notu)
  - `neverForLocation`: Yalnızca `nflTest/AndroidManifest.xml` ve karşılaştırma bağlamında; `standard` ve `main` manifestlerde **0 kullanım**.
- **Test Kapsamı Notu:** JaCoCo eklentisi kurulmadığı için yüzdesel satır kapsamı ölçülmedi; ancak tüm protokol sınırları (26 B, 31 B, 32 B, 119 B, 160 B, 161 B, `seq` 0/255/256, `age` 0/65535/65536, `lat/lon` ±90/±180 ve taşmalar, tek-bit bozulması, yanlış anahtar/imza) testle kanıtlandı.

---

## 4. Rapora ve ADR'lere Uyum Denetimi

| Bölüm / ADR | Uyum Durumu | Açıklama / Sapma Gerekçesi |
|-------------|-------------|----------------------------|
| 10.2 / ADR-001, ADR-002 (Adlandırma & 112) | **UYUMLU** | `com.canbagi.app`, ASCII yol `C:\dev\canbagi`, `ACTION_CALL`/`CALL_PHONE` yok, TEST bayrağı zorunlu |
| 10.3 / ADR-003, ADR-006, ADR-007 (Faz 0 BLE Spike) | **UYUMLU** | Yerel Android BLE API, `standard` vs `nflTest` yan yana varyant, Company ID & UUID `BuildConfig`/`SpikeConfig` üzerinden |
| 10.4 / ADR-004 (Protokol, `kisa_id`, `(kisa_id, seq)`, `age`) | **UYUMLU** | Saf Kotlin `:protocol` modülü, 19 B Mini-Beacon (Flags ile 26 B ≤ 31 B), ≤ 160 B Tam Paket, `HMAC-SHA256` 4 B `kisa_id`, `seq` wrap-around + `age_min` |
| 10.5 / ADR-005 (`LOCATION_PRIVACY_MODE`) | **UYUMLU (Karar Bekliyor)** | `PRECISE_PLAIN` ve `COARSE_PLAIN_PRECISE_SEALED` her iki kodekte uygulandı; üretim asimetrik mühür şeması ve KVKK varsayılanı karar bekliyor |
| 5.2 (Gizlilik & Veri Minimizasyonu) | **UYUMLU** | Faz 0 spike hiçbir gerçek koordinat, MAC veya kişisel veri üretmez/loglamaz |

---

## 5. Kendi Bulduğum Hatalar ve Düzeltmeler (DEVLOG'dan)

1. **JDK / `jlink.exe` Hatası (Adım 1):** Sistemde varsayılan `PATH` içinde JDK yoktu; IntelliJ JBR 21.0.8 `jlink.exe` içermediği için AGP `JdkImageTransform` başarısız oldu; `openjdk-25` Gradle 8.14 ile uyumsuzdu. **Düzeltildi:** Android Studio gömülü `D:\AndroidStudio\jbr` (OpenJDK 21.0.10, `jlink.exe` mevcut) ile derleme doğrulandı.
2. **Deneysel `android.overridePathCheck=true` (Adım 1):** Depo ASCII yola (`C:\dev\canbagi`) taşındığı için gereksiz uyarı veriyordu. **Düzeltildi:** `android/gradle.properties`'ten kaldırıldı.
3. **Yanlışlıkla Commit Edilen Kotlin Hata Logu (Adım 5–6):** `android/.kotlin/errors/errors-*.log` Adım 5'te git'e girmişti. **Düzeltildi:** Adım 6'da `git rm --cached` ile çıkarıldı ve `**/.kotlin/` `.gitignore`'a eklendi.

---

## 6. Doğrulanmayan Varsayımlar ve Riskler

Güncel risk kaydı: [docs/RISKS.md](RISKS.md) (R-01 .. R-09).
- **R-01 .. R-08:** Tamamı gerçek cihaz ölçümü gerektirir; durumları `[DOĞRULANMADI]`.
- **R-09 (Yeni — Faz 1 Denetimi):** `COARSE_PLAIN_PRECISE_SEALED` modunda şu an 36 B AES-GCM test mührü kullanıldığında 160 B tam paket içinde not için 5 UTF-8 bayt kalıyor. Üretimde asimetrik mühür (ör. libsodium sealed box ~56 B) seçilirse 160 B tavanı aşılır (`119 + 56 = 175 B`).

---

## 7. Bekleyen Kararlar

1. **ADR-005 — Üretim `LOCATION_PRIVACY_MODE` Varsayılanı ve Mühürleme Şeması:**
   - *Seçenek A:* `PRECISE_PLAIN` (en küçük paket, 41 B not alanı, ancak gönüllü açık koordinat görür).
   - *Seçenek B:* `COARSE_PLAIN_PRECISE_SEALED` + sunucu açık anahtarıyla asimetrik mühür (KVKK/güvenlik açısından en güçlü; ancak 160 B tavanının ~185 B'a çıkarılması veya not alanının ayrı GATT karakteristiğine alınması gerekir).
   - *Önerim:* KVKK görüşü alınana kadar geliştirme varsayılanını `PRECISE_PLAIN` tutup, `COARSE_PLAIN_PRECISE_SEALED` kesinleşirse Extended Adv/GATT tam paket tavanını 185–200 B olarak güncellemek (BLE 5.0 Extended Adv tek paket sınırı ≥ 220 B olduğu için teknik olarak güvenlidir).
2. **ADR-003 — Faz 2'de Nordic Android-BLE-Library'ye Geçiş:**
   - Modül 6 gerçek cihaz sonuçlarına göre karar verilecek (Hata 133 / Status 8 oranı > %15 ise geçiş önerilir).

---

## 8. Cihazda Yapmanız Gereken Testler (Sıralı)

Ön koşul: `android/app/build/outputs/apk/standard/debug/app-standard-debug.apk` ve `android/app/build/outputs/apk/nflTest/debug/app-nflTest-debug.apk` dosyalarını en az 2 Android cihaza kurun. Tüm sonuçları [docs/phase0/device_matrix.csv](phase0/device_matrix.csv) ve ham logları `docs/phase0/logs/` altına yazın.

1. **Modül 1 (Tüm cihazlar):** Uygulamayı aç, izinleri ver, `CSV Satırını Kopyala` / `Logcat'e Yaz` -> `device_matrix.csv` ilk 12 sütunu doldur.
2. **Modül 2 ([MANUAL_TESTS_MODULE2.md](phase0/MANUAL_TESTS_MODULE2.md)):** Cihaz A `standard` Legacy Yayın, Cihaz B önce `standard` sonra `nflTest` Legacy Tarama -> `legacy_adv_ok`, `flags_auto_3b`, `nfl_filtered_beacon`.
3. **Modül 3 ([MANUAL_TESTS_MODULE3.md](phase0/MANUAL_TESTS_MODULE3.md)):** Cihaz A Ext 1M ve Coded PHY yayın, Cihaz B Ext Tarama -> `ext_adv_rx_ok`, `coded_phy_rx_ok`.
4. **Modül 4 ([MANUAL_TESTS_MODULE4.md](phase0/MANUAL_TESTS_MODULE4.md)):** Cihaz A FGS Başlat + ekranı 30–60 dk kapat, Cihaz B'de yayını doğrula -> `fgs_screen_off_min`.
5. **Modül 5 ([MANUAL_TESTS_MODULE5.md](phase0/MANUAL_TESTS_MODULE5.md)):** Cihaz B PendingIntent Başlat -> (a) Son uygulamalardan kaydır, (b) `adb shell am kill com.canbagi.app` -> `pending_swipe_ok`, `pending_am_kill_ok`.
6. **Modül 6 ([MANUAL_TESTS_MODULE6.md](phase0/MANUAL_TESTS_MODULE6.md)):** Cihaz A GATT Sunucu + Legacy Yayın, Cihaz B 10x İstemci -> `gatt_success_pct`, `gatt_err133_count`, `gatt_avg_ms`.
7. **Modül 7 ([MANUAL_TESTS_MODULE7.md](phase0/MANUAL_TESTS_MODULE7.md)):** En az 2 cihazda şarjdan çıkarıp FGS + Modül 7 Başlat -> 60 dk ekran kapalı -> Bitir (normal ağ vs Uçak Modu + BT açık) -> `battery_pct_per_hr`, `battery_test_notes`.

---

## 9. Protokol Sözleşmesi Özeti (Faz 1 `:protocol`)

### Mini-Beacon (19 B Üretici Verisi; 3 B `Flags` + 4 B AD/CompanyID ile Toplam 26 B ≤ 31 B)

| Bayt | Alan | Boyut | Açıklama |
|------|------|-------|----------|
| `0` | `version_flags` | 1 B | Üst 4 bit: sürüm (`1`); Alt 4 bit: `TEST`, `HAS_LOC`, `COARSE`, `FULL_AVAIL` |
| `1` | `urgency_battery` | 1 B | Üst 3 bit: aciliyet (`0..7`); Alt 5 bit: pil %5 adımı (`0..20`, `31`=yok) |
| `2..5` | `kisa_id` | 4 B | `HMAC-SHA256(k_cihaz, message_id)[0..3]` |
| `6` | `seq` | 1 B | `uint8` (`0..255`, mod-256) |
| `7..8` | `age_min` | 2 B | `uint16` BE (`0..65535` dk) |
| `9..11` | `lat_e4` | 3 B | `int24` BE (`lat * 1e4`, `0x7FFFFF`=yok) |
| `12..14` | `lon_e4` | 3 B | `int24` BE (`lon * 1e4`, `0x7FFFFF`=yok) |
| `15..18` | `hmac_tag` | 4 B | `HMAC-SHA256(k_cihaz, bytes[0..14])[0..3]` |

### Tam Paket (119–160 B Sabit Üst Sınır; Extended Adv / GATT)

| Bayt | Alan | Boyut | Açıklama |
|------|------|-------|----------|
| `0` | `version` | 1 B | `1` |
| `1` | `flags` | 1 B | bit0=`TEST`, bit1=`HAS_LOC`, bit2=`COARSE_PLAIN`, bit3=`HAS_SEALED`, bit4..6=`urgency`, bit7=`0` |
| `2..17` | `message_id` | 16 B | Oturum benzersiz kimliği |
| `18..21` | `kisa_id` | 4 B | `HMAC-SHA256(k_cihaz, message_id)[0..3]` ile birebir eşleşmeli |
| `22` | `seq` | 1 B | `uint8` (`0..255`) |
| `23..24` | `age_min` | 2 B | `uint16` BE |
| `25..32` | `created_epoch_sec` | 8 B | `int64` BE (UTC saniye) |
| `33` | `battery_pct` | 1 B | `0..100` veya `0xFF` |
| `34..41` | `lat_e7`, `lon_e7` | 8 B | 2x `int32` BE (`0x7FFFFFFF`=yok; kaba modda `0.01°` ızgarası) |
| `42..43` | `accuracy_m` | 2 B | `uint16` BE (`0xFFFF`=yok) |
| `44` | `people_count` | 1 B | `uint8` (`0..254`, `0xFF`=yok) |
| `45..46` | `sealed_loc_len`, `note_len` | 2 B | Değişken alan uzunlukları (`sealed + note <= 41 B`) |
| `47..` | `sealed_loc`, `note_utf8` | 0..41 B | Mühürlü hassas konum + UTF-8 kısa not |
| `son-72..son-65` | `hmac_tag` | 8 B | `HMAC-SHA256(k_cihaz, header+var)[0..7]` |
| `son-64..son-1` | `ecdsa_sig` | 64 B | ECDSA P-256 ham `R\|\|S` (`header+var+hmac_tag` üzerinden) |

- **Eşleme Kuralı:** Tam paket çekilemeyen sighting'ler `SightingTempKey(kisa_id, seq)` ile tutulur; `seq` mod-256 taşması `age_min` öncelikli `SeqWrapHelper.compareFreshness` ile çözülür.
- **Privacy Mode:** `PRECISE_PLAIN` (geliştirme varsayılanı) veya `COARSE_PLAIN_PRECISE_SEALED` (`0.01°` kaba açık konum + `message_id` AAD'li mühürlü hassas konum).

---

## 10. Sonraki Fazlar İçin Önerim (Başlanmadı)

1. Önce en az 2–3 farklı OEM cihazda Faz 0 Modül 1–7 ölçümlerini tamamlayıp `device_matrix.csv` verisini kesinleştirin.
2. Modül 2 (`nflTest`) ve Modül 6 (`err133`) kanıtlarına göre ADR-003 (Nordic BLE Library) ve ADR-005 (KVKK konum modu + R-09 bütçe) kararlarını kapatın.
3. Faz 2'ye geçerken Android Keystore `PacketSigner` somut sınıfını ve Room tabanlı offline sighting kuyruğunu `:protocol` sözleşmesi üzerine inşa edin.

---

## 11. Eksik / Şüpheli Gördüğüm Yerler (En Çok Güvenmediğim 5 Nokta)

1. **Gerçek Cihaz Kanıtı Yok:** Modül 1–7 yalnızca derleme, lint ve JVM birim testleriyle doğrulandı; özellikle Xiaomi/Huawei/Samsung OEM davranışları (FGS öldürme, `PendingIntent`, 3B `Flags`, GATT 133) sahada sürpriz çıkarabilir.
2. **Modül 6 GATT İş Parçacığı / Zamanlama Yarışı:** `BluetoothGattCallback` Binder thread'inde çalışırken `finishAttempt` ve zaman aşımı `Handler(Looper.getMainLooper())` üzerinde tetikleniyor; gerçek cihazda hızlı ardışık `onConnectionStateChange` + timeout çakışması olursa `attemptTimeoutRunnable` kontrolü ana iş parçacığına `handler.post { ... }` ile çekilmelidir.
3. **160 B Tam Pakette Asimetrik Mühür Darboğazı (R-09):** Testte 36 B AES-GCM ile 160 B sınırına sığdık, ancak üretimde sunucu açık anahtarıyla asimetrik mühür kullanılırsa 41 B değişken alan bütçesi yetmeyecektir.
4. **Modül 4 FGS Nabız Ölçümü vs Gerçek BLE Yayını:** `Handler.postDelayed` Doze'da ertelendiğinde `maxGapSeconds` büyür; bu, BLE çipinin gerçekten durduğu anlamına gelmeyebilir — mutlaka ikinci cihaz taramasıyla çapraz doğrulanmalıdır.
5. **JaCoCo Kod Kapsamı Raporu Eksikliği:** Birim testler 28/28 geçse de satır/dal kapsam yüzdesi araçla ölçülmedi; özellikle `EcdsaSignatureFormat` içindeki nadir 33-bayt/31-bayt ASN.1 DER kenar durumları rastgele 100+ imza döngüsüyle ayrıca stres testine sokulabilir.
