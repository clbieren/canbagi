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
