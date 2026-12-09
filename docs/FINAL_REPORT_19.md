# CANBAĞI — FAZ 12.1 KAPANIŞ RAPORU (FINAL_REPORT_19)

## 1. Dört Durum Özeti

| Durum | Kapsam |
| :--- | :--- |
| **DERLENDİ + TEST GEÇTİ** | G1–G8 kod + JVM/Compose/Robolectric testleri (`213/213` `:app`, `:protocol` `37`, `:core` `29`, `:sim` `10`, `/panel` `8`), `lintStandardDebug` (`0` hata), debug+release APK + R8, release guard'lar, `16 KB UYUMLU`, `10/10` bire-bir mutasyon, yasaklı UI taraması (`0`), PS AST (`0`) |
| **KODLANDI — DOĞRULANMADI** | `:server` `37/38` (`PostgresPostGisIntegrationTest.classMethod` — Docker Desktop daemon kapalı olduğu için başarısız; `:server` değiştirilmedi) |
| **CİHAZ TESTİ BEKLİYOR** | Xiaomi BT sonradan açılışında gerçek adaptör toparlanması, 20 dk kesintisiz yayın (sahte stall olmadan `seq=0` korunması), `nRF Connect` 2×5 dk + `G2 A/B/C` deneyi (`2,02 sn` kaynağı), Ara'dan çıkmadan 5 m uzaklaşma kronometresi (**4. Seans** — `docs/SESSION_GUIDE.md`) |
| **YAPILMADI** | Protokol bayt değişikliği (`v1.1`, `SYNC`, `COMMAND`), `ProtectionModeService` süreç-ölümü tam sahiplik taşıması, yeni özellik ekleme |

---

## 2. G1–G9 Görev Sonuçları

| Görev | Özet Değişiklik | Doğrulama |
| :--- | :--- | :--- |
| **G1** BT Tek Kaynak | `ScanPrerequisitesResolver` canlı adaptörden karar alır (`capabilities.bluetoothEnabled` karara karışmaz); `SCAN_START_BLOCKED` ham `bt/loc/missing_perms/consent` alanları loglar; `MainActivity` tek `liveBluetoothEnabled` kullanır | `ScanBluetoothSingleSourceTest` GEÇTİ; gerçek cihaz: CİHAZ TESTİ BEKLİYOR |
| **G2** Yayın Canlılığı & Restart | `evaluateBroadcastLiveness` zamana dayalı stall KALDIRILDI (yalnız BT kapandı, `onStartFailure`, callback durması, FGS ölümü); UI `"Son yayın"` kaldırıldı -> `"Yayın sürüyor · X dk"`; `restartBroadcastWithoutTombstone()` (`seq` sabit, tombstone yok, aktif GATT'ta 8 sn erteleme); `SessionRecorder` restart sayacı | `BroadcastLivenessAndRestartTest`, `DeepSleepClockResilienceTest`, `VictimScreenPanicUiTest` GEÇTİ |
| **G3** Tek Mod Logu | `PowerRuntimeController` tek `ADV_MODE_CHANGE` kaynağı; `VictimSosController.applyAdvertiseModeDecision` log atmaz; `onSosBroadcastRestarted()` 60 sn hızlı keşfi sıfırlamaz | `SingleAdvModeTimerTest` GEÇTİ |
| **G4** Yakalama GATT Bağımsız | `AndroidBleScanner` ayrı `captureExecutor` kullanır; `ThrottledBeaconSummaryLogger` ilk pakette anında `BEACON_CAPTURED` yazar (fazlalar sayaçta) — GATT sonucu asla beklenmez | `CaptureGattIsolationTest` & `RawRadioMetricsTest` GEÇTİ |
| **G5** Kalıcı Sayaçlar & Teşhis | `RawRadioMetricsTracker` 10 sn + kapanışta diske kaydeder, `"Seansı sıfırla"` & `"Ölçüm notu"` UI eklendi; `MiniBeaconDropReason`, payload/ilk-2-bayt/7-kovalı aralık histogramları, 4-hex kısa kaynak hash, `tarama_ayari` snapshot, `SUREC BLOKLARI` | `SessionPersistenceAndDiagnosticsTest` & `SessionRecorderTest` GEÇTİ |
| **G6** Zamana Dayalı Ara | `TimeAwareSignalEstimator` (`τ=6 sn`, 10 sn medyan, 12 sn/6 dB net değişim, 3 dB + 2 ardışık onay), `"Ölçülüyor"` başlangıcı + bant görünür, `FollowEstimatorRepository` 60 sn koruma, gerçek alım zamanından `Son duyulma`, 12 sn sessizlik + yeni kisa_id `<=1` bantta dokunulabilir geçiş bandı | `TimeAwareFollowEstimatorTest`, `FollowSignalBandAndDetailsTest`, `FollowSignalResilienceTest`, `NearbyAndFollowUiTest` GEÇTİ |
| **G7** `SESSION_GUIDE.md` 4. Seans | Önkoşullar + `Pil ayari intent`, `nRF Connect` 2×5 dk, `A/B/C` 2 yön, 20 dk GATT/yakalama, Ara ×3 kronometre, mesafe CSV, 10 dk ekran kapalı, `baslat_yerel.ps1` yükleme adımı eklendi | Doküman hazır; saha koşumu: CİHAZ TESTİ BEKLİYOR |
| **G8** Hata Yolu & İlk Açılış | `OnboardingFlowTracker` (`CONSENT_ACCEPTED -> PERMISSIONS_GRANTED -> BLUETOOTH_ENABLED -> FIRST_SCAN_STARTED`) damgalı `Ilk acilis akisi` özeti | `OnboardingFlowAndErrorPriorityTest` GEÇTİ |
| **G9** 10/10 Mutasyon & Kapanış | Tüm faz mutasyonları (`F121_M1..M10`) + temiz derleme/test/lint/16 KB/taramalar/rapor | Tamamlandı |

---

## 3. Ek Bulguların (E1–E5) Kaynak Koda Karşı Doğrulaması

| Bulgu | Doğrulama | Kod Kanıtı |
| :--- | :--- | :--- |
| **E1** `BEACON_CAPTURED` GATT'ten sonra yazılıyor | **Kısmen doğru** | Olay yakalama anı `tMs` ile alınıyordu ama `ThrottledBeaconSummaryLogger` (`if (cur == null)`) ilk paketi yazmayıp bir sonraki paketi/flush'ı bekletiyordu, bu yüzden `GATT_ERROR` satırından sonra dosyaya düşüyordu. Ayrıca `AndroidBleScanner` `mainHandler` kuyruğunu GATT ile paylaşıyordu (`G4` ikisini de ayırdı). |
| **E2** Xiaomi yeniden başlatma `seq` 2 artırıyor (`1->7`) | **Doğru** | `MainActivity` `onRestartBroadcast` `cancelSosAndStop() + triggerSos()` çağırdığı için her yeniden başlatmada imzalı CANCEL tombstone üretilip `seq` 2 artıyordu (`G2` ile kaldırıldı). |
| **E3** Süreç yenilenince seans özeti sıfırlanıyor (`ca0e0f=16` vs `23`) | **Doğru** | `RawRadioMetricsTracker` yalnız RAM'de tutuluyordu; süreç yeniden başlayınca sayaçlar sıfırlanıyordu (`G5` kalıcı dosya + `SUREC BLOKLARI` ekledi). |
| **E4** Paketler `2,02 sn` katları (`~1/sn` ham, `0xFFFF` gürültü) | **Doğru** | Loglarda `49` ve `41` `0xFFFF` gürültüsü `MiniBeaconCodec`'te elenmiş, `Aggregator` sıfır eleme yapmış; donanım mı yayıncı mı olduğu 4. seansta `nRF Connect` + `G2 A/B/C` ile ayrıştırılacak (**CİHAZ TESTİ BEKLİYOR**). |
| **E5** RSSI aynı çağrıda `−39..−89 dBm` oynuyor | **Doğru** | `ca0e0f` `−45..−78`, `b144af` `−39..−89` dBm oynamış; 5 örnekli medyan + 5 dB histerezis tepkiyi yavaşlatıyordu (`G6` `TimeAwareSignalEstimator` ekledi). |

---

## 4. Test Sayıları (`324 -> 335`)

| Modül | Önceki (Faz 12) | Faz 12.1 | Durum |
| :--- | :---: | :---: | :--- |
| `:protocol` | 37 | **37** | `37/37` geçti |
| `:core` | 29 | **29** | `29/29` geçti |
| `:sim` | 10 | **10** | `10/10` geçti |
| `:server` | 38 | **38** | `37/38` geçti (`PostgresPostGisIntegrationTest.classMethod` — Docker daemon kapalı; dokunulmadı) |
| `:app` | 201 | **213** | `213/213` geçti (`+11` yeni Faz 12.1 testi + `1` `onFinished`) |
| `/panel` (Vitest) | 8 | **8** | `8/8` geçti |
| **TOPLAM (`TEST_INVENTORY.md`)** | **324** | **335** | `JVM=327, Total=335` (`334` geçen / `1` Docker kapalı) |

---

## 5. Mutasyon Testi Sonuçları (10/10 Bire-Bir Yakalandı & Geri Alındı)

| ID | Dosya & Mutasyon | Yakalayan Test & İlk 3 Hata Satırı |
| :--- | :--- | :--- |
| `F121_M1` | `ScanOrchestrator.kt` — `cachedCapabilitiesBtForReportOnly` karara koy | `ScanBluetoothSingleSourceTest#g1_startsScanWhenLiveBtTurnsOnEvenIfCachedCapabilitiesRemainsFalse_andLogsRawPrereqsWhenBlocked`: `AssertionError: Canlı BT açılınca önbellek bayat olsa bile tarama ve yeşil UI başlamalı` (`Assert.java:89`, `Assert.java:42`) |
| `F121_M2` | `VictimSosController.kt` — `elapsedMs >= 15_000L` stall geri koy | `BroadcastLivenessAndRestartTest#g2_fiveMinutesAdvertisingNeverStallsOnTimeAlone_onlyStallsOnVerifiableSign_andRestartKeepsSeqNoTombstone`: `AssertionError: 5 dk boyunca Android callback gelmese de sahte stall olmamalı` (`Assert.java:89`, `Assert.java:42`) |
| `F121_M3` | `VictimSosController.kt` — `restartBroadcastWithoutTombstone` içinde `cancelSosAndStop()` çağır | `BroadcastLivenessAndRestartTest#g2_fiveMinutesAdvertisingNeverStallsOnTimeAlone_onlyStallsOnVerifiableSign_andRestartKeepsSeqNoTombstone`: `AssertionError: expected:<2> but was:<3>` (`Assert.java:89`, `Assert.java:835`) |
| `F121_M4` | `VictimSosController.kt` — `applyAdvertiseModeDecision` ikinci `ADV_MODE_CHANGE` logu ekle | `SingleAdvModeTimerTest#g3_emitsSingleAdvModeChangePerSosTransition_andRestartDoesNotResetFastDiscovery`: `AssertionError: Bir SOS geçişi boyunca tam 1 ADV_MODE_CHANGE olayı loglanmalı expected:<1> but was:<2>` (`Assert.java:89`, `Assert.java:835`) |
| `F121_M5` | `RawRadioMetrics.kt` — `ThrottledBeaconSummaryLogger` ilk paketi beklet | `CaptureGattIsolationTest#g4_capturePipelineAndFollowFlowContinueUnder100msWhileGattBlocks6Seconds_andBeaconLogWrittenInTimestampOrder`: `AssertionError: BEACON_CAPTURED yakalama anında yazılmalı` (`Assert.java:89`, `Assert.java:42`) |
| `F121_M6` | `RawRadioMetrics.kt` — `loadFromPersistence()` atla | `SessionPersistenceAndDiagnosticsTest#g5_persistsCountersAcrossProcessRestart_tracksDropReasonsHistogramsSourceHashesAndNoMacOrCoordsLeak`: `AssertionError: Süreç yenilenince ham sayaç korunmalı expected:<3> but was:<0>` (`Assert.java:89`, `Assert.java:835`) |
| `F121_M7` | `RawRadioMetrics.kt` — `WRONG_LENGTH` kontrolünü kapat | `SessionPersistenceAndDiagnosticsTest#g5_persistsCountersAcrossProcessRestart_tracksDropReasonsHistogramsSourceHashesAndNoMacOrCoordsLeak`: `AssertionError: expected:<1> but was:<null>` (`Assert.java:89`, `Assert.java:835`) |
| `F121_M8` | `TimeAwareSignalEstimator.kt` — `FollowEstimatorRepository` önbelleği yoksay | `TimeAwareFollowEstimatorTest#g6_repositoryPreservesEstimatorAcrossScreenExitWithin60s_andSilent12sOffersTappableSwitch`: `AssertionError: Çıkıp girince tahmin edici durumu korunmalı expected:<COOLING> but was:<NO_SIGNAL>` (`Assert.java:89`, `Assert.java:835`) |
| `F121_M9` | `TimeAwareSignalEstimator.kt` — pencereyi sabit 5 örnek yap | `TimeAwareFollowEstimatorTest#g6_6sWalkAwayTransitionsToCoolingAndWeakWithin12s_withoutSteadyFlipFlopUnder15DbNoise`: `AssertionError: 6 sn aralıklı uzaklaşmada 12 sn'de Soğuyor'a geçmeli expected:<COOLING> but was:<MEASURING>` (`Assert.java:89`, `Assert.java:835`) |
| `F121_M10` | `ScanOrchestrator.kt` — `FIRST_SCAN_STARTED` kaydını atla | `OnboardingFlowAndErrorPriorityTest#g8_recordsOnboardingFlowStepsInOrderWithTimestampsInSessionSummary`: `AssertionError` (`Assert.java:87`, `Assert.java:42`) |

---

## 6. Yakaladığım Hatalar & Güvenmediğim 5 Nokta

- **Yakaladığım test/kod hataları (Faz 12.1 sırasında düzeltildi):**
  1. `TimeAwareSignalEstimator`: çift-örnek tabanı + EMA aynı-yönlü onay eklenmeden 1 sn pik-sonrası-düşüşte (`12 sn` pencere içinde tepe varken) `COOLING` gecikiyordu.
  2. `FollowSignalController`: `lastReceivedSampleMs` başlangıçta `estimator.lastSampleTimestampMs()`'den alınmayınca çıkıp girmede `12 sn` sessizlik sıfırlanıyordu.
  3. `CaptureGattIsolationTest`: zamanlayıcı ilk ECDSA/executor ısınmasını da ölçtüğü için `132ms` sınırını aştı -> eşzamanlı GATT bloğu penceresinden ölçüldü (`<100ms`).
  4. `SessionPersistenceAndDiagnosticsTest`: MAC adresi kontrolü etiket `: ` karakteriyle çakışıyordu -> tam MAC regex'ine (`[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}`) çevrildi.
- **En az güvendiğim 5 nokta (4. Seans odak listesi):**
  1. Xiaomi (`2303CRA44A`) ROM'unda BT sonradan açıldığında `BroadcastReceiver` + `isBluetoothEnabledLive()`'ın her MIUI güç senaryosunda gecikmesiz çalışması.
  2. `AndroidBleAdvertiser` `isAdvertising()` / `lastFailureCode()`'un sessiz Android HAL yayın düşmelerini ne ölçüde yakaladığı (`AdvertisingSetCallback` opsiyonel API farkları).
  3. `TimeAwareSignalEstimator` `τ = 6 sn` / `6 dB` net değişim eşiklerinin gerçek enkaz duvarı + `2,02 sn` seyrek paket hızında (`4. Seans` adımı 4) tepki süresi.
  4. `0xFFFF` gürültüsünün (Xiaomi `49`, Realme `41` paket) gerçek `A/B/C` ve `nRF Connect` ölçümlerinde alıcı donanım filtresini doyurup doyurmadığı.
  5. `baslat_yerel.ps1` + Wi-Fi üzerinden gerçek iki telefondan sunucuya yükleme + Windows Güvenlik Duvarı davranışı (`4. Seans` adımı 7).
