# CanBağı — Faz 14.5 Kapanış Raporu (`FINAL_REPORT_26`)

> Tarih: 2026-12-14 · Kapsam: **Faz 14.5** (3 Telefon Canlı Rapor İncelemesi + Claude Çapraz Doğrulama Düzeltmeleri `K1–K4` / `O1–O7` / `#1–#5`) · Commitler: `1613592`, kapanış commit'i

## 1. Çözülen Kök Nedenler ve Rapor İyileştirmeleri (`F1–F10`)

| Kod | Tespit Edilen Sorun | Uygulanan Düzeltme | Durum |
|---|---|---|---|
| **F1 (`K1/#1`)** | Realme `RejectedExecutionException` çökmesi (`stopAll` sonrası 10 sn gecikmeli `LOW_POWER` callback'inin `shutdownNow()` yapılmış `captureExecutor`'a düşmesi) | `ForegroundScanCoordinator.stopScanningWithReason()` içinde `bgGraceGeneration++`; `ProcessExitDiagnostics.kt` (`safeDispatchToExecutor` + süreç ömürlü `ProcessBleExecutors`); `AndroidBleScanner` aktif/kapalı ve boş batch koruması | **DERLENDİ+TEST GEÇTİ** (`CİHAZ TESTİ BEKLİYOR`: canlı batch) |
| **F2 (`K2/#2`)** | Samsung taşıyıcı (`LOW_POWER`, ~2073 ms aralık) nedeniyle BLE bağlantısı `4.3–5.4 sn` sürüp `6 sn` relay oturumlarının 2/3'ü `RELAY_GATT_TIMEOUT` yiyordu | `RelaySchedulerConfig.sessionTimeoutMs = 15_000L`, `AndroidRelayGattClientTransport` `15_000L` tavan, `buildCarrierAdvertiseSettings` varsayılan `ADVERTISE_MODE_BALANCED`, `RelayExchangeOutput` + `RELAY_SESSION_END` aşama süreleri (`connect_ms`, `mtu_ms`, `discover_ms`, `transfer_ms`) | **DERLENDİ+TEST GEÇTİ** (`CİHAZ TESTİ BEKLİYOR`: canlı A→B→C) |
| **F3 (`K3/#3-4`)** | Realme→Xiaomi doğrudan GATT `status=-3: readCharacteristic baslatilamadi` (`331 ms`) + adres/bağlanabilirlik ayrımı eksikti | `ScanAndGattResilience.kt` + `AndroidBleTransports.kt` (`GattClientOperationGuard`: çift `onMtuChanged`/`onServicesDiscovered` kilidi); `ScannedBleFrame.isConnectable`, `GATT_ATTEMPT` `peer` + `connectable`, `VolunteerCapturePipeline` çoklu kurtarıcı `50–350 ms` rastgele jitter | **DERLENDİ+TEST GEÇTİ** (`CİHAZ TESTİ BEKLİYOR`: Android 15 GATT) |
| **F4 (`K4`)** | Xiaomi'de Bluetooth kapalıyken `10 sn` sonra `SCAN_START(LOW_POWER)` basılıyordu | `ForegroundScanCoordinator` `isBluetoothEnabled` kontrolü (`ensureDesiredScanning` + 10 sn gecikme içi) ve `MainActivity` `ON_STOP` kontrolü; `AndroidBleScanner` canlı `adapter.isEnabled` kontrolü | **DERLENDİ+TEST GEÇTİ** (`CİHAZ TESTİ BEKLİYOR`: BT off geçişi) |
| **F5 (`O1`)** | Samsung relay sunucusu çalıştığı halde raporda `okuma=0` görünüyordu | `AndroidGattServerTransport` + `SessionRecorder`: `disconnected`, `sync_read` (`ok`, `len`) ve `sync_write` (`ok`, `len`) olayları ve özet sayaçları (`kopma=..., sync_okuma=..., sync_yazma=...`) | **DERLENDİ+TEST GEÇTİ** (`CİHAZ TESTİ BEKLİYOR`: canlı sunucu) |
| **F6 (`O2`)** | `c93a` hash'i hem `onRawScanCallback` hem `onSyncServiceCallback`'te çift sayılıyordu (`74 > 47`) | `RawRadioMetrics.onSyncServiceCallback(..., countSourceHash = false)` ile çift sayım giderildi, boş batch koruması eklendi | **DERLENDİ+TEST GEÇTİ** |
| **F7 (`O3`)** | Samsung'da eski APK süreçleri (#1–#5) yeni seansa karışıyor, taşıyıcı süresi `0ms`, `death_hint` `USER_REQUESTED` yerine `BG_KILLED_NO_FGS` ve BT-kapalı `multi_adv=false` yazıyordu | `SessionEventType.SESSION_START` (`Seans ID:` + APK derleme değişimi/sıfırlama izolasyonu), açık `CARRIER_BEACON_START`/`ADV_START` bitiş hesabı, `ProcessDeathHintResolver` (`ExitInfo` önceliği) ve `BleCapabilityCache` | **DERLENDİ+TEST GEÇTİ** (`CİHAZ TESTİ BEKLİYOR`: gerçek ölüm/BT off) |
| **F8 (`O4`)** | Önce doğrudan mini-beacon ardından relay tam paket geldiğinde `Dogrudan-aktarilan birlesme=0` kalıyordu | `NearbyCallsRepository`: çift yönlü `RELAY_DIRECT_MERGE` ve `indices` üzerinden `FullPacket` metadata zenginleştirme | **DERLENDİ+TEST GEÇTİ** |
| **F9 (`O5`)** | Xiaomi `Güvendeyim` sonrası `LaunchedEffect` yarışı `6 ms` sonra sahte `POWER_TIER_CHANGE(from=START)` üretiyordu | `PowerRuntimeController` (`sosRunning` kilidi) ve `MainActivity` `markSafe`/`cancelSos` sıralaması düzeltildi | **DERLENDİ+TEST GEÇTİ** |
| **F10 (`O6-O7/#5`)** | `on_enqueue` ~8 sn sabit backoff'suz yükleme fırtınası, aynı `tMs` `ATTEMPT/RESULT`, `pending=0` hayalet denemeler, offline loopback otomatik denemesi ve sabit `trigger=CONSENT_GRANTED` | `DirectUploadBackoff` (`10s -> 300s`), `DirectUploadOutcomeRecorder` ayrı `attemptMs` / `nowMs`, `runAutoReconnectSync` `pendingCount > 0` + canlı çevrimiçi şartı ve doğru `ScanTrigger` | **DERLENDİ+TEST GEÇTİ** (`CİHAZ TESTİ BEKLİYOR`: canlı LAN sunucu) |

## 2. Test Sayıları ve Doğrulamalar

- **Önceki baz (`FINAL_REPORT_25`):** `392 JVM + 8 Panel = 400 PASS`
- **Faz 14.5 (`python tools\test_inventory.py`):** **`402 JVM + 8 Panel = 410 PASS` (`+10` yeni test, `0` başarısız, `0` atlanan)**
  - `:protocol:test`: **37/37** · `:core:test`: **29/29** · `:sim:test`: **10/10** · `:app:testStandardDebugUnitTest`: **286/286** (`Faz145FullAuditFixesTest`: **10/10** dahil)
  - `:server:test`: **Docker durumu = `KAPALI`** (`PostgresPostGisIntegrationTest` **ORTAM**; non-Docker 8 sınıf **40/40** PASS)
  - `/panel` (`npm run build && npm test`): **8/8** Vitest PASS
- **Kontroller:** `:verifyNoMutationResidue` GEÇTİ, `lintStandardDebug` (`0 errors, 52 warnings`), `assembleStandardDebug`/`NflTestDebug`/`StandardRelease` GEÇTİ, `verifyNoTestCryptoInRelease` GEÇTİ, `verifyNoCleartextInRelease` GEÇTİ, `tools\check_16kb.ps1` (release **16 KB UYUMLU**, `zipalign -P 16 -c 4 exit=0`), PowerShell AST (`PS_AST_ERRORS=0`), UI yasaklı kelime ihlali **0** (`ui/*.kt` içindeki 5 eşleşme yalnızca kural yorum satırları), `git diff --stat 2854e0a~1..HEAD -- android/protocol` **boş**.

## 3. Mutasyon Tablosu (`4/4` — `tools/run_mutation.ps1` ile Gerçek JUnit Çıktıları)

| Kod | Mutasyon | Yakalayan Test | Gerçek Başarısızlık Çıktısı | Kontrol |
|---|---|---|---|---|
| `F145_M1` | `ForegroundScanCoordinator.kt`: `stopScanningWithReason` içinden `bgGraceGeneration++` kaldırıldı | `Faz145FullAuditFixesTest#f1_stopAllCancelsPendingBackgroundGraceAndSafeDispatchHandlesShutdown` (`Faz145FullAuditFixesTest.kt:114`) | `java.lang.AssertionError: stopAll() bekleyen arka plan gecisini iptal etmeli (zombi LOW_POWER yok) expected:<1> but was:<2>` | `RelaySessionReportTest` (`1/1`) + diğer 9 `Faz145FullAuditFixesTest` geçti |
| `F145_M2` | `ForegroundScanCoordinator.kt`: `isBluetoothEnabled()` çağrıları `true` ile değiştirildi | `Faz145FullAuditFixesTest#f4_backgroundGraceDoesNotStartScanWhenBluetoothIsOff` (`Faz145FullAuditFixesTest.kt:270`) | `java.lang.AssertionError: Bluetooth kapaliyken 10 sn arka plan zamanlayicisi SCAN_START basmamali expected:<1> but was:<2>` | `RelaySessionReportTest` (`1/1`) + diğer 9 `Faz145FullAuditFixesTest` geçti |
| `F145_M3` | `RawRadioMetrics.kt`: `if (countSourceHash && !sourceHash.isNullOrBlank())` -> `if (!sourceHash.isNullOrBlank())` | `Faz145FullAuditFixesTest#f6_syncCarrierPacketNotDoubleCountedInSourceHash` (`Faz145FullAuditFixesTest.kt:306`) | `java.lang.AssertionError: Kaynak hash sayisi cift sayilip 2 olmamali expected:<1> but was:<2>` | `RelaySessionReportTest` (`1/1`) + diğer 9 `Faz145FullAuditFixesTest` geçti |
| `F145_M4` | `UploadDiagnostics.kt`: `DirectUploadBackoff.shouldAllow` -> `true` döndür | `Faz145FullAuditFixesTest#f10_directUploadBackoffExponentialAndSeparateAttemptResultTimestamps` (`Faz145FullAuditFixesTest.kt:460`) | `java.lang.AssertionError: Basarisizliktan hemen sonra 5 sn icinde yeni denemeye izin verilmemeli` | `UploadSelfDiagnosticsTest` (`1/1`) + diğer 9 `Faz145FullAuditFixesTest` geçti |

## 4. Bir Sonraki Saha Testi Öncesi Kontrol Listesi (`CİHAZ TESTİ BEKLİYOR`)

1. **Üç telefona da yeni APK** (`android/app/build/outputs/apk/standard/debug/app-standard-debug.apk`) kurun; Samsung'ta verileri sıfırlayıp temiz kurulum yapın (yine de `SESSION_START` bundan sonra eski seansları otomatik izole eder).
2. **Ayarlar → Sunucu Adresi:** `adb reverse tcp:8080 tcp:8080` yoksa `127.0.0.1:8080` yerine bilgisayarın LAN IP'sini (`http://<PC_LAN_IP>:8080`) girip **Bağlantıyı dene** ile doğrulayın.
3. **Pil Muafiyeti:** Üç telefonda da Ayarlar'dan "Pil Ayarını Aç" ile **"Kısıtlama yok"** verin (`Pil ayari intent: acildi`).
4. **İzole A→B→C ve `Güvendeyim` Testi:** A (`Xiaomi`) yayın gücünü **`Çok düşük` (`ULTRA_LOW`)** yapıp C (`Realme`) ile araya duvar koyun; önce C'de A paket sayısının `0` olduğunu doğrulayın, ardından B'den `hop1` aktarımı + yükleme + `Güvendeyim` tombstone aktarımını test edin.
