# CanBağı — Faz 14.4 Kapanış Raporu (`FINAL_REPORT_25`)

> Tarih: 2026-12-14 · Kapsam: **Faz 14.4** (10 Maddelik Saha İnceleme Sertleştirmesi) · Commitler: `57680db`, kapanış commit'i

## 1. Uygulanan Sertleştirmeler (`M1–M10`)

| Madde | Sorun / Risk | Uygulanan Düzeltme | Durum |
|---|---|---|---|
| **M1** | `UnknownHostException` ve `ConnectException` `DNS_OR_CONNECT_REFUSED` altında karışıyordu | `UploadDiagnostics.kt` & `HttpUploadApi.kt`: `UploadFailureReason.DNS_ERROR` ve `UploadFailureReason.CONNECT_REFUSED` ayrıldı (`127.0.0.1:8080` debug varsayılanı Ayarlar'dan değiştirilene dek korunur) | **DERLENDİ+TEST GEÇTİ** (`CİHAZ TESTİ BEKLİYOR`: LAN/USB sunucu) |
| **M2** | Kuyruğa ekleme anında anlık yükleme denemesi raporlanmıyor, çevrimiçi hata sonrası WorkManager yedeği tetiklenmiyordu | `DirectUploadOutcomeRecorder.recordOutcome(...)` & `MainActivity.kt`: `reason="on_enqueue"` ile `UPLOAD_ATTEMPT` + `UPLOAD_RESULT` kaydı ve çevrimiçi başarısızlıkta `OutboxSyncWorker.enqueueWhenConnected` | **DERLENDİ+TEST GEÇTİ** (`CİHAZ TESTİ BEKLİYOR`: canlı ağ) |
| **M3** | Gönüllü (B/C) cihazlarda Koruma Modu ön plan servisi başlamıyor, arka plan süreç ölümüne karşı koruma kalmıyordu | `ProtectionModeService.kt`, `strings.xml`, `MainActivity.kt`: `ProtectionServiceMode.VOLUNTEER_LISTENING` (`ACTION_START_VOLUNTEER`, `startVolunteerListening`, `notification_volunteer_listening`) eklendi | **DERLENDİ+TEST GEÇTİ** (`CİHAZ TESTİ BEKLİYOR`: Samsung/Xiaomi FGS) |
| **M4** | Süreç ölümü yalnızca tahmin sezgisiyle (`death_hint`) kalıyor, gerçek çıkış/çökme nedeni kaydedilmiyordu | `ProcessExitDiagnostics.kt`, `AndroidExitDiagnostics.kt`, `SessionRecorder.kt`, `MainActivity.kt`: API 30+ `ApplicationExitInfo` + koordinat maskeli `CrashEvidenceStore` (`Son cikis (ExitInfo):`, `Son cokme (Crash):`) | **DERLENDİ+TEST GEÇTİ** (`CİHAZ TESTİ BEKLİYOR`: gerçek ölüm) |
| **M5** | Yaklaşmada (-50 dBm'e iyileşmede) erken GATT retry yoktu ve sunucu tarafı `onServiceAdded`/`connected`/`read` olayları raporda görünmüyordu | `VolunteerCapturePipeline.kt` (`>= 10_000 ms` ve `+15 dB` iyileşmede erken retry) & `AndroidGattServerTransport` + `SessionRecorder.kt` (`GATT_SERVER_EVENT` 4-hex peer hash) | **DERLENDİ+TEST GEÇTİ** (`CİHAZ TESTİ BEKLİYOR`: canlı GATT) |
| **M6** | `ScanRestartGuard` penceresi süreç yeniden doğunca sıfırlanıyordu (30 sn'de >5 başlatma riski) | `ScanAndGattResilience.kt` & `MainActivity.kt`: kalıcı `persistenceFile` (`session_reports/scan_starts.txt`) ile süreçler arası pencere koruması | **DERLENDİ+TEST GEÇTİ** |
| **M7** | `configChanges` dar kalıp ikincil yapılandırma değişimlerinde Activity + BLE kapanmasına yol açabiliyordu | `AndroidManifest.xml` (`density|fontScale|locale|layoutDirection|colorMode`) + `ActivityDisposePolicy.shouldStopBleResources` | **DERLENDİ+TEST GEÇTİ** |
| **M8** | Samsung `5ef524` yaklaşma izinde (`-79 -> -50 dBm`) `2 sn` dwell sonrası `WARMING` geçişi doğrulanmamıştı | `Faz144ReviewHardeningTest.kt`: Samsung izi `TimeAwareSignalEstimator` ile tekrarlandı (`WARMING <= 16500 ms`, `<= 3` geçiş) | **DERLENDİ+TEST GEÇTİ** |
| **M9** | Cihaz saatleri yalnızca `elapsedRealtime` olduğundan korelasyon zordu ve APK derleme kimliği raporda yoktu | `android/app/build.gradle.kts` (`BuildConfig.GIT_SHA`), `SessionRecorder.kt` (`Derleme:`, `Zaman cipasi:` epoch+monotonic); Realme `24B / 0x1601` dış BLE cihazı paketi olarak teyit edildi | **DERLENDİ+TEST GEÇTİ** |
| **M10** | Sertleştirmelerin regresyon ve mutasyon kapsamı eksikti | `Faz144ReviewHardeningTest.kt` (`9/9` test) + `4/4` gerçek çıktılı mutasyon doğrulaması (`F144_M1..F144_M4`) | **DERLENDİ+TEST GEÇTİ** |

## 2. Test Sayıları ve Doğrulamalar

- **Önceki baz (`FINAL_REPORT_24`):** `383 JVM + 8 Panel = 391 PASS`
- **Faz 14.4 (`python tools\test_inventory.py`):** **`392 JVM + 8 Panel = 400 PASS` (`+9` yeni test, `0` başarısız, `0` atlanan)**
  - `:protocol:test`: **37/37** · `:core:test`: **29/29** · `:sim:test`: **10/10** · `:app:testStandardDebugUnitTest`: **276/276** (`Faz144ReviewHardeningTest`: **9/9** dahil)
  - `:server:test`: **Docker durumu = `KAPALI`** (`PostgresPostGisIntegrationTest` **ORTAM** — Docker yokken `DockerClientProviderStrategy.java:274` `IllegalStateException` ile kalır; non-Docker 8 sınıf **40/40** PASS)
  - `/panel` (`npm run build && npm test`): **8/8** Vitest PASS
- **Kontroller:** `:verifyNoMutationResidue` GEÇTİ, `lintStandardDebug` (`0 errors, 51 warnings`), `assembleStandardDebug`/`NflTestDebug`/`StandardRelease` GEÇTİ, `verifyNoTestCryptoInRelease` GEÇTİ, `verifyNoCleartextInRelease` GEÇTİ, `tools\check_16kb.ps1` (release **16 KB UYUMLU**, `zipalign -P 16 -c 4 exit=0`), PowerShell AST (`PS_AST_ERRORS=0`), `UI_KT=0`, `git diff --stat 2854e0a~1..HEAD -- android/protocol` **boş**.

## 3. Mutasyon Tablosu (`4/4` — `tools/run_mutation.ps1` ile Gerçek JUnit Çıktıları)

| Kod | Mutasyon | Yakalayan Test | Gerçek Başarısızlık Çıktısı | Kontrol |
|---|---|---|---|---|
| `F144_M1` | `CanBagiDatabase.kt`: `.allowMainThreadQueries()` kaldırıldı | `Session6RootCauseFixesTest#b3_roomLocalStoreOpensWithoutSilentFallbackAndSessionReportIncludesStoreBackend` (`Session6RootCauseFixesTest.kt:155`) | `java.lang.AssertionError: CanBagiDatabase.openEncrypted ana thread init çökmesini önlemek için allowMainThreadQueries eklemelidir` | `RelaySessionReportTest` (`1/1`) + diğer 5 `Session6RootCauseFixesTest` geçti |
| `F144_M2` | `UploadDiagnostics.kt`: `UnknownHostException -> UploadFailureReason.CONNECT_REFUSED` | `Faz144ReviewHardeningTest#m1_uploadErrorClassifierSeparatesDnsErrorFromConnectRefused` (`Faz144ReviewHardeningTest.kt:53`) | `java.lang.AssertionError: UnknownHostException DNS_ERROR donmelidir expected:<DNS_ERROR> but was:<CONNECT_REFUSED>` | `RelaySessionReportTest` (`1/1`) + diğer 8 `Faz144ReviewHardeningTest` geçti |
| `F144_M3` | `VolunteerCapturePipeline.kt`: `val strongRssiImprovement = false` | `Faz144ReviewHardeningTest#m5_gattRetriesEarlyOnStrongRssiImprovement_andServerEventsAppearInReport` (`Faz144ReviewHardeningTest.kt:158`) | `java.lang.AssertionError: Guclu RSSI iyilesmesinde (+30 dB) erken GATT retry tetiklenmelidir expected:<2> but was:<1>` | `CaptureGattIsolationTest` (`1/1`) + diğer 8 `Faz144ReviewHardeningTest` geçti |
| `F144_M4` | `ScanAndGattResilience.kt`: `loadFromDisk()` erken dönüş (`if (true) return`) | `Faz144ReviewHardeningTest#m6_scanRestartGuardPersistsWindowAcrossProcessRestarts` (`Faz144ReviewHardeningTest.kt:185`) | `java.lang.AssertionError: Kalici ScanRestartGuard surec yenilense bile 30 sn penceresini korumalidir` | `ScanAndGattResilienceTest` (`5/5`) + diğer 8 `Faz144ReviewHardeningTest` geçti |

## 4. Bir Sonraki Saha Testi Öncesi Hatırlatma

1. Üç telefona da yeni `android/app/build/outputs/apk/standard/debug/app-standard-debug.apk` kurun (`git` derleme kimliği `Derleme:` satırında görülecektir).
2. `adb reverse tcp:8080 tcp:8080` kullanılmıyorsa **Ayarlar → Sunucu Adresi** alanına `127.0.0.1:8080` yerine bilgisayarın yerel LAN IP'sini (`http://<PC_LAN_IP>:8080`) girin.
3. Üç telefonda da pil muafiyeti düğmesine basıp "Kısıtlama yok" verin ve rapor notundan/seçiciden cihaz rolünü (`A`/`B`/`C`) işaretleyin.
