# CanBağı — Faz 14.1 Kapanış Raporu (`FINAL_REPORT_22`)

> Tarih: 2026-12-12 · Kapsam: **Faz 14.1 (G1–G3)** · Commitler: `6cf7db7`, `dcaccea`, kapanış commit'i

## 1. Görev Sonuçları (`G1–G3`)

| Görev | Durum | Özet / Kanıt |
|---|---|---|
| **G1** Debug/Test Yayın Gücü Seçicisi | **DERLENDİ+TEST GEÇTİ** (`CİHAZ TESTİ BEKLİYOR`: gerçek TX donanım menzili) | `AdvertiserStrategy.kt` (`AdvertiseTxPowerLevel`, `TxPowerOverridePolicy`), `CarrierBeaconController.kt`, `AndroidBleTransports.kt` (`buildLegacyAdvertiseSettings` / `buildCarrierAdvertiseSettings` + `AndroidAdvertisingSetStrategy`), `NearbyAndFollowScreens.kt` (`TxPowerSettingsSection`), `MainActivity.kt` ve `SessionRecorder.kt` (`Yayin gucu (tx_power): sos=..., tasiyici=...`); release derlemesinde seçici gizli ve `HIGH` / `MEDIUM` varsayılanı zorunlu (`TxPowerOverrideTest`: **4/4** PASS). |
| **G2** `SESSION_GUIDE.md` 6. Seans Düzeltmesi | **KODLANDI-DOĞRULANMADI** (insanlı 3-cihaz saha seansı) | `≥20 m` kuralı kaldırıldı; yerine A = `Çok düşük` + `≥1 duvar`, B `1–2 m` yanında / C `B`'nin `1–2 m` yanına yaklaşırken, zorunlu **2 dk / C raporunda A `kisa_id` = 0 ham paket** ön doğrulaması, `≤15 sn` aktarım kronometresi, **Realme üstüne / Xiaomi+Samsung temiz kur** Room `v1→v2` geçişi ve Çevremde sekmesi açık tutulmadan arka plan kontrolü eklendi. |
| **G3** Kapanış & Doğrulamalar | **DERLENDİ+TEST GEÇTİ** (Docker `:server` **ORTAM**) | Tam temiz derleme (`158` görev), lint (`0` hata), release kontrolleri, 16 KB `UYUMLU`, PS AST (`0`), UI kelime taraması (`0`), protokol değişmezliği ve `2/2` mutasyon doğrulandı. |

## 2. Test Sayıları ve Doğrulamalar

- **Önceki baz (`FINAL_REPORT_21`):** `370 JVM + 8 Panel = 378 PASS`
- **Faz 14.1 (`python tools\test_inventory.py`):** **`374 JVM + 8 Panel = 382 PASS` (`+4` yeni test, `0` başarısız, `0` atlanan)**
  - `:protocol:test`: **37/37** (8 sınıf)
  - `:core:test`: **29/29** (9 sınıf)
  - `:sim:test`: **10/10** (2 sınıf)
  - `:app:testStandardDebugUnitTest`: **258/258** (77 sınıf)
  - `:server:test`: **Docker durumu = `KAPALI`** (`PostgresPostGisIntegrationTest` **ORTAM**; non-Docker 8 sınıf **40/40** PASS)
  - `/panel` (`npm run build` + `npm test`): **8/8** Vitest PASS
- **Derleme, Güvenlik ve Tarama:**
  - `assembleStandardDebug`, `assembleNflTestDebug`, `assembleStandardRelease`, `verifyNoTestCryptoInRelease`, `verifyNoCleartextInRelease`: **GEÇTİ**
  - `lintStandardDebug`: **0 hata**
  - `tools\check_16kb.ps1` (`app-standard-release-unsigned.apk`): **16 KB UYUMLU** (`zipalign -P 16 -c 4 exit=0`, `.so` `p_align=16384`)
  - PowerShell AST (`tools\**\*.ps1`): **0 hata**
  - Yasak UI ifade taraması: `AfetMesh=0`, `Kurdish=0`, `UI_KT_STRING_LITERALS=0` (yalnız eski Faz 9.3 `"Yakındaki..."` 4 dizgi `strings.xml`'de; `ActionCall` 0, `CALL_PHONE` yalnızca KDoc yorumunda `2`)
  - Protokol bayt değişmezliği (`git diff --stat 2854e0a~1..HEAD -- android/protocol`): **Boş (0 değişen dosya)**

## 3. Mutasyon Tablosu (`2/2` — Gerçek JUnit Çıktıları)

| Kod | Mutasyon | Yakalayan Tekil Test | Gerçek Başarısızlık Çıktısı | Kontrol |
|---|---|---|---|---|
| `F141_M1` | `AndroidBleTransports.kt`: `buildLegacyAdvertiseSettings` seçimi yoksayıp sabit `ADVERTISE_TX_POWER_HIGH` döner | `TxPowerOverrideTest#g1_debugTxPowerReflectsInSosAndCarrierAdvertiseSettings` (`TxPowerOverrideTest.kt:104`) | `java.lang.AssertionError: Legacy AdvertiseSettings secilen ULTRA_LOW seviyesini yansitmalidir expected:<0> but was:<3>` | Diğer 3 `TxPowerOverrideTest` + `AdvertiserStrategyTest` (`2/2`) geçti |
| `F141_M2` | `AdvertiserStrategy.kt`: `TxPowerOverridePolicy` release'te de seçici değişimini engellemez | `TxPowerOverrideTest#g1_releaseBuildHidesSelectorAndAlwaysEnforcesDefaults` (`TxPowerOverrideTest.kt:150`) | `java.lang.AssertionError: Release derlemesinde SOS yayin gucu daima varsayilan HIGH kalmalidir expected:<HIGH> but was:<ULTRA_LOW>` | Diğer 3 `TxPowerOverrideTest` + `CarrierBeaconControllerTest` (`2/2`) geçti |

## 4. Kendi Bulduğumuz Hatalar

1. **Önceki mutasyon kalıntılarının tespiti ve temizliği:** G1 sırasında tam tree taramasıyla `SessionRecorder.kt` (`// MUTATION F14_M10` satırı) ve `UploadValidationPipeline.kt` (`// MUTATION F14_M9` imzasız doğrulama kalıntısı) fark edilip geri alındı; ardından `--rerun-tasks` tam koşumla her iki doğrulamanın da canlıda geçtiği kanıtlandı.
2. **Çift `composeRule.setContent` (`TxPowerOverrideTest.kt`):** Release ve debug UI kontrolleri ayrı test metotlarına (`g1_releaseBuildHidesSelectorAndAlwaysEnforcesDefaults` ve `g1_debugSelectorRendersAndDispatchesChanges`) bölünerek Compose test kuralı çakışması giderildi.
3. **`CarrierBeaconTransport` sahte imzası (`FakeBleAirwayRelayTest.kt:164`):** Yeni `txPowerLevel` parametresi anonim `CarrierBeaconTransport` test sarmalayıcısına da eklenerek derleme sağlandı.
