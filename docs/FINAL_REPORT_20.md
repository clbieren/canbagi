# CANBAĞI — FAZ 13 KAPANIŞ RAPORU (FINAL_REPORT_20)

## 1. Dört Durum Özeti

| Durum | Kapsam |
| :--- | :--- |
| **DERLENDİ + TEST GEÇTİ** | G1–G7 kod + JVM/Compose/Robolectric testleri (`235/235` `:app`, `:protocol` `37`, `:core` `29`, `:sim` `10`, `/panel` `8`), `lintStandardDebug` (`0` hata), `standardDebug` + `nflTestDebug` + `standardRelease` (R8) APK, `:app:verifyNoTestCryptoInRelease`, `:app:verifyNoCleartextInRelease`, `check_16kb.ps1` (debug+release `16 KB UYUMLU`), `8/8` bire-bir mutasyon, yasaklı ifade taraması, PS AST (`0` hata) |
| **KODLANDI — DOĞRULANMADI** | `:server:test` `39/40` (`PostgresPostGisIntegrationTest.classMethod` — Docker Desktop daemon bu Windows oturumunda çalışmadığı için `DockerClientProviderStrategy.java:274 IllegalStateException`; Docker-dışı tüm 7 `:server` test sınıfı `39/39` geçti; `:server` kodu Faz 13'te değiştirilmedi) |
| **CİHAZ TESTİ BEKLİYOR** | G1 Yayın Deneyi (`M1..M5` Xiaomi→Samsung/Realme 2,02 sn / `status=8` kök neden ölçümü), G2 `P0` vs `P1` gerçek BLE karşılaştırması, G3 `AdvertisingSet` (API 26+) gerçek yonga tepkisi, G5 `nflTest` Samsung/Realme konum izni olmadan tarama davranışı, G6 iki telefon + `baslat_yerel.ps1` Wi-Fi yükleme ve `≤15 sn` gecikme ölçümü (**5. Seans** — `docs/SESSION_GUIDE.md`) |
| **YAPILMADI** | Protokol bayt değişikliği (`v1.1`, `SYNC`, `COMMAND` — `git diff android/protocol` boş), `A→B→C` çok-sekmeli relay (Faz 14'e erteli), varsayılan üretim modlarını (`LEGACY_START_ADVERTISING`, `P0_KEEP_LOW_LATENCY`) değiştirme |

---

## 2. G1–G8 Görev Sonuçları

| Görev | Özet Değişiklik | Doğrulama |
| :--- | :--- | :--- |
| **G1** Yayın Deneyi (`M1..M5`) | `AdvertiseExperimentRunner.kt` (Ayarlar → "Yayın deneyi": `M1` mevcut, `M2` AdvSet bağlanabilir, `M3` AdvSet `connectable=false`/`scannable=false`, `M4`/`M5` kendi taramayı deney süresince durdurup bitiş/iptalde geri başlatma; `TEST` etiketi, rıza/SOS kilidi, `ADV_EXPERIMENT` + tablo) | `AdvertiseExperimentRunnerTest` (`2/2`) GEÇTİ; gerçek cihaz: CİHAZ TESTİ BEKLİYOR |
| **G2** SOS Aktifken Tarama Politikası | `ForegroundScanCoordinator.kt` içine `SosActiveScanPolicy` (`P0_KEEP_LOW_LATENCY` varsayılan, `P1_THROTTLE_AND_STOP_SCREEN_OFF` `LOW_POWER` duty `≤20` / arka planda durdur); Ayarlar seçici + `SessionRecorder` satırı | `SosActiveScanPolicyTest` (`1/1`) GEÇTİ; gerçek cihaz: CİHAZ TESTİ BEKLİYOR |
| **G3** Yayın API Stratejisi | `AdvertiserStrategy.kt` (`LEGACY_START_ADVERTISING`, `ADVERTISING_SET_API26`), `DelegatingBleAdvertiser` (önce aktif seti durdurur — tek set kuralı), `AdvertisingSetCallbackStateTracker` (6 callback + hata logları), `AndroidLegacyAdvertiserStrategy` & `AndroidAdvertisingSetStrategy` | `AdvertiserStrategyTest` (`2/2`) GEÇTİ; gerçek cihaz: CİHAZ TESTİ BEKLİYOR |
| **G4** Pürüz Düzeltmeleri (a–e) | (a) `RawRadioMetrics.onListedCount` monotonik maksimum + kalıcı; (b) `FollowSignalController.tick()` `MEASURING→NO_SIGNAL` ilk geçişinde `timeoutCount++`; (c) `OnboardingFlowTracker` kalıcı dosya + `reset()`; (d) `ProcessDeathHintStore` (`APP_PROCESS_START` önceki süreç ipucu); (e) Seans Raporuna Rol + Aralık (m) alanı | `Session4GlitchFixesTest` (`4/4`) GEÇTİ |
| **G5** Samsung Konum İzin Akışı | `OnboardingWizardScreen.kt` 3. perdede her izin ayrı (`Verildi`/`Eksik`) + konum açıklaması (`101 krk ≤ 120`) + `"İzin ver"`; `WarningBannerSelector` konum eksikken engelleyici `"Tarama için konum izni gerekli"`; `nflTest` varyantı bayrak + `SessionRecorder` satırı (`18_sihirbaz_3.png` yenilendi) | `LocationPermissionFlowUiTest` (`2/2`) GEÇTİ; `nflTest` saha farkı: CİHAZ TESTİ BEKLİYOR |
| **G6** Yükleme Öz-Teşhisi | `UploadDiagnostics.kt` (`UploadFailureReason`, `UploadErrorClassifier`, `ReconnectUploadLatencyTracker` `≤15 sn`, `UploadDiagnosticsCoordinator`), `HttpUploadApi.kt` HTTP/süre özeti, Ayarlar `"Sunucu Testi"` + `"Şimdi yükle"`, `SERVER_HEALTH_CHECK`/`UPLOAD_ATTEMPT`/`UPLOAD_RESULT` olayları + outbox yaş/sayısı | `UploadSelfDiagnosticsTest` (`1/1`) GEÇTİ; gerçek LAN/Wi-Fi testi: CİHAZ TESTİ BEKLİYOR |
| **G7** `SESSION_GUIDE.md` & `baslat_yerel.ps1` | `docs/SESSION_GUIDE.md` içine **BEŞİNCİ SEANS** (zorunlu `ignoringBatteryOpt=true` & `"Pil ayari intent: acildi"` önkoşulu, `M1..M5`, `X1–X3`, `M4/M5` GATT, `baslat_yerel.ps1` + Firewall, `nflTest`, 10 dk ekran kapalı, 0,5..32 m tablosu); `tools/session/baslat_yerel.ps1` port `8080` PID + salt-okunur Firewall kural denetimi (`New-NetFirewallRule` komutu önerir) | PS AST (`0` hata); saha koşumu: CİHAZ TESTİ BEKLİYOR |
| **G8** 8/8 Mutasyon & Kapanış | Tüm faz mutasyonları (`F13_M1..F13_M8`) bire-bir yakalandı; tam temiz derleme/test/lint/16 KB/taramalar/`FINAL_REPORT_20`/`DEVLOG` | Tamamlandı |

---

## 3. Seans 4 Gözlemlerinin Kaynak Koda Karşı Doğrulaması

| Gözlem | Doğrulama | Kod Kanıtı |
| :--- | :--- | :--- |
| Xiaomi yayıncıda `2,02 sn` katları (`med=8092 ms`) & `GATT 0/2` (`6 sn` timeout) vs Realme `4,0 pkt/sn` (`150 ms`) & `GATT 1/1` | **Kısmen doğrulandı (kök neden CİHAZ TESTİ BEKLİYOR)** | Alıcı tarafı (`ForegroundScanCoordinator`) aynı parametrelerle Xiaomi alıcıyken `150 ms` yakalıyor; sorunun Legacy TX / AdvertisingSet / kendi tarama duty 80 etkileşimi ayrımı için **G1 (`M1..M5`) + G2 (`P0/P1`) + G3** eklendi |
| İki eşzamanlı BLE reklam seti önerisi reddi | **Doğru** | Android her sette ayrı RPA ürettiği için GATT hedefini `kisa_id` ile bağlamak bozulur; `DelegatingBleAdvertiser` aktif stratejiyi durdurmadan yenisini açmaz (tek set garantisi) |
| `RawRadioMetricsTracker` `liste` sayacı süreç açılışında `0` ile eziliyor | **Doğru** | `RawRadioMetrics.onListedCount()` önce doğrudan `listedCount = count` ataması yapıyordu (`G4a` ile monotonik maks yapıldı) |
| `FollowSignalController` `MEASURING→NO_SIGNAL` geçişinde `timeoutCount=0` kalıyor | **Doğru** | İlk timeout dalında `timeoutCount++` çağrısı eksikti (`G4b` ile eklendi) |
| `OnboardingFlowTracker` adımları her süreç açılışında yeniden loglanıyor | **Doğru** | Yalnızca bellekte `EnumSet` tutuluyordu (`G4c` ile kalıcı dosya + `reset()` eklendi) |
| Önceki sürecin kapanma nedeni `APP_PROCESS_START` içinde belirsiz | **Doğru** | Süreç durumu diske yazılmıyordu (`G4d` `ProcessDeathHintStore` ile son ekran/önplan/FGS durumu kaydediliyor) |
| Samsung `ACCESS_FINE_LOCATION` eksikliği akışı + `nflTest` karşılaştırması | **Doğru** | İzinler ayrı satır değildi ve konum açıklaması eksikti (`G5` ile UI ve `nflTest` raporu eklendi; cihaz ölçümü bekleniyor) |
| Tüm cihazlarda `ignoringBatteryOpt=false` (`Pil ayari intent: basilmadi`) | **Doğru** | 5. seansta zorunlu geçerlilik önkoşulu (`Pil ayari intent: acildi` + `ignoringBatteryOpt=true`) yapıldı |
| Yükleme/ağ dönüşü öz-teşhisi eksik | **Doğru** | Sınıflı hata nedeni, outbox en eski yaş ve `>15 sn` gecikme izleyici yoktu (`G6` ile eklendi) |

---

## 4. Derleme, Test, Lint, 16 KB ve Tarama Sonuçları

| Modül / Kontrol | Önceki (Faz 12.1 — `FINAL_REPORT_19`) | Faz 13 Sonu | Sonuç / Not |
| :--- | :---: | :---: | :--- |
| `:protocol` | 37 | **37** | `37/37` geçti (`git diff android/protocol` boş) |
| `:core` | 29 | **29** | `29/29` geçti |
| `:sim` | 10 | **10** | `10/10` geçti |
| `:server` | 38 | **40** | `39/40` geçti (`PostgresPostGisIntegrationTest.classMethod`: Docker daemon kapalı) |
| `:app` | 213 | **235** | `235/235` geçti (`+12` Faz 13 testi + önceki ara düzeltmeler `+10`) |
| `/panel` (Vitest + Vite) | 8 | **8** | `npm run build` PASS, `8/8` Vitest PASS |
| **TOPLAM (`TEST_INVENTORY.md`)** | **335** | **359** | `JVM=351, Total=359` (`358` geçen / `1` Docker kapalı) |
| `:app:lintStandardDebug` | 0 hata | **0 hata** | PASS |
| `assembleStandardDebug` / `NflTestDebug` / `StandardRelease` | PASS | **PASS** | Üç APK da derlendi (R8 açık) |
| `verifyNoTestCryptoInRelease` / `verifyNoCleartextInRelease` | PASS | **PASS** | PASS |
| `tools/check_16kb.ps1` (Debug & Release APK) | 16 KB UYUMLU | **16 KB UYUMLU** | `zipalign -P 16 -c 4` exit=0; 64-bit `.so` `p_align=16384` |
| Yasaklı İfade Taraması (`src/main`, `release`, `panel`, `server`) | 0 ihlal | **0 ihlal** | `AfetMesh=0`, `Kürtçe/Kurdish=0`, `ACTION_CALL=0`, `CALL_PHONE=2` (yalnız KDoc yasağı), UI `Son yayın=0`, UI `mesafe/yakın/uzak/metre`: 2 KDoc notu + 1 mevcut GPS doğruluk satırı (`yaklaşık $it m`) |
| `tools/**/*.ps1` AST Parser | 0 hata | **0 hata** | `PS_AST_ERRORS=0` |

---

## 5. Mutasyon Testi Sonuçları (8/8 Bire-Bir Yakalandı & Geri Alındı)

| ID | Dosya & Mutasyon | Yakalayan Tekil Test | İlk 3 Assertion Satırı (Birebir) |
| :--- | :--- | :--- | :--- |
| `F13_M1` | `AdvertiseExperimentRunner.kt` — `finishLocked()` içinde `resumeOwnScan()` kaldır | `AdvertiseExperimentRunnerTest#g1_runsM1ThroughM5PausesAndResumesScanOnM4M5AndLogsToSessionRecorder` | `assertTrue("Riza varken ve SOS kapaliyken deney baslatilabilmelidir", runner.startSequentialAll())`<br>`assertEquals("Ilk mod M1 olmalidir", AdvExperimentMode.M1, runner.state.activeMode)`<br>`assertFalse("M1 sirasinda kendi tarama durdurulmamalidir", scanPaused)` |
| `F13_M2` | `ForegroundScanCoordinator.kt` — `ensureDesiredScanning()` içinde `val p1Active = false` | `SosActiveScanPolicyTest#g2_defaultIsP0AndP1ThrottlesForegroundToLowPowerAndStopsOnBackground` | `assertEquals("Varsayilan politika P0_KEEP_LOW_LATENCY kalmalidir", SosActiveScanPolicy.P0_KEEP_LOW_LATENCY, coord.sosActiveScanPolicy)`<br>`assertEquals("Baslangicta FOREGROUND_REALTIME kullanilmalidir", ScanProfile.FOREGROUND_REALTIME, startedParams.last().profile)`<br>`assertEquals("P0 politikasinda SOS baslayinca tarama durmamalidir", 0, stopCalls)` |
| `F13_M3` | `AdvertiserStrategy.kt` — `onAdvertisingSetStopped()` içinde `isStoppedByCallback = false` | `AdvertiserStrategyTest#g3_advertisingSetCallbackTrackerCapturesAll6CallbacksAndFailures` | `assertTrue("Basarili started callback aktiflik isaretlemelidir", tracker.isActive)`<br>`assertEquals("Gerceklesen txPower callback degeri kaydedilmelidir", 4, tracker.grantedTxPowerDbm)`<br>`assertEquals("Hata kodu 0 iken failureCode null kalmalidir", null, tracker.lastFailureCode)` |
| `F13_M4` | `RawRadioMetrics.kt` — `onListedCount()` monotonik maks korumasını kaldır (`listedCount = count.coerceAtLeast(0)`) | `Session4GlitchFixesTest#g4a_listedCountNeverDecreasesAndPersistsAcrossRestart` | `assertEquals("Surec yeniden baslayinca onListedCount(0) onceki liste sayacini ezmemelidir", 2, tracker2.snapshot().listedCount)`<br>`assertEquals("Daha buyuk liste sayisi guncellenmelidir", 3, tracker2.snapshot().listedCount)` |
| `F13_M5` | `FollowSignalController.kt` — `tick()` `MEASURING→NO_SIGNAL` dalında `timeoutCount++` kaldır | `Session4GlitchFixesTest#g4b_followControllerIncrementsTimeoutCountOnInitialMeasuringTimeout` | `assertEquals("Ilk acilista MEASURING durumunda olmalidir", FollowIndicatorState.MEASURING, ctrl.uiState.indicator)`<br>`assertEquals("Zaman asimi sonrasi NO_SIGNAL olmalidir", FollowIndicatorState.NO_SIGNAL, ticked.indicator)`<br>`assertEquals("MEASURING -> NO_SIGNAL ilk gecisinde timeoutCount artmalidir", 1, ticked.timeoutCount)` |
| `F13_M6` | `ScanOrchestrator.kt` — `OnboardingFlowTracker.loadFromDisk()` başına erken `return` koy | `Session4GlitchFixesTest#g4c_onboardingFlowTrackerPersistsAcrossProcessesAndSupportsReset` | `assertEquals("Surec yenilenince CONSENT_ACCEPTED ve PERMISSIONS_GRANTED tekrar yazilmamalidir", 2, recorder.readRawLines().size)`<br>`assertEquals("Sifirlama sonrasi CONSENT_ACCEPTED yeniden yazilabilmelidir", 3, recorder.readRawLines().size)` |
| `F13_M7` | `VictimSosController.kt` — `WarningBannerSelector.select()` içinde `ACCESS_FINE_LOCATION` özel mesajını ez | `LocationPermissionFlowUiTest#g5_warningBannerBlocksScanWhenLocationPermMissingAndNearbyShowsReason` | `assertNotNull("Konum izni eksikken engelleyici bant gosterilmelidir", banner)`<br>`assertEquals("Bant turu MISSING_PERMISSIONS olmalidir", PriorityBannerKind.MISSING_PERMISSIONS, banner?.kind)`<br>`assertTrue("Konum izni eksikken engelleyici olmali", banner?.isBlocking == true)` |
| `F13_M8` | `UploadDiagnostics.kt` — `recordUploadResult()` içindeki `sessionRecorder?.record` çağrısını devre dışı bırak | `UploadSelfDiagnosticsTest#g6_classifiesAllFailureReasonsAndRecordsUploadEventsAndOutboxAgeAndLatency` | `assertEquals("URL bos iken URL_NOT_CONFIGURED donmelidir", UploadFailureReason.URL_NOT_CONFIGURED, UploadErrorClassifier.fromException(IllegalArgumentException("empty"), urlBlank = true))`<br>`assertEquals("UnknownHost DNS_OR_CONNECT_REFUSED olmalidir", UploadFailureReason.DNS_OR_CONNECT_REFUSED, UploadErrorClassifier.fromException(UnknownHostException("host"), urlBlank = false))`<br>`assertEquals("ConnectException DNS_OR_CONNECT_REFUSED olmalidir", UploadFailureReason.DNS_OR_CONNECT_REFUSED, UploadErrorClassifier.fromException(ConnectException("refused"), urlBlank = false))` |

---

## 6. Kendi Bulduğum Hatalar & Güvenmediğim 5 Nokta

- **Kendi bulduğum ve düzelttiğim hatalar:**
  1. `AdvertiseExperimentRunner.kt`: İlk sürümde deney payload'ı için sabit `ByteArray(32) { (0x40 + it).toByte() }` ve sabit örnek koordinat yazılmıştı; `:app:verifyNoTestCryptoInRelease` tarafından yakalandı → `SecureRandom` + `GeoPoint(0.0, 0.0)` ile değiştirildi ve tüm release kontrolleri geçti.
  2. `VictimSosController.kt`: `WarningBannerSelector` içindeki alt bant etiketi `"Yakın çağrılar"` → `"Çevredeki çağrılar"` olarak temizlendi.
  3. `docs/screens/android/18_sihirbaz_3.png`: G5 izin satırları sonrası `AndroidScreenshotsTest` tarafından otomatik güncellendi.
- **Güvenmediğim 5 nokta (5. Seans odak listesi):**
  1. Xiaomi (`2303CRA44A`, Android 13) yongasında `AdvertisingSet` (`M2`/`M3`) ve kendi taramayı durdurmanın (`M4`/`M5`) `2,02 sn` aralığını gerçekten `~100–250 ms` düzeyine indirip indirmediği.
  2. `AndroidAdvertisingSetStrategy` (`API 26+`) içinde Samsung (`A16`) ve Realme (`A15`) OEM BLE yığınlarının `startAdvertisingSet` parametrelerini (`LEGACY_1M_ONLY`, `INTERVAL_LOW`) reddedip reddetmediği.
  3. Samsung (`SM-S731B`) üzerinde `nflTest` varyantının (`neverForLocation`) `ACCESS_FINE_LOCATION` yokken `BLE` taraması başlatıp başlatmadığı.
  4. `baslat_yerel.ps1` + Windows Güvenlik Duvarı + aynı Wi-Fi/hotspot senaryosunda telefon → PC `8080` bağlantısının ağ dönüşü sonrası `≤15 sn` hedefini tutturup tutturmadığı.
  5. İki telefon arasındaki `ProcessDeathHintStore` davranışının MIUI arka plan öldürmelerinde Android `onTrimMemory` / `STOPPED` sırasıyla ne kadar isabetli ipucu ürettiği.
