# CanBağı — Faz 9 Nihai Raporu (`FINAL_REPORT_8`)

**Tarih:** 2026-11-28 · **Kapsam:** Telefon Seansı Hazırlığı (cihazsız son blok — kapsam dondurulmuş)  
**Fiziksel Cihaz Durumu:** Fiziksel Android telefon bağlı **DEĞİLDİR**; gerçek radyo/BLE/pil/OEM davranışları **`CİHAZ TESTİ BEKLİYOR`** durumundadır.

---

## 1. Gerçek Yol Kablolama Tablosu (Önce → Sonra)
| Zincir Halkası | Önce (Faz 8) | Sonra (Faz 9) | Durum |
|---|---|---|---|
| `MainActivity` → `LocalStore` | Anonim `InMemoryMessageStore` | `AppLocalStoreProvider` → `RoomSqlCipherLocalStore` (`CanBagiDatabase.openEncrypted`) | JVM'de doğrulandı · SQLCipher cihazda `CİHAZ TESTİ BEKLİYOR` |
| `MainActivity` → `ProtectionModeService` | Süreç ölümü takibi yok | `ProtectionDesiredStore` + `ProtectionWatchdog` ("Koruma Modu durdu" + 1 dokunuş yeniden başlatma; `BOOT_COMPLETED` YOK) | JVM'de doğrulandı · OS kill `CİHAZ TESTİ BEKLİYOR` |
| `AndroidBleScanner` → `SightingAggregator` → `LocalStore` | Bağlı değildi | `AndroidBleScanner` + `AndroidGattClientTransport` + `VolunteerCapturePipeline` (son-5 RSSI debounce + GATT + ADR-014 çözümsüz kayıt) | JVM'de doğrulandı · Gerçek BLE `CİHAZ TESTİ BEKLİYOR` |
| `OutboxSyncWorker` | Sahte Faz 2 logu | Gerçek `RoomSqlCipherLocalStore` + `HttpUploadApi` + `VerifiedOutboxSyncer` | JVM'de doğrulandı · WorkManager cihazda `CİHAZ TESTİ BEKLİYOR` |
| `FakeInMemoryUploadApi` (`src/main`) | Üretim kaynak setindeydi | Kaldırıldı (sahteler yalnızca `src/test` içinde) | Doğrulandı |
| İzin Matrisi (`BlePermissions`) | Sabit `SDK_INT` | API `26, 29, 30, 31, 33, 34, 35` matrisi + manifest denetimi (`CALL_PHONE`/`BOOT_COMPLETED`/`neverForLocation` YOK) | `PermissionMatrixTest` ile doğrulandı |

---

## 2. İlk Kurulum Sihirbazı ve KVKK Taslak Rıza Kapısı (Bölüm B)
- 7 adımlı Türkçe sihirbaz (`OnboardingWizardScreen.kt`, metinler `strings.xml`): (1) Nedir/Ne değildir, (2) **`TASLAK: hukuki görüş bekliyor`** KVKK aydınlatma ve açık rıza (ad/telefon/TC yok, ADR-016 yer tutucu, sürüm+zaman damgası yerel kayıt, geri çekme), (3) izin gerekçeleri + ret sonucu + Ayarlar yönlendirmesi, (4) `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` + `Build.MANUFACTURER` OEM rehberi (Xiaomi/Huawei/Samsung/Oppo), (5) rol bilgisi, (6) cihaz kayıt durumu, (7) 2 telefon test rehberi. Ayarlardan yeniden açılabilir.
- **Rıza kapısı:** Açık rıza olmadan SOS BLE yayını ve sunucu yüklemesi engellenir; **yalnızca 112 (`ACTION_DIAL`) düğmesi çalışır**. Rıza geri çekildiğinde aktif SOS ve Koruma Modu derhal durdurulur (`OnboardingAndConsentComposeTest`).

---

## 3. Seans Kaydedici, Tek Log Etiketi ve Paylaşım (Bölüm C)
- **Tek log etiketi:** `SpikeConfig.LOG_TAG = "CANBAGI"` (`CANBAGI_SPIKE` sıfır eşleşme).
- **`SessionRecorder`:** Yalnızca debug/test derlemelerinde etkin; tek satır JSONL, **5 MB halka tampon**, `kisa_id` 6 karaktere kısaltılır, **koordinat anahtarları ve ondalık enlem/boylamlar engellenir/maskelenir**.
- **Seans Raporu (`adb` gerekmez):** Donanım/BLE özeti + canlı seans istatistikleri (yayın süresi, yakalama, en uzun sessizlik, ort. RSSI, GATT başarı % ve hata 133, yükleme, süreç başlatma, güç kademeleri) + `FileProvider` ile tek `.txt` (özet üstte, olaylar altta) Android Share Sheet paylaşımı.

---

## 4. Seans Betikleri ve Tek Sayfalık Rehber (Bölüm D)
- `tools/session/{kontrol,kur,baslat,log,temizle}.ps1`: Yönetici izni gerektirmez; `baslat.ps1` admin kimlik bilgilerini kullanıcıdan ister; `log.ps1` yalnızca `CANBAGI` etiketini `| Out-File -Encoding utf8` ile `docs/phase0/logs/` altına yazar (`>` kullanılmaz).
- Tüm 5 betik PowerShell Parser (`parseErrors=0`) ve `-WhatIf` kuru koşusu ile doğrulandı.
- `docs/SESSION_GUIDE.md`: 1 sayfalık kurulum, S1–S8 senaryoları, geri gönderilecekler listesi ve Seans Raporu → `docs/phase0/device_matrix.csv` sütun eşlemesi.

---

## 5. 6 Tek Sorumluluklu Mutasyon Sonuçları (Bölüm E)
| ID | Mutasyon | Durum | Yakalayan Tek Test | Assertion (İlk Satırlar) |
|---|---|---|---|---|
| `F9_M1` | Rıza kontrolünü kaldır (`VictimSosController`) | **YAKALANDI** | `OnboardingAndConsentComposeTest.withoutConsent_sosBroadcastIsBlocked_but112ButtonWorks` | `java.lang.AssertionError: Rıza olmadan BLE yayını başlamamalı` |
| `F9_M2` | API 31+ izin matrisinde eski izin kullan (`BlePermissions`) | **YAKALANDI** | `PermissionMatrixTest.api31_33_34_35_useModernBluetoothPermissionsAndNoLegacyRuntime` | `java.lang.AssertionError: API 31 BLUETOOTH_SCAN istemeli` |
| `F9_M3` | `SessionRecorder`'da koordinat logla | **YAKALANDI** | `SessionRecorderTest.c4_formatIsSingleLineJsonlAndZeroCoordinatesEnforced` | `java.lang.AssertionError: lat anahtarı yazılmamalı` |
| `F9_M4` | 5 MB halka tampon sınırını kaldır (`SessionRecorder`) | **YAKALANDI** | `SessionRecorderTest.c4_ringBufferEnforces5MbDefaultAndSmallCap` | `java.lang.AssertionError: Dosya boyutu sınırı aşmamalı (4422 <= 1024)` |
| `F9_M5` | Strateji seçimini her zaman Extended yap (`AdvertisingStrategySelector`) | **YAKALANDI** | `RealPathScenariosTest.a2c_strategySelectionFallsBackToLegacyOnOlderHardware` | `java.lang.AssertionError: expected:<LEGACY_1M_ONLY> but was:<LEGACY_PLUS_EXTENDED_1M>` |
| `F9_M6` | Koruma Modu durdu uyarısını kaldır (`ProtectionWatchdog`) | **YAKALANDI** | `RealPathScenariosTest.a2f_protectionWatchdogWarnsWhenDesiredButServiceStopped` | `java.lang.AssertionError` |

---

## 6. Derleme, Test ve Yasaklı İfade Doğrulaması
- **Gradle tam paket:** `:protocol:test`, `:core:test`, `:server:test`, `:sim:test`, `:app:verifyNoTestCryptoInRelease`, `:app:verifyNoCleartextInRelease`, `:app:testStandardDebugUnitTest`, `:app:assembleStandardDebug`, `:app:lintStandardDebug` — **BUILD SUCCESSFUL (0 hata)**.
- **Panel (`/panel`):** `npm run build` (`tsc --noEmit && vite build`) + `npm test` (8/8 Vitest, `axe=0`) — **GEÇTİ**.
- **Yasaklı ifade / manifest taraması:** `AfetMesh`, `Kürtçe`/`Kurdish`, `ACTION_CALL`, `CANBAGI_SPIKE` = **0 eşleşme**; `CALL_PHONE` = **False**; `BOOT_COMPLETED` = **False**; `standard` manifest `neverForLocation` = **False**.

---

## 7. Cihaz Testi Bekleyen Maddeler ve Commit Geçmişi
- **CİHAZ TESTİ BEKLİYOR:** Gerçek 2 telefon BLE S1–S8 (yayın/tarama/GATT/133/ekran kilitli 10 dk/duvar arkası/yeniden başlatma), SQLCipher donanım Keystore, OEM (Xiaomi/Samsung/Huawei/Oppo) arka plan davranışı, `FileProvider` Share Sheet ile `.txt` paylaşımı ve `adb` betiklerinin gerçek cihazda koşumu.
- **Commitler:** `f42caa2` (Bölüm A), `dba0883` (Bölüm B), `f776556` (Bölüm C), `1341ac3` (Bölüm D), ve bu rapor commit'i (Bölüm E).

---

## 8. Faz 9.1 Eklemeleri (Görev 1–10)

### 8.1 Tam Test Sayıları (Modül Modül) ve `FINAL_REPORT_7` Karşılaştırması
| Modül | `FINAL_REPORT_7` | `FINAL_REPORT_8` (Faz 9 + 9.1) | Fark | Durum |
|---|---:|---:|---:|---|
| `:protocol:test` | 27 *(raporlanan)* | **37** *(XML doğrulamalı)* | +10 | GEÇTİ (0 hata) |
| `:core:test` | 29 | **29** | 0 | GEÇTİ (0 hata) |
| `:server:test` | 42 | **42** | 0 | GEÇTİ (0 hata) |
| `:sim:test` (`tools/sim`) | 10 | **10** | 0 | GEÇTİ (0 hata) |
| `:app:testStandardDebugUnitTest` | 30 | **73** | **+43** | GEÇTİ (0 hata) |
| `/panel` Vitest (`axe=0`) | 8 | **8** | 0 | GEÇTİ (0 hata) |
| **Toplam** | **146** | **199** | **+53** | **TÜMÜ GEÇTİ** |

### 8.2 Görev 4–5–7–8'de Bulunan Hatalar ve Düzeltmeler
| Görev | Bulunan Açık Hata | Yapılan Düzeltme | Kanıt / Test |
|---|---|---|---|
| **G4 (Konum)** | Konum alınamadığında SOS yayınlanıyor ama kullanıcıya `"Konum alınamadı"` uyarısı gösterilmiyordu. | `VictimSosUiState.locationStatusNote` eklendi; `VictimSosSection`'da kırmızı uyarı gösterilir. | `SosLocationAuditTest.g4_sosBroadcastsWithoutLocationAndWarnsUser` |
| **G4 (Konum)** | `LocationSnapshot.fixAgeSeconds` yok sayılıp saatlerce eski konum taze gibi işleniyordu. | `STALE_LOCATION_THRESHOLD_SEC = 300` (5 dk) eşiği eklendi; `isLocationStale=true` + `"Eski konum (X dk önce)"`. | `SosLocationAuditTest.g4_staleLocationIsFlaggedAsStaleNotFresh` |
| **G4 (Konum)** | Hatalı sağlayıcıdan `(0.0, 0.0)` Null Island gelmesi engellenmiyordu. | `(0.0, 0.0)` geçersiz sayılıp `null` (konumsuz, `HAS_LOC=0`) işlenir. | `SosLocationAuditTest.g4_zeroZeroNullIslandIsRejectedAsMissingLocation` |
| **G5 (Ekran/Güç)** | `ProtectionModeService` bildiriminde `VISIBILITY_PUBLIC`, `CATEGORY_SERVICE`, `autoCancel=false`, `FOREGROUND_SERVICE_IMMEDIATE` eksikti. | `SosScreenPowerPolicy` eklendi (`keepScreenOn=false`) ve `ProtectionModeService.startForegroundSafe()` güncellendi. | `SosScreenPowerAuditTest` (3/3) |
| **G5 (Ekran/Güç)** | `power_saving_tip` ekranı kapatma önerisini açıkça söylemiyordu. | `strings.xml` güncellendi: *"Ekranı kapatın (yayın arka planda sürer)..."* | `SosScreenPowerAuditTest.g5_powerSavingTipAdvisesTurningScreenOff` |
| **G7 (Erişilebilirlik)** | Koyu temada sabit açık renkli kartlar üzerine beyaz `onSurface` metin binerek WCAG AA kontrastı bozuluyordu. | `CanBagiPalette` eklendi (açık/koyu tema tüm çiftler `≥ 4.5:1`) ve `MainActivity` koyu temaya duyarlı yapıldı. | `AccessibilityAndResilienceComposeTest.g7_wcagAaContrastVerifiedForLightAndDarkThemes` |
| **G7 (Kalıcılık)** | Ekran döndürme/süreç yeniden oluşturmada `victimUiState` sıfırlanıyordu. | `SharedPrefsSosUiStateStore` eklendi ve `MainActivity`'ye bağlandı. | `AccessibilityAndResilienceComposeTest.g7_sosStatePersistsAcrossRotationAndProcessRecreation` |
| **G8 (Hata Yolları)** | Hata mesajları dağınık ve teknik jargon/uzunluk sınırından denetimsizdi. | `UserErrorMessages.kt` (9 hata yolu; ≤120 karakter, jargonsuz, eylemli) + `docs/phase0/ERROR_MESSAGES.md` eklendi. | `ErrorPathsAndMessagesTest` (3/3) |

### 8.3 Kendi Bulduğumuz Ek Hatalar (Faz 9.1)
1. `tools/session/kur.ps1` her kurulumda otomatik `adb reverse tcp:8080` açıyordu — S1–S5 internetsiz ölçümü bozma riski taşıyordu; `-Reverse` opt-in yapılarak ve `temizle.ps1`'e `reverse --remove-all` eklenerek düzeltildi (`f7a2387`).
2. `AndroidScreenshotsTest` içinde Compose `captureToImage()` Robolectric'te `PixelCopy` zaman aşımına takıldı; `createAndroidComposeRule` + `decorView.draw(Canvas)` (Skia NATIVE) ile 10/10 `1080×2400` PNG üretildi (`78741fb`).
3. `docs/DEVLOG.md` içinde yinelenen iki `"Faz 4.2"` bölümü tespit edilip tek bölüme indirildi.

### 8.4 Doğrulanmayan Varsayımlar ve Güvenmediğimiz 5 Nokta
- **Doğrulanmayan varsayımlar (tümü `CİHAZ TESTİ BEKLİYOR`):** Gerçek BLE radyo/GATT hata 133 oranı, ekran kapalı 10 dk/1 saat FGS ve pil tüketimi, Xiaomi/Samsung/Huawei OEM arka plan kısıtları, gerçek Android Keystore + SQLCipher yerli kütüphane açılışı, `FileProvider` Share Sheet ile `.txt` paylaşımı.
- **Güvenmediğimiz 5 nokta:**
  1. `PassiveNoOpLocationSource` şu an hep `null` döner — gerçek cihazda son bilinen konumun alınması için `LocationManager` bağlantısı karar bekliyor.
  2. `AndroidBleScanner` ve `AndroidGattClientTransport` gerçek cihazda hiç koşmadı; art arda GATT bağlantılarında OEM'e bağlı `status=133` davranışı bilinmiyor.
  3. `OutboxSyncWorker` WorkManager kısıtları Doze modunda OEM'lere göre gecikebilir.
  4. `SessionRecorder` 5 MB halka tampon kırpması tüm dosyayı belleğe okuyarak keser; 5 MB sınırında düşük RAM'li eski cihazda anlık bellek artışı (~10 MB) cihazda gözlenmelidir.
  5. Android 14+ cihazlarda kullanıcı FGS bildirimini kaydırarak gizleyebilir; hizmet sürse de kullanıcı durum geri bildirimi azalabilir.

### 8.5 Tasarım Kararı Bekleyen Maddeler (`KARAR BEKLİYOR` — Kod Yazılmadı)
| Konu | Belge | Seçenekler | Öneri |
|---|---|---|---|
| Acil durum rızası | `docs/DECISIONS.md` (**ADR-018**) | (A) Mevcut tam rıza kapısı kalsın · (B) Panikte tek dokunuşlu kısa acil rıza + `kvkk-acil-v1` | İlk test seansında **(A)** kalsın; hukuki görüş sonrası pilot öncesi **(B)** eklensin (`HUKUKİ GÖRÜŞ BEKLİYOR`). |
| Gerçek cihaz konum sağlayıcısı | `docs/phase0/AUDIT_SOS_LOCATION.md` | (A) Android `LocationManager.getLastKnownLocation` · (B) Google Play `FusedLocationProviderClient` | GMS bağımlılığı olmaması (Huawei uyumu) için **(A)**. |
| Protokolde `fix_age` | `docs/phase0/AUDIT_SOS_LOCATION.md` | (A) v1.1 dondurulmuş kalsın (yalnızca UI uyarısı) · (B) v1.2 opsiyonel TLV ekle | Demo için **(A)**; ilk saha verisi sonrası **(B)**. |
| SOS aktifken otomatik parlaklık düşürme | `docs/phase0/AUDIT_SOS_SCREEN_POWER.md` | (A) Otomatik %10'a çek · (B) Kullanıcıya bırak + metin önerisi | Güneş altında okunabilirlik için **(B)**. |
| Kilit ekranı özel SOS aktivitesi | `docs/phase0/AUDIT_SOS_SCREEN_POWER.md` | (A) Yalnızca `VISIBILITY_PUBLIC` kalıcı bildirim · (B) `setShowWhenLocked` aktivitesi | Karmaşıklık ve pil için **(A)**. |

### 8.6 Faz 9.1 Yeni Mutasyon Sonuçları (Görev 10 — 5/5 YAKALANDI)
| ID | Mutasyon | Durum | Yakalayan Test | Assertion (İlk Satırlar) |
|---|---|---|---|---|
| `F91_M1` | Konumsuz SOS'u engelle (`VictimSosController`) | **YAKALANDI** | `SosLocationAuditTest.g4_sosBroadcastsWithoutLocationAndWarnsUser` (+ `g4_zeroZeroNullIslandIsRejectedAsMissingLocation`) | `java.lang.AssertionError: Konum olmasa bile SOS BLE yayını başlamalı` |
| `F91_M2` | Eski konumu taze işaretle (`VictimSosController`) | **YAKALANDI** | `SosLocationAuditTest.g4_staleLocationIsFlaggedAsStaleNotFresh` | `java.lang.AssertionError: Eski konum isLocationStale=true olarak işaretlenmeli` |
| `F91_M3` | SOS aktifken ekranı açık tut (`keepScreenOn=true`) | **YAKALANDI** | `SosScreenPowerAuditTest.g5_activeSosDoesNotKeepScreenOn` | `java.lang.AssertionError: SOS aktifken ekran sürekli açık tutulmamalı (pil koruması)` |
| `F91_M4` | Hata mesajı 120 karakteri aşsın (`UserErrorMessages`) | **YAKALANDI** | `ErrorPathsAndMessagesTest.g8_allErrorMessagesAreShortPanicSafeJargonFreeAndActionable` | `java.lang.AssertionError: STORAGE_FULL mesajı 120 karakteri aşmamalı (mevcut=156): ...` |
| `F91_M5` | %200 yazı boyutunda SOS düğmesini kırp (`36dp` sabit) | **YAKALANDI** | `AccessibilityAndResilienceComposeTest.g7_fontScale200Percent_sosButtonAndLabelsDoNotClipOrOverflow` | `java.lang.AssertionError: SOS düğmesi %200 yazı boyutunda en az 68dp yüksekliğinde ve kırpılmamış olmalı (mevcut=36.0.dp)` |

### 8.7 Kapanış Doğrulaması (Görev 10)
- **Gradle (79 görev):** `:protocol:test`, `:core:test`, `:server:test`, `:sim:test`, `:app:verifyNoTestCryptoInRelease`, `:app:verifyNoCleartextInRelease`, `:app:testStandardDebugUnitTest`, `:app:assembleStandardDebug`, `:app:lintStandardDebug` — **BUILD SUCCESSFUL**.
- **Panel:** `npm run build` + `npm test` (`8/8`, `axe=0`) — **GEÇTİ**.
- **Yasaklı ifade / manifest taraması:** `AfetMesh`, `Kürtçe`/`Kurdish`, `ACTION_CALL`, `CANBAGI_SPIKE` = **0**; `CALL_PHONE` = **False**; `BOOT_COMPLETED` = **False**; `standard` `neverForLocation` = **False**.
- **PowerShell Parser:** `baslat.ps1`, `kontrol.ps1`, `kur.ps1`, `log.ps1`, `temizle.ps1` — **tümü `parseErrors=0`**.
- **Ekran Görüntüleri (`docs/screens/android/`):** 10/10 (`a_wizard_consent.png` .. `j_session_report.png`, `1080×2400`, açık tema).
