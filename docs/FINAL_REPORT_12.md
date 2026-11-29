# CanBağı — Faz 9.5 Nihai Raporu (`FINAL_REPORT_12`)

**Tarih:** 2026-11-29 · **Kapsam:** Android/iOS Risk Önlemleri (G1–G9; yeni özellik yok, ilk sürüm yalnızca Android) · **Fiziksel Cihaz:** Bağlı **DEĞİLDİR** (`CİHAZ TESTİ BEKLİYOR`)

---

## 1. Özet Tablo
| Görev | Durum | Özet |
|---|---|---|
| **G1** Yükleme Yolu (`UploadTrigger` + `ProtectionModeService`) | **DERLENDİ+TEST GEÇTİ** · FGS gerçek ağ **CİHAZ BEKLİYOR** | Servis çalışırken doğrudan servis içi yükleme, servis kapalıyken WorkManager yedeği; `inFlight` çift tetikleme engeli, 4 birim testi. |
| **G2** Bluetooth Durum İzleme (`BluetoothStateRecoveryManager` + `AndroidBluetoothStateMonitor`) | **DERLENDİ+TEST GEÇTİ** · Gerçek BT/uçak modu **CİHAZ BEKLİYOR** | `STATE_OFF` uyarısı, `STATE_ON` üstel beklemeli otomatik yeniden başlatma (en fazla 5 deneme), uçak modu entegrasyonu, 4 birim testi. |
| **G3** Zaman Denetimi (`docs/phase0/AUDIT_CLOCKS.md` + `DeepSleepClockResilienceTest`) | **DERLENDİ+TEST GEÇTİ** | `uptimeMillis` kullanımı = `0`; `SosLifecycle` varsayılan saati `nanoTime/1e6` yapıldı; Robolectric `deepSleep` + 3 saatlik derin uyku testi geçti. |
| **G4** Ayar Sağlık Kontrolü (`AndroidDeviceHealthChecker` + `WarningBannerSelector`) | **DERLENDİ+TEST GEÇTİ** · Gerçek OEM API **CİHAZ BEKLİYOR** | 9 ayar denetimi (`ON_RESUME` dahil); öncelik `rıza > Bluetooth > izin > konum > OTA > pil > bildirim`; engelleyici olmayanlar SOS'u engellemez; aktif çağrıda kırmızı uyarı. |
| **G5** OTA/Sistem Değişikliği & Üretici İpuçları (`SystemChangeDetector` + `OemBatteryGuidance`) | **DERLENDİ+TEST GEÇTİ** | `Build.FINGERPRINT` + sürüm değişiminde OTA pil bandı; Xiaomi/Samsung/Huawei/Honor/Oppo/Vivo/OnePlus sihirbaz 4. perde tek cümlelik ek ipuçları. |
| **G6** Tarama & GATT Dayanıklılığı (`ScanRestartGuard`, `BleErrorTracker`, `GattRetryCoordinator`) | **DERLENDİ+TEST GEÇTİ** · Gerçek BLE/GATT **CİHAZ BEKLİYOR** | 30 sn'de 5 başlatma sınırı + üstel bekleme; `ScanFilter+reportDelay` ve `PendingIntent` çift katman (`SightingAggregator` tekilleştirme); GATT 133/8 sonrası `close()` + 300–1000 ms bekleme + maks 3 deneme. |
| **G7** Keystore & Depo Yedek Yolları (`ResilientHmacKeyImporter`, `ResilientLocalStoreOpener`) | **DERLENDİ+TEST GEÇTİ** · Gerçek TEE/SQLCipher **CİHAZ BEKLİYOR** | Keystore HMAC hatasında (1) AES-GCM sarılı dosya, (2) kayıtsız mod; SQLCipher/Room hatasında çökmeden bellek içi yedek + `"Kayıtlar açılamadı"` + SOS yayını devam eder. |
| **G8** 16 KB Sayfa Uyumu (`tools/check_16kb.ps1` + `docs/phase0/AUDIT_16KB.md`) | **DERLENDİ+TEST GEÇTİ** | `zipalign -P 16 -c 4` (`exit=0`) ve APK içindeki 8/8 `.so` (`libsqlcipher.so`, `libandroidx.graphics.path.so`, tüm ABI'ler) `p_align=16384`. |
| **G9** Seans Araçları, `SESSION_GUIDE.md` & Android-Yalnızca Notu | **DERLENDİ+TEST GEÇTİ** | `SessionRecorder.formatDiagnosticsBlock` (G4 sağlık, cihaz/API/güvenlik yaması, hata kodları, BT/FGS sayaçları); `S3b`, `S9`–`S12` + Xiaomi/Samsung/Huawei listesi; README + sihirbaz 1. perde `"Şu an yalnızca Android telefonlarda çalışır."`. |

---

## 2. Modül Modül Test Sayıları (`TEST_INVENTORY.md`, Önceki 237 ile Karşılaştırma)
| Modül | `FINAL_REPORT_11` | `FINAL_REPORT_12` | Fark | Başarısız |
|---|---:|---:|---:|---:|
| `:protocol` | 37 | **37** | 0 | 0 |
| `:core` | 29 | **29** | 0 | 0 |
| `:server` | 42 | **42** | 0 | 0 |
| `:sim` (`tools/sim`) | 10 | **10** | 0 | 0 |
| `:app` | 111 | **133** | **+22** | 0 |
| `/panel` (Vitest) | 8 | **8** | 0 | 0 |
| **Toplam** | **237** | **259** | **+22** | **0** |

**Ek Kapanış Kontrolleri:** Temiz Gradle (`clean` + 84 görev, lint, `verifyNoTestCryptoInRelease`, `verifyNoCleartextInRelease`) **GEÇTİ**; `/panel` build + `8/8` Vitest (`axe=0`) **GEÇTİ**; yasak ifade taraması (`AfetMesh`, `Kürtçe/Kurdish`, `ACTION_CALL`, `CALL_PHONE`) **0 gerçek kullanım**; UI sabit renk/boyut token taraması **0**; PowerShell Parser (`tools/session/*.ps1` + `tools/check_16kb.ps1`) **0 hata**; `tools/check_16kb.ps1` **16 KB UYUMLU**.

---

## 3. Faz 9.5 Mutasyon Tablosu (8/8 YAKALANDI)
| ID | Mutasyon | Durum | Yakalayan Gerçek Test | Assertion (İlk 3 Satır) |
|---|---|---|---|---|
| `F95_M1` | Servis çalışırken WorkManager'a yönlendir | **YAKALANDI** | `UploadTriggerTest.whenServiceRunning_triggersDirectUploadAndNotWorkManager` | `java.lang.AssertionError: Koruma Modu servisi çalışırken doğrudan servis içi yükleme kullanılmalı expected:<DIRECT_IN_SERVICE> but was:<WORKMANAGER_FALLBACK>` |
| `F95_M2` | Bluetooth açılınca yeniden başlatma | **YAKALANDI** | `BluetoothStateRecoveryTest.btOffThenOn_whileProtectionActive_showsWarningThenAutoRestartsAdvAndScan` | `java.lang.AssertionError: Koruma Modu aktifken Bluetooth açılınca yayın kendiliğinden yeniden başlamalı expected:<1> but was:<0>` |
| `F95_M3` | Süre hesabında `uptimeMillis` kullan | **YAKALANDI** | `DeepSleepClockResilienceTest.systemClockImplMonotonicMsAdvancesDuringDeepSleepUnlikeUptimeMillis` | `java.lang.AssertionError: SystemClockImpl.monotonicMs() derin uykuda 60 sn ilerlemeli (elapsedRealtime kullanmalı, uptimeMillis DEĞİL; fark=0ms)` |
| `F95_M4` | Pil ayarı uyarısı SOS'u engellesin | **YAKALANDI** | `DeviceHealthAndOtaTest.g4_batteryOptimizationOrNotificationWarningDoesNotBlockSosTrigger` | `java.lang.AssertionError: Pil ayarı uyarısı SOS'u ENGELLEMEMELİ (isBlocking=false)` |
| `F95_M5` | OTA algısını kaldır | **YAKALANDI** | `DeviceHealthAndOtaTest.g5_systemChangeDetectorTriggersOnFingerprintOrVersionChangeOnly` | `java.lang.AssertionError: Build.FINGERPRINT değiştiğinde OTA algılanmalı` |
| `F95_M6` | Tarama yeniden başlatma sınırını kaldır | **YAKALANDI** | `ScanAndGattResilienceTest.g6a_scanRestartGuardEnforcesMax5StartsPer30SecondsAndExponentialBackoff` | `java.lang.AssertionError: 30 sn içinde 6. tarama başlatması engellenmeli (sonuç=com.canbagi.app.domain.ScanStartDecision$Allowed@...)` |
| `F95_M7` | 133 sonrası `close()` atla | **YAKALANDI** | `ScanAndGattResilienceTest.g6d_gatt133AndStatus8CallCloseBeforeRetryWithin300To1000msAndCapAt3Attempts` | `java.lang.AssertionError: Her 133/status 8 hatası sonrası yeniden denemeden ÖNCE close() çağrılmalı expected:<[connect#1, close, wait:300, ...]> but was:<[connect#1, wait:300, ...]>` |
| `F95_M8` | Keystore hatasında çök | **YAKALANDI** | `KeystoreAndStoreFallbacksTest.g7_keystoreDirectFailureFallsBackToAesGcmWrappedThenUnregisteredWithoutCrashing` | `java.lang.IllegalStateException: Keystore unavailable` |

---

## 4. Kendi Bulduğumuz Hatalar
1. `SosLifecycle.kt:50` varsayılan `monotonicMsProvider` lambdası saf JVM'de `{ System.currentTimeMillis() }` kullanıyordu; monoton `{ System.nanoTime() / 1_000_000L }` olarak düzeltildi.
2. `AndroidGattClientTransport` önceki sürümde hata 133/status 8 sonrası yeniden deneme yapmıyordu; `GattRetryCoordinator` (`close()` + 300–1000 ms bekleme + maks 3 deneme) eklendi.
3. Windows ortamında Gradle `lint-cache` kilidi `:app:clean` sırasında dosya silmeyi engelledi; `gradlew --stop` sonrası temiz derleme 84/84 görevle geçti.

---

## 5. Güvenmediğimiz 5 Nokta (`CİHAZ TESTİ BEKLİYOR`)
1. Android 16 (API 36) gerçek cihazda FGS içi doğrudan yüklemenin (`UploadTrigger`) WorkManager kotasına takılmadan çalışma davranışı henüz fiziksel telefonda ölçülmedi.
2. `AndroidBleScanner.startPendingIntentLayer` ikinci katman taramasının Xiaomi/Samsung/Huawei ekran kapalı Doze modunda teslim gecikmesi gerçek cihazda sınanmadı.
3. `BluetoothAdapter.ACTION_STATE_CHANGED` + uçak modu geçişlerinde OEM Bluetooth yığınlarının `STATE_ON` anında hemen `startAdvertising` kabul edip etmeyeceği (ilk denemede hata 2/4 gelip gelmeyeceği) gerçek donanımda doğrulanmalıdır.
4. `UsageStatsManager.getAppStandbyBucket()` ve `ActivityManager.isBackgroundRestricted` değerlerinin farklı üreticilerde (MIUI/HyperOS, One UI, EMUI) raporladığı gerçek değerler cihaz testinde görülmelidir.
5. Gerçek TEE/Keystore HMAC içe aktarım hatasında AES-GCM sarılı dosya yedeği ve `libsqlcipher.so` 16 KB sayfalı gerçek ARM64 cihazda yükleme testi henüz fiziksel donanımda çalıştırılmadı.
