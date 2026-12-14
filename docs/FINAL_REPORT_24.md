# CanBağı — Faz 14.3 Kapanış Raporu (`FINAL_REPORT_24`)

> Tarih: 2026-12-14 · Kapsam: **Faz 14.3** (3 telefonlu 6. Seans ön test raporlarındaki 6 kök nedenin düzeltilmesi) · Commitler: `3bb9930`, `2755f34`, kapanış commit'i

## 1. Çözülen Kök Nedenler (`B1–B6`)

| Kod | Tespit Edilen Sorun | Uygulanan Düzeltme | Durum |
|---|---|---|---|
| **B1** | Alıcılar (`Samsung`, `Xiaomi`) GATT okumasını 539–2057 ms'de bitirip `onFullPacketCaptured` istisnasını `.getOrNull()` ile `"failed"` maskeliyordu (`0/12` GATT); `requestMtu(247)` `false` dönerse keşif başlamıyor, sunucu MTU dilimlemesi yapmıyordu | `VolunteerCapturePipeline.kt`: `handleGattResult` ana thread dışında `dispatchGatt`'a taşındı, gerçek istisna sınıfı+mesajı+bayt uzunluğu (`decode_err:...:... (bytes=N)`) loglandı. `AndroidBleTransports.kt`: `requestMtu(247)` `false` yedeği (`discoverServices`), sunucu Read Blob için `peerMtu - 1` dilimleme ve `readCharacteristic` ret kontrolü eklendi. | **DERLENDİ+TEST GEÇTİ** (`CİHAZ TESTİ BEKLİYOR`: canlı GATT) |
| **B2** | `AndroidGattServerTransport.startServer` `primaryFullService` ve `SYNC_SERVICE_UUID` servislerini arka arkaya senkron ekleyince Android yığınında 2. servis düşme riski taşıyordu | `RelayGattServer.kt` içine saf Kotlin `GattServerServiceQueue<T>` eklendi; `AndroidGattServerTransport` içinde `onServiceAdded` geldikten sonra sıradaki servis ekleniyor. | **DERLENDİ+TEST GEÇTİ** (`CİHAZ TESTİ BEKLİYOR`: canlı BLE) |
| **B3** | `CanBagiDatabase.openEncrypted` `.allowMainThreadQueries()` içermediği için `MainActivity` ana thread'de açarken `RoomSqlCipherLocalStore.init` çöküp sessizce `FallbackInMemoryLocalStore()`'a düşüyordu | `CanBagiDatabase.kt`: `.allowMainThreadQueries()` + yazma işleri için tek-thread `writeExecutor`; `AndroidPlatformServices.kt`: `activeStoreBackendLabel`; `SessionRecorder.kt` + `MainActivity.kt`: `Depo: ROOM_SQLCIPHER / IN_MEMORY_FALLBACK` rapora eklendi. | **DERLENDİ+TEST GEÇTİ** (`CİHAZ TESTİ BEKLİYOR`: canlı SQLCipher) |
| **B4** | Xiaomi yürüyüş izinde `TimeAwareSignalEstimator` 8,5 sn'de 10 kez `STEADY ↔ COOLING` titriyordu | `TimeAwareSignalEstimator.kt`: `trendExitNetChangeDb = 3.5`, `trendMinDwellMs = 2_000L` ve `trendStrongReversalDb = 9.0` histerezis + minimum kalış süresi eklendi. | **DERLENDİ+TEST GEÇTİ** |
| **B5** | Konfigürasyon değişiminde `MainActivity` yeniden oluşup `scanCoordinator.stopAll()` / `APP_PROCESS_START` basıyordu | `AndroidManifest.xml`: `.MainActivity` `android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|uiMode|keyboardHidden"`; `SessionRecorder.kt`: süreç başı tek `ProcessSessionFlag`. | **DERLENDİ+TEST GEÇTİ** |
| **B6** | `FIRST_SCAN_STARTED` yeniden başlatmada tekrarlanıyor, `P0` politikası SOS açılışında taramayı gereksiz yeniliyor, hızlı `UPLOAD_ATTEMPT` eski `slow_reason`'ı temizlemiyordu | `ScanOrchestrator.kt` (`markFirstScanStarted()` diskte tekil), `ForegroundScanCoordinator.kt` (`forceParamRefresh = false`), `SessionRecorder.kt` (`UPLOAD_ATTEMPT` `slow_reason` sıfırlaması). | **DERLENDİ+TEST GEÇTİ** |

## 2. Test Sayıları ve Doğrulamalar

- **Önceki baz (`FINAL_REPORT_23`):** `377 JVM + 8 Panel = 385 PASS`
- **Faz 14.3 (`python tools\test_inventory.py`):** **`383 JVM + 8 Panel = 391 PASS` (`+6` yeni test, `0` başarısız, `0` atlanan)**
  - `:protocol:test`: **37/37** · `:core:test`: **29/29** · `:sim:test`: **10/10** · `:app:testStandardDebugUnitTest`: **267/267** (`Session6RootCauseFixesTest`: **6/6** + 9 regresyon sınıfı dahil)
  - `:server:test`: **Docker durumu = `KAPALI`** (`PostgresPostGisIntegrationTest` **ORTAM**; non-Docker 8 sınıf **40/40** PASS)
  - `/panel` (`npm run build` + `npm test`): **8/8** Vitest PASS
- **Kontroller:** `:verifyNoMutationResidue` GEÇTİ, `lintStandardDebug` (`0` hata), `assembleStandardDebug`/`NflTestDebug`/`StandardRelease`, `verifyNoTestCryptoInRelease`, `verifyNoCleartextInRelease`, `tools\check_16kb.ps1` (release **16 KB UYUMLU**, `zipalign -P 16 -c 4 exit=0`), PowerShell AST (`0` hata), `UI_KT=0` (`STRINGS_XML=4` eski Faz 9.3 `"Yakındaki..."`), `git diff --stat 2854e0a~1..HEAD -- android/protocol` **boş**.

## 3. Mutasyon Tablosu (`3/3` — `tools/run_mutation.ps1` ile Gerçek JUnit Çıktıları)

| Kod | Mutasyon | Yakalayan Test | Gerçek Başarısızlık Çıktısı | Kontrol |
|---|---|---|---|---|
| `F143_M1` | `VolunteerCapturePipeline.kt`: decode istisnasını `"failed"` olarak maskele | `Session6RootCauseFixesTest#b1_gattDecodeOrStoreExceptionIsLoggedWithRealReasonAndByteLenNotMaskedAsFailed` (`Session6RootCauseFixesTest.kt:115`) | `java.lang.AssertionError: Decode hatasi 'failed' diye maskelenmemelidir: {"tMs":10000,"ev":"GATT_ERROR","d":{"kisa_id":"5ef524","err":"failed","reason":"failed","duration_ms":"0"}}` | Diğer 5 `Session6RootCauseFixesTest` + `CaptureGattIsolationTest` (`1/1`) geçti |
| `F143_M2` | `RelayGattServer.kt`: `while (!inFlight && pending.isNotEmpty())` yerine `while (pending.isNotEmpty())` | `Session6RootCauseFixesTest#b2_gattServerServiceQueueWaitsForOnServiceAddedBeforeAddingSyncService` (`Session6RootCauseFixesTest.kt:130`) | `java.lang.AssertionError: Ilk addService cagrilarinda yalniz PRIMARY eklenmelidir; SYNC onServiceAdded beklemelidir expected:<[PRIMARY]> but was:<[PRIMARY, SYNC]>` | Diğer 5 `Session6RootCauseFixesTest` + `RelayGattServerTest` (`2/2`) geçti |
| `F143_M3` | `TimeAwareSignalEstimator.kt`: `stayWarm`/`stayCool` histerezis + `2 sn` dwell blokunu kaldır | `Session6RootCauseFixesTest#b4_timeAwareEstimatorDoesNotFlapOnXiaomiWalkingTrace` (`Session6RootCauseFixesTest.kt:203`) | `java.lang.AssertionError: Gurultulu yuruyus izinde 6.5 sn icinde durum gecisleri <= 3 olmalidir (mevcut=4)` | Diğer 5 `Session6RootCauseFixesTest` + `TimeAwareFollowEstimatorTest` (`4/4`) geçti |
