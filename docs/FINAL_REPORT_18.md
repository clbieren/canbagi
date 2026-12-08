# CANBAĞI — FAZ 12 KAPANIŞ RAPORU (FINAL_REPORT_18)

## 1. Dört Durum Özeti

| Durum | Kapsam |
| :--- | :--- |
| **DERLENDİ + TEST GEÇTİ** | G1–G10 kod + JVM birim/Compose/Robolectric testleri (`201/201` `:app`, `:protocol` `37`, `:core` `29`, `:sim` `10`, `/panel` `8`), `lintStandardDebug` (`0` hata), debug+release APK + R8, release guard'lar, `check_16kb.ps1` (`UYUMLU`), `10/10` bire-bir mutasyon, yasaklı UI taraması (`0`), PS AST parser (`0`) |
| **KODLANDI — DOĞRULANMADI** | `:server` `37/38` (`PostgresPostGisIntegrationTest.classMethod` Docker daemon kapalı olduğu için başarısız; `:server` modülü değiştirilmedi) |
| **CİHAZ TESTİ BEKLİYOR** | G1/G2 gerçek BLE radyo paket sıklığı (`A/B/C` deneyi), G3 Realme/Xiaomi GATT süresi, G4 Android 13/15 tarama başlama gecikmesi, G5 profil geçiş kararlılığı, G6 gerçek pil `POWER_TIER_CHANGE`/`ADV_MODE_CHANGE`, G7/G8 gerçek cihaz yenilenme ve `RSSI` kalibrasyon verisi (**3. Telefon Seansı** — `docs/SESSION_GUIDE.md`) |
| **YAPILMADI** | Protokol bayt değişikliği (`v1.1`, `SYNC`, `COMMAND`), `G2` deney sonucuna göre varsayılan üretim tarama ayarını değiştirme, yeni özellik ekleme (kapsam gereği bilinçli olarak dışında bırakıldı) |

---

## 2. G1–G12 Görev Sonuçları

| Görev | Özet Değişiklik | Test / Durum |
| :--- | :--- | :--- |
| **G1** Ham Radyo Ölçümü | `RawRadioMetricsTracker`, `ThrottledBeaconSummaryLogger`, `AndroidBleTransports` (süzmeden önce sayaç), `SessionRecorder` katman hunisi + `1 sn` `BEACON_CAPTURED(kisa_id, rssi, ham_sayisi)` | `RawRadioMetricsTest` GEÇTİ; gerçek BLE: CİHAZ TESTİ BEKLİYOR |
| **G2** A/B Tarama Deney Aracı | `ScanFilterStrategy` + `ScanExperimentRunner` (A: `HARDWARE_COMPANY_ID`, B: `UNFILTERED_SOFTWARE`, C: `AGGRESSIVE_MAX_MATCH`, her biri `60 sn`, GATT deney boyu kapalı, tablo raporu). Üretim varsayılanı değişmedi (`HARDWARE_COMPANY_ID`) | `ScanExperimentRunnerTest` GEÇTİ; deney ölçümü: CİHAZ TESTİ BEKLİYOR |
| **G3** GATT Disiplini | Çözülmüş `(kisa_id, seq)` `10 dk` tekrar engeli (`seq` artarsa `60 sn` soğuma), Ara+seyrek akışta GATT engeli, toplam GATT zaman aşımı `<= 6 sn` (`AndroidGattClientTransport`), `60s->120s->240s->600s` üstel geri çekilme, bağımsız `gattExecutor`, raporda süre dağılımı | `GattDisciplineTest` & `MiniBeaconAndGattPolicyTest` GEÇTİ; gerçek GATT: CİHAZ TESTİ BEKLİYOR |
| **G4** Tarama Başlatma Güvenilirliği | `ScanOrchestrator` (`ON_START`, `ON_RESUME`, izin callback, rıza, BT dönüşü tek karar noktası), 6 sebep kodu (`RIZA_YOK`, `EKSIK_IZIN:<perm>`, `BT_KAPALI`, `KONUM_SERVISI_KAPALI`, `GUARD_BEKLEMESI`, `DIGER`), `PermissionSnapshotBuilder` (5 izin ayrı), `15 sn` tazelik + turuncu `"Tarama başlamadı: <sebep>"` UI | `ScanOrchestratorTest` GEÇTİ; Android 13/15 izin/BT açılışı: CİHAZ TESTİ BEKLİYOR |
| **G5** Profil Geçişi Histerezisi | `ForegroundScanCoordinator`: `10 sn` arka plan gecikme iptali, `BG->FG` anında geçiş, `30 sn` pencerede maks `2` profil geçişi (`SCAN_PROFILE_RATE_LIMITED`) | `ScanProfileHysteresisTest` & `ForegroundScanCoordinatorTest` GEÇTİ; gerçek flap: CİHAZ TESTİ BEKLİYOR |
| **G6** Güç Kademesi & Pil Throttle | `PowerRuntimeController` (`60 sn` hızlı keşif bitişi, pil `%33->LOW_POWER`, kademe süreleri), `ProtectionModeService` `10 sn` tick + pil bağlantısı, `BatteryLogThrottle(30s)` (`BATTERY_PCT` gürültüsü kesildi) | `PowerRuntimeControllerTest` GEÇTİ; uzun saha pil testi: CİHAZ TESTİ BEKLİYOR |
| **G7** Çağrı Tekilleştirme & Oto-Takip | `NearbyCallsRepository`: `device_id` Union-Find çökertme (`kisa_id` yenilense de tek satır), `120 sn` duyulmazlık (`isNotHeard` `"Duyulmuyor"`, sayaç/rozet dışı), `FollowSignalController.onNearbyCallsSnapshot` aynı `device_id`'de otomatik `kisa_id` takibi + `"Çağrı yenilendi"` | `CallDeduplicationAndFollowRenewalTest` & `NearbyAndFollowUiTest` GEÇTİ |
| **G8** Enkazcı `message_id` Koruma | `VictimSosController` + `SosLifecycle`: iptal sonrası `30 dk` içinde aynı `message_id` + `seq+1`; `"Güvendeyim"`/`30 dk` üstü yeni `message_id`; `SOS_LIFECYCLE` logu (protokol baytı `v1.1` değiştirilmedi) | `SosMessageReuseTest` & `VictimSosComposeUiTest` GEÇTİ |
| **G9** Ara Çemberi Bant + Ayrıntılar | `SignalBand` (`Çok güçlü` `>=-55`, `Güçlü` `>=-70`, `Orta` `>=-85`, `Zayıf` `<-85` dBm; `5 dB` EMA histerezis), `initialRssiDbm` ile `Ölçülüyor` takılması kalktı, `"Ayrıntılar"` çekmecesinde `"Sinyal sıklığı: X sn'de bir"` | `FollowSignalBandAndDetailsTest` & `InsetsAndFollowContrastTest` GEÇTİ |
| **G10** Pil Optimizasyonu + Sunucu Ayarı | `AndroidManifest` `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `BatteryOptimizationHelper.createIntentWithMeta`, `SessionRecorder` `serverConfigured=false -> "Yukleme: sunucu ayarli degil"`, `BATTERY_OPT_INTENT` / `SERVER_HEALTH_CHECK` / `UPLOAD_ATTEMPT` logu | `BatteryManifestAndUploadReportTest` & `SessionRecorderTest` GEÇTİ; OEM ekranı: CİHAZ TESTİ BEKLİYOR |
| **G11** 3. Seans Protokolü + RSSI Şablon | `docs/SESSION_GUIDE.md` ("ÜÇÜNCÜ SEANS (Faz 12 Doğrulama)") + `docs/phase0/rssi_distance_template.csv` | Dokümanlar hazır; ölçüm: CİHAZ TESTİ BEKLİYOR |
| **G12** 10/10 Mutasyon + Kapanış | Tüm faz mutasyonları + tam derleme + test + lint + 16 KB + envanter + bu rapor | Tamamlandı |

---

## 3. İkinci Seans Bulgularının Kaynak Kod Doğrulaması (8/8)

| # | Seans Gözlemi | Doğrulama | Kod Karşılığı |
| :--- | :--- | :--- | :--- |
| 1 | Yakalamalar `2,02 sn` katları; 4/6 `BEACON_CAPTURED` `GATT_ATTEMPT` ile aynı ms | **Doğru** | `BEACON_CAPTURED` yalnızca süzme sonrası çözümlenen akışta loglanıyordu; donanım `offload_filter` bastırması G1 ham sayaç + G2 A/B/C ile ayrıştırıldı |
| 2 | GATT süreleri `12,5 / 2,4 / 2,5 / 12,9 sn` | **Doğru** | `AndroidGattClientTransport` `GattRetryCoordinator` 3 denemede `~4 sn` birikimiyle `~12,9 sn` sürüyordu; G3 `<= 6 sn` toplam üst sınır koydu |
| 3 | Xiaomi `167 sn` `LOW_LATENCY`, 0 kademe geçişi | **Doğru** | `ProtectionModeService` içinde `PowerRuntimeController` tick ve `60 sn` hızlı keşif düşümü bağlı değildi |
| 4 | Realme `ARKA PLAN->ÖN PLAN` geçişi `2,4 sn` | **Doğru** | `ForegroundScanCoordinator` beklemesiz profil değiştiriyordu; G5 `10 sn` gecikme + `2/30 sn` hız sınırı ekledi |
| 5 | Realme ilk `~85 sn` tarama yok | **Doğru** | Tarama yalnızca `ON_START` anında deneniyordu; izin/BT/`ON_RESUME` sonrası tetikleyen `ScanOrchestrator` yoktu |
| 6 | `BATTERY_PCT` `~5 sn`'de bir loglanıyor | **Doğru** | `AndroidBatterySource` her broadcast'te değişmese bile log atıyordu; G6 `30 sn` throttle ekledi |
| 7 | Xiaomi hiç `SCAN_START` yok ama UI yanıltıcı | **Doğru** | İzin sonrası otomatik başlatma yoktu ve `"Dinleniyor"` aktif radyo doğrulamıyordu |
| 8 | Aynı cihazdan çağrı artıyor; Ara `"Ölçülüyor"`'da takılıyor | **Doğru** | Liste yalnızca `kisa_id` tutuyor, enkazcı her açışta yeni `message_id` açıyor, Ara başlangıç `RSSI` almıyordu |

---

## 4. Test Sayıları (Faz 10 -> Faz 11 -> Faz 12)

| Modül | Faz 10 | Faz 11 | Faz 12 | Durum |
| :--- | :---: | :---: | :---: | :--- |
| `:protocol` | 37 | 37 | **37** | `37/37` geçti |
| `:core` | 29 | 29 | **29** | `29/29` geçti |
| `:sim` | 10 | 10 | **10** | `10/10` geçti |
| `:server` | 38 | 38 | **38** | `37/38` geçti (`PostgresPostGisIntegrationTest.classMethod` — Docker daemon kapalı; dokunulmadı) |
| `:app` | 146 | 183 | **201** | `201/201` geçti (`+18` Faz 12 testi) |
| `/panel` (Vitest) | 8 | 8 | **8** | `8/8` geçti |
| **TOPLAM (`TEST_INVENTORY.md`)** | **268** | **305** | **323** | `JVM=315, Total=323` (`322` geçti / `1` Docker kapalı) |

---

## 5. Mutasyon Testi Sonuçları (10/10 Yakalandı & Geri Alındı)

| ID | Dosya & Mutasyon | Yakalayan Test & İlk Hata Satırları |
| :--- | :--- | :--- |
| `F12_M1` | `RawRadioMetrics.kt` — `totalRawCallbacks++` atla | `RawRadioMetricsTest#g1_countersIncrementBeforeFilteringAndFunnelCountsMatchExactly`: `java.lang.AssertionError: expected:<4> but was:<0>` (`Assert.java:89`, `Assert.java:835`) |
| `F12_M2` | `ScanExperimentRunner.kt` — `setGattSuspended(true)` kaldır | `ScanExperimentRunnerTest#g2_runsSequentialABC60sWithGattSuspendedAndEmitsTableToSessionRecorder`: `java.lang.AssertionError: Deney başlarken GATT kapatılmalı` (`Assert.java:89`, `Assert.java:42`) |
| `F12_M3` | `VolunteerCapturePipeline.kt` — `blockedByResolved10Min = false` | `GattDisciplineTest#g3_resolvedKisaSeqBlocksReGattFor10Min_butSeqIncreaseAllowsOncePer60s`: `java.lang.AssertionError: Çözülmüş (kisa_id, seq) için 10 dk içinde yeniden GATT olmamalı expected:<1> but was:<2>` (`Assert.java:89`) |
| `F12_M4` | `ScanOrchestrator.kt` — `PERMISSION_GRANTED` erken dönüş | `ScanOrchestratorTest#g4_eachTriggerAutoStartsWithinZeroDelayNoDoubleStartsAndFreshness15sForGreenUi`: `java.lang.AssertionError: PERMISSION_GRANTED yeşil Dinleniyor olmalı` (`Assert.java:42`) |
| `F12_M5` | `ForegroundScanCoordinator.kt` — `10 sn` arka plan gecikmesini atla | `ScanProfileHysteresisTest#g5_short2400msBackgroundFlapTriggersZeroTransitions_10sSwitchesOnce_andMax2Per30sRateLimited`: `java.util.NoSuchElementException: List is empty.` (`_Collections.kt:428`, `ScanProfileHysteresisTest.kt:63`) |
| `F12_M6` | `PowerRuntimeController.kt` — `elapsedMs = 0L` (sürekli hızlı keşif) | `PowerRuntimeControllerTest#g6_60sFastDiscoveryEndsToTierMode_battery33SelectsMediumLowPower_andTierDurationsInReport`: `java.lang.AssertionError: expected:<LOW_POWER> but was:<LOW_LATENCY>` (`Assert.java:89`, `Assert.java:835`) |
| `F12_M7` | `NearbyCallsRepository.kt` — `senderId = null` (kimlik yok say) | `CallDeduplicationAndFollowRenewalTest#g7_sameDeviceIdTwoKisaIdsCollapseToSingleRowAndUpdateInPlace`: `java.lang.AssertionError: Aynı device_id için listede TEK satır olmalı expected:<1> but was:<2>` (`Assert.java:89`) |
| `F12_M8` | `VictimSosController.kt` — `canReuseSameId = false` | `SosMessageReuseTest#g8_cancelWithin30MinReusesMessageIdWithSeqIncrement_safeOrOver30MinGeneratesNewMessageId`: `java.lang.AssertionError: 30 dk içinde iptal sonrası yeniden başlatmada message_id korunmalı` (`Assert.java:89`) |
| `F12_M9` | `FollowSignalController.kt` — `VERY_STRONG` / `WEAK` ters çevir | `FollowSignalBandAndDetailsTest#g9_initialRssiSkipsMeasuringAndAppliesThresholdsWith5DbHysteresis`: `java.lang.AssertionError: expected:<VERY_STRONG> but was:<WEAK>` (`Assert.java:89`, `Assert.java:835`) |
| `F12_M10` | `AndroidManifest.xml` — `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` sil | `BatteryManifestAndUploadReportTest#g10_manifestDeclaresIgnoreBatteryPermissionAndIntentResolvesOrFallsBackCleanly`: `java.lang.AssertionError: Manifestte REQUEST_IGNORE_BATTERY_OPTIMIZATIONS izni olmalı` (`Assert.java:89`) |

---

## 6. Kapanış Kontrolleri, Yakalanan Kendi Hatalarım & Güvensiz 5 Nokta

- **Kapanış doğrulamaları:** `:app:assembleStandardDebug`, `:app:assembleStandardRelease` (R8), `:app:verifyNoTestCryptoInRelease`, `:app:verifyNoCleartextInRelease`, `:app:lintStandardDebug` (`0` hata), `/panel` `npm run build` + `vitest run` (`8/8`), `tools/check_16kb.ps1` (`zipalign -P 16 -c 4 OK=True`, 8/8 `.so` `Aligned16KB=True`), `tools/**/*.ps1` AST parser (`0` hata), yasaklı UI metin + renk taraması (`0` UI eşleşmesi).
- **Kendi yakaladığım test/kod hataları (Faz 12 sırasında düzeltildi):**
  1. `VictimSosComposeUiTest#cancelAndMarkSafeButtonsBothProduceSignedTombstones`: G8 ile `30 dk` içinde yeniden SOS `messageId` koruyup `seq+1` yaptığından final `"Güvendeyim"` paketi `seq=3` bekliyor şekilde güncellendi.
  2. `PowerRuntimeControllerTest`: `fastDiscoveryStartMs` sıfır olduğu için ilk çağrıda `now=0` verilmesi gerektiği saptandı.
  3. `BatteryManifestAndUploadReportTest`: `package:com.canbagi.app` URI kontrolü Robolectric ShadowPackageManager davranışı ile uyumlu hale getirildi.
  4. `FollowSignalBandAndDetailsTest`: `"Ayrıntılar"` metninin Compose node tree içinde scroll gerektirdiği yakalandı (`performScrollTo`).
- **En az güvendiğim 5 nokta (3. Seans odak listesi):**
  1. Xiaomi (`2303CRA44A`) / Realme (`RMX3710`) sürücü katmanında `SCAN_MODE_LOW_LATENCY` + donanım filtresinin gerçek ham paket frekansı (`G2` A/B/C ölçülene kadar bilinmiyor).
  2. Android 15 Doze / ekran kapalıyken `ProtectionModeService` `10 sn` tick + `ADVERTISE_MODE` düşümünün gerçek pil eğrisinde tutarlılığı.
  3. OEM pil optimizasyonu ayar ekranı (`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` sonrası Xiaomi MIUI / Realme ColorOS ek kısıtlamaları).
  4. `FollowScreen` otomatik `kisa_id` yenilenme akışının gerçek sahada `30 sn` kisa_id çakışması veya geçici RSSI zıplamalarındaki hissi.
  5. Android 13/15 üzerinde runtime izin diyalogu sonrası `ScanOrchestrator`'ın gerçek GATT/BT durum değişiklikleriyle gecikmesiz (`<= 2 sn`) tarama başlatması.
