# CanBağı — Faz 11 Kapanış Raporu (`FINAL_REPORT_17`)

> **Kapsam:** İlk iki telefon seansında (`Realme RMX3710 Android 15` ve `Xiaomi 2303CRA44A Android 13`) tespit edilen 9 sorunun G1–G11 düzeltmeleri ve TDD doğrulamaları. Yeni özellik eklenmemiştir.

## 1. Durum Özeti (4-Durumlu Matris)
| Durum | Kapsam |
|---|---|
| **DERLENDİ + TEST GEÇTİ** | `:protocol` (37/37), `:core` (29/29), `:sim` (10/10), `:app` (183/183 JVM+Robolectric), `/panel` (8/8 Vitest), `:app:assembleStandardDebug`, `:app:assembleStandardRelease` (R8), `:app:lintStandardDebug` (0 hata), `:app:verifyNoTestCryptoInRelease`, `:app:verifyNoCleartextInRelease`, `tools/check_16kb.ps1` (8/8 `.so` 16 KB + `zipalign -P 16`), yasaklı UI metin taraması (0 ihlal), `tools/**/*.ps1` AST Parser (`0` hata), `tools/test_inventory.py` |
| **KODLANDI — DOĞRULANMADI / KISMEN** | `:server:test` 37/38 geçti; `PostgresPostGisIntegrationTest.classMethod` makinede Docker daemon kapalı olduğu için `DockerClientProviderStrategy` hatasıyla başarısız oldu (Faz 11'de `:server` modülüne dokunulmadı; `:app` debug → gerçek `:server:run` Wi-Fi LAN yüklemesi cihaz testi bekler) |
| **CİHAZ TESTİ BEKLİYOR** | Gerçek BLE radyo davranışı: `LOW_LATENCY` sürekli ön plan / ekran kapalı `reportDelay` düşük güç profili geçişi (Realme/Xiaomi), `ScanRestartGuard` sahada 0 ret, ilk 60 sn `100ms` → `BALANCED`/`LOW_POWER` yayın geçişi, yürürken `Ölçülüyor…` → `Isınıyor/Soğuyor` ve yenilenmiş çağrı bandı, GATT ipucu/133 başarısı, gerçek pil % okuması, Android 13/15 sistem çubuğu insetlerinin gerçek cihaz ekranında görünümü, pil muafiyeti ayarı ve LAN `http://<PC-IP>:8080` sunucu yüklemesi (`docs/SESSION_GUIDE.md` S16–S22) |
| **YAPILMADI** | Fiziksel 2. telefon seansı koşumu ve saha logu toplama (cihaz dışı TDD kapsamı dışında bırakıldı) |

---

## 2. G1–G11 Sonuç Tablosu
| Görev | Özet Değişiklik | Test / Doğrulama | Durum |
|---|---|---|---|
| **G1** | `ForegroundScanCoordinator`: tek sürekli ön plan tarama (`LOW_LATENCY`, `ALL_MATCHES`, `MATCH_MODE_AGGRESSIVE`, `reportDelay=0`), sekme/Ara aboneliği taramayı durdurmaz, arka planda düşük güç profili, `ScanRestartGuard` non-silent yeniden deneme + UI durumu + `SCAN_GUARD_RATE_LIMITED` sayacı, `KisaIdIntervalTracker` (`medyan`, `P90`, `maxGap`) | `ForegroundScanCoordinatorTest` (4/4) | **DERLENDİ + TEST GEÇTİ** (sahte tarayıcı) / `CİHAZ TESTİ BEKLİYOR` |
| **G2** | `AdvertiseModePolicy`: ilk 60 sn `LOW_LATENCY` (~100 ms), `<5 dk` & `≥%50` veya şarjda `BALANCED` (~250 ms), sonra `PowerStateMachine` kademesi; başlangıç hipotezi config'te + `ADV_MODE_CHANGE` logu | `AdvertiseModePolicyTest` (3/3) | **DERLENDİ + TEST GEÇTİ** |
| **G3** | `:core SearchEngine` (`MEASURING`, en az 3 örnek & 4 sn pencere); `FollowSignalController` (`max(15s, 3×ortanca, 45s)`, 30 sn sessizlik + yeni `kisa_id` yenilenmiş çağrı bandı — otomatik geçiş YOK, ana thread teslimi) | `:core:test`, `FollowSignalResilienceTest` (5/5), `NearbyAndFollowUiTest` | **DERLENDİ + TEST GEÇTİ** |
| **G4** | `MiniBeaconMetadataExtractor` doğrudan listede kişi sayısı/pil/doğruluk çözer; GATT ipucu = servis UUID VEYA şirket kimliği VEYA `≥3` örnek (`30 sn` / `kisa_id`, maks 1 eşzamanlı); başarısızlıkta ADR-014 çözümsüz kayıt + mini-beacon koruması | `MiniBeaconAndGattPolicyTest` (4/4) | **DERLENDİ + TEST GEÇTİ** |
| **G5** | `NetworkStateTracker` & `AndroidConnectivityMonitor`: `activeNetwork`'e ASLA bakmaz; `NetworkCallback` (`INTERNET` + `VALIDATED` + `!blocked`) kümesi + `1 sn` debounce + `StateFlow<Boolean>` | `NetworkStateTrackerTest` (2/2) | **DERLENDİ + TEST GEÇTİ** |
| **G6** | `NearbyCallsRepository`: `StateFlow` reaktif depo, `sight:*` ve tombstone süzme, `msg:`/`mini:` tekilleştirme, outbox sync sonrası listeyi koruma | `NearbyCallsRepositoryTest` (3/3) | **DERLENDİ + TEST GEÇTİ** |
| **G7** | `AndroidBatterySource` (`BatteryManager.ACTION_BATTERY_CHANGED`), nullable `batteryPercent: Int?` (`label_battery_unknown`), `PowerStateMachine.chargingProfile`, `VictimSosController.updateBattery(pct, isCharging)` + `MainActivity` yayını | `BatteryAndPowerIntegrationTest` (2/2) | **DERLENDİ + TEST GEÇTİ** |
| **G8** | `MainActivity.enableEdgeToEdge()` + `ReadySosScreen`/`ActiveSosScreen`/`NearbyAroundMeScreen`/`FollowSignalScreen` için `topInsets: WindowInsets = WindowInsets.statusBars`; Ara tüm durum×tema WCAG AA ≥4.5:1 (`NO_SIGNAL` → `textSecondary`, `.alpha()` kaldırıldı); 6 açık/koyu Ara PNG (`23..28`) | `InsetsAndFollowContrastTest` (5/5), `AndroidScreenshotsTest` (28/28) | **DERLENDİ + TEST GEÇTİ** |
| **G9** | `ServerReachability` (`NOT_CONFIGURED`/`NO_INTERNET`/`REACHABLE`/`UNREACHABLE`) + HTTP/TLS hata ayrımı + `"Bağlantıyı dene"`, `src/debug/res/xml/network_security_config.xml` LAN HTTP izni (release `false` korundu), `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` + `BatteryOptimizationHelper` + `"Pil Ayarını Aç"` | `ServerAndBatteryPolicyTest` (4/4), `:app:verifyNoCleartextInRelease` | **DERLENDİ + TEST GEÇTİ** |
| **G10** | `SessionRecorder` G10 özet alanları (`advModes`, `scanModes`, `ScanRestartGuard`, `kisa_id` aralık medyan/P90/sessizlik, `GATT` ipucu kuralları, Ara geçiş/`Ölçülüyor` ms, ağ geçişleri, pil serisi) + `SESSION_GUIDE.md` İkinci Seans (`S16–S22`) | `SessionRecorderTest` (4/4) | **DERLENDİ + TEST GEÇTİ** |
| **G11** | `F11_M1..F11_M8` 8/8 mutasyon, tam temiz derleme/test/lint/16 KB/taramalar ve `FINAL_REPORT_17.md` + `DEVLOG.md` | 8/8 yakalandı; tüm kontroller temiz | **DERLENDİ + TEST GEÇTİ** (`:server` Docker notu hariç) |

---

## 3. Modül Bazında Test Sayıları (Faz 10 `268` / Faz 10.1 `273` Bazına Göre)
| Modül | Faz 10 (`268`) | Faz 10.1 (`273`) | Faz 11 (`305` / Geçen `304`) | Fark vs `268` |
|---|---:|---:|---:|---:|
| `:protocol` | 37 | 37 | **37** (37 geçti, 0 hata) | 0 |
| `:core` | 29 | 29 | **29** (29 geçti, 0 hata) | 0 |
| `:sim` | 10 | 10 | **10** (10 geçti, 0 hata) | 0 |
| `:server` | 42 | 42 | **38** (37 geçti, 1 hata: `PostgresPostGisIntegrationTest.classMethod` — Docker daemon kapalı) | -4 (Docker kapalı olduğu için @Test alt metotları koşamadı) |
| `:app` | 142 | 147 | **183** (183 geçti, 0 hata) | **+41** (`+36` vs `147`) |
| `/panel` (Vitest) | 8 | 8 | **8** (8 geçti, 0 hata) | 0 |
| **Toplam** | **268** | **273** | **305 kayıt** (**304 geçti**, 1 Docker bağımlı hata) | **+37 kayıt / +36 geçen** |

---

## 4. İlk Telefon Seansı 9 Bulgu — Kaynak Kod Doğrulaması
| # | Bulgu Özeti (1. Seans Logu: Realme RMX3710 + Xiaomi 2303CRA44A) | Doğrulama | Kod Kanıtı |
|---|---|---|---|
| 1 | Tarama yalnızca Ara sekmesinde veya sık dur-başlat yüzünden Realme'de ~5.5 sn aralıkla 6 örnek topladı | **Doğru** | `MainActivity`'de `selectedTab == 1 \|\| selectedTab == 2` koşulunda yeniden başlatma + `ScanRestartGuard` sessiz ret |
| 2 | `ScanRestartGuard` pencere aşımında sessiz `return false` yapıp UI/raporda kayboluyordu | **Doğru** | `ForegroundScanCoordinator` önceki guard sadece log/boolean dönüyor, yeniden deneme kuyruklamıyordu |
| 3 | GATT `0/0` kaldı; mini-beacon'daki kişi sayısı listede bekletiliyordu ve `hasGattServiceHint` dar kalmıştı | **Doğru** | `VolunteerCapturePipeline` tek ipucuya (`hasGattServiceHint`) bağımlıydı ve kişi sayısı listede `NearbyCallItem` içinde doğrudan çözülmüyordu |
| 4 | `ConnectivityMonitor` `activeNetwork` baktığı için internet kapanınca stale `true` kalabiliyordu | **Doğru** | `AndroidConnectivityMonitor.isInternetAvailable()` doğrudan `cm.activeNetwork` okuyordu |
| 5 | Çevremde listesi ilk uyarıyı alamadı / geç güncellendi | **Kısmen** | Arka plan sürekli tarama akışı + sekme değiştirince durdurma + `sight:` kayıt filtresi ve `StateFlow` reaktif depo eksikti; liste yalnızca periyodik yenilemede tazeleniyordu |
| 6 | Ara ekranı seyrek örnekte `warming=0`, sabit `8 sn` zaman aşımı nedeniyle `NO_SIGNAL` ve arka plan thread | **Doğru** | `FollowSignalController` sabit `8_000L` zaman aşımı + `SearchEngine` `>=3` örnek / `4 sn` ve `MEASURING` durumu yoktu |
| 7 | Pil seviyesi hep `%80` gösteriliyordu (`43` yerine) | **Doğru** | `VictimSosUiState` ve `MainActivity` varsayılan `batteryPercent = 80` sabitini kullanıyordu, gerçek `ACTION_BATTERY_CHANGED` dinleyicisi bağlı değildi |
| 8 | Ara koyu temada `"Sinyal yok"` yazısı okunmuyordu (`alpha=0.30` + `outline`), üst bar saat/pil ile çakıştı | **Doğru** | `FollowSignalScreen` dış `Box` üzerinde `.alpha(ringAlpha)` + `colors.outline` metin + `MainActivity` `enableEdgeToEdge` / inset boşluk tutarsızlığı vardı |
| 9 | Pil muafiyeti (`ignoringBatteryOpt=false`) ve debug LAN HTTP sunucu yüklemesi `0/0` kaldı | **Kısmen** | Manifestte `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` yoktu ve `network_security_config` debug'da LAN HTTP'yi kesiyordu; ayrıca `ServerReachability` ayrımsız `"internet yok"` / genel mesaj basıyordu |

---

## 5. Mutasyon Matrisi (8/8 Yakalandı ve Temiz Geri Alındı)
| Mutasyon | Dosya & Bozulma | Yakalayan Test / Görev (İlk 3 Hata Satırı) | Sonuç |
|---|---|---|---|
| `F11_M1` | `ForegroundScanCoordinator.kt`: `onTabChanged` taramayı durdurup yeniden başlattı | `ForegroundScanCoordinatorTest#g1_tabSwitchesAndFollowEnterExitNeverRestartScanner` (`183 testte tek hata`)<br>`java.lang.AssertionError: Sekme ve Ara geçişlerinde tarama yeniden başlatılmamalı expected:<1> but was:<5>`<br>`at org.junit.Assert.fail(Assert.java:89)`<br>`at org.junit.Assert.failNotEquals(Assert.java:835)` | Yakalandı + revert |
| `F11_M2` | `AdvertiseModePolicy.kt`: ilk 60 sn `fastDiscoveryDurationMs` koşulu devre dışı bırakıldı | `AdvertiseModePolicyTest#g2_first60SecondsAlwaysUsesFastDiscoveryLowLatency` & `g2_victimControllerTransitionsFromFastDiscovery100msToBalanced250msToLowPower1000ms`<br>`java.lang.AssertionError: expected:<LOW_LATENCY> but was:<LOW_POWER>`<br>`java.lang.AssertionError: İlk 60 sn hızlı keşif (100 ms) expected:<100> but was:<1000>`<br>`at org.junit.Assert.failNotEquals(Assert.java:835)` | Yakalandı + revert |
| `F11_M3` | `FollowSignalController.kt`: `effectiveTimeoutMs()` sabit `8_000L` döndü | `FollowSignalResilienceTest#g3_dynamicTimeoutUsesMax15sOr3xMedianCappedAt45s` (`24 testte tek hata`)<br>`java.lang.AssertionError: expected:<15000> but was:<8000>`<br>`at org.junit.Assert.fail(Assert.java:89)`<br>`at org.junit.Assert.failNotEquals(Assert.java:835)` | Yakalandı + revert |
| `F11_M4` | `VolunteerCapturePipeline.kt`: `MiniBeaconMetadataExtractor.extract` boş döndü (`peopleCount = null`) | `MiniBeaconAndGattPolicyTest#g4_miniBeaconPeopleCountShownInListWithoutGatt` (+ `NearbyCallsRepositoryTest#g6_internalSightingRecordsAreFilteredOut`)<br>`java.lang.AssertionError: GATT başarısız olsa bile kişi sayısı mini-beacon'dan gösterilmeli expected:<2> but was:<null>`<br>`at org.junit.Assert.fail(Assert.java:89)`<br>`at org.junit.Assert.failNotEquals(Assert.java:835)` | Yakalandı + revert |
| `F11_M5` | `NetworkStateTracker.kt`: `onLost` içinde `validatedNetworks.remove` kaldırıldı | `NetworkStateTrackerTest#g5_onLostTransitionsToOfflineWithoutReadingActiveNetwork` & `g5_losingOneOfTwoValidatedNetworksStaysOnline_andValidationLossTurnsOffline_andDebounceFiltersFlap`<br>`java.lang.AssertionError: onLost sonrasında internet false olmalı`<br>`at org.junit.Assert.fail(Assert.java:89)`<br>`at org.junit.Assert.assertTrue(Assert.java:42)` | Yakalandı + revert |
| `F11_M6` | `NearbyCallsRepository.kt`: `isDisplayableCallRecord` tüm kayıtları (`sight:`, tombstone) gösterdi | `NearbyCallsRepositoryTest#g6_internalSightingRecordsAreFilteredOut` (`24 testte tek hata`)<br>`java.lang.AssertionError`<br>`at org.junit.Assert.fail(Assert.java:87)`<br>`at org.junit.Assert.assertTrue(Assert.java:42)` | Yakalandı + revert |
| `F11_M7` | `VictimSosController.kt`: `updateBattery` içinde `pct = 80` sabitlendi | `BatteryAndPowerIntegrationTest#g7_realBatteryPercentFlowsToUiAndPacketNeverHardcoded80` (+ `AdvertiseModePolicyTest#g2_victimControllerTransitionsFromFastDiscovery100msToBalanced250msToLowPower1000ms`)<br>`java.lang.AssertionError: expected:<43> but was:<80>`<br>`at org.junit.Assert.fail(Assert.java:89)`<br>`at org.junit.Assert.failNotEquals(Assert.java:835)` | Yakalandı + revert |
| `F11_M8` | `src/main/res/xml/network_security_config.xml`: release `cleartextTrafficPermitted="true"` yapıldı | `:app:verifyNoCleartextInRelease` (`EXIT=1`)<br>`Execution failed for task ':app:verifyNoCleartextInRelease'.`<br>`Release cleartext guard failed:`<br>`src\main\res\xml\network_security_config.xml permits cleartext via 'cleartextTrafficPermitted="true"'` | Yakalandı + revert |

---

## 6. Kapanış Doğrulama Özetleri
- **Gradle (`--stop` + `clean`):** `:protocol:test` (37/37), `:core:test` (29/29), `:sim:test` (10/10), `:app:testStandardDebugUnitTest` (183/183), `:app:assembleStandardDebug`, `:app:assembleStandardRelease` (R8), `:app:lintStandardDebug` (`0` hata), `:app:verifyNoTestCryptoInRelease`, `:app:verifyNoCleartextInRelease` — **GEÇTİ**. (`:server:test`: 37 geçti, 1 hata = Docker daemon kapalı olduğu için `PostgresPostGisIntegrationTest.classMethod`).
- **Web Panel (`/panel`):** `npm run build` (`tsc --noEmit && vite build`) ve `npm test` (`8 passed (8)`) — **GEÇTİ**.
- **16 KB Sayfa Hizalama (`check_16kb.ps1`):** `app-standard-release-unsigned.apk` üzerinde `zipalign -P 16 -c 4` exit `0` ve `8/8` `.so` (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`) `MinLoadAlign=16384` — **16 KB UYUMLU**.
- **Yasak İfade & Betik Taramaları:** `res/values*` ve `ui/` içinde UI metinlerinde `0` ihlal (yalnızca `Phase2Screens.kt:324`'te kod içi geliştirici yorumu); `tools/**/*.ps1` AST Parser (`[System.Management.Automation.Language.Parser]::ParseFile`) `PS_PARSE_ERRORS=0`.
- **Envanter:** `python tools/test_inventory.py` → `docs/phase0/TEST_INVENTORY.md` (`JVM=297, Total=305`).

---

## 7. Faz 11 Boyunca Yakalanan Kendi Hatalarımız ve Güvenmediğimiz 5 Nokta

### Yakalanan Kendi Hatalarımız
1. Robolectric `createComposeRule()` altında `ViewCompat.dispatchApplyWindowInsets` çağrısı Compose `WindowInsets.statusBars` modifikatörünü tetiklemedi (`top=8.0.dp` kaldı); ekranlara `topInsets: WindowInsets = WindowInsets.statusBars` parametresi eklenerek hem gerçek Android `enableEdgeToEdge()` davranışı korundu hem birim testle `48.dp` kesin doğrulandı.
2. Faz 10'dan kalan `NearbyAndFollowUiTest` içindeki eski `8 sn` zaman aşımı ve patlamalı haptik testi, G3'ün `>=4 sn / 3 örnek` (`Ölçülüyor…`) ve `15 sn` dinamik zaman aşımı kuralıyla çakıştı; test yeni G3 davranışına göre güncellendi.
3. `MainActivity` `onResume`/lifecycle bağlamında `enableEdgeToEdge()` çağrısı unutulmuştu; gerçek cihazda üst çubuk çakışmasının kalıcı çözümü için eklendi.
4. `SessionRecorder.formatText()` içinde önceki özet `BEACON_CAPTURED` loglarında `kisa_id` yoksa aralık istatistiği boş kalabiliyordu; `scanCoordinator.intervalTracker.allStats()` doğrudan `exportReportTxt` ve `onRefreshSummary`'ye bağlandı.

### Güvenmediğimiz 5 Nokta (`CİHAZ TESTİ BEKLİYOR`)
1. **Gerçek BLE yonga seti davranışları (Realme MediaTek vs Xiaomi Qualcomm):** `MATCH_MODE_AGGRESSIVE` + sürekli `LOW_LATENCY` taramanın ve ilk 60 sn `100ms` yayının sahada `onScanFailed` / `onStartFailure` veya OEM termal/pil kısıtlaması tetikleyip tetiklemeyeceği yalnızca 2. telefon seansında kanıtlanabilir.
2. **Ekran kapalı / arka plan `reportDelay` (5 sn) profil geçişi:** Android 13/15 üzerinde `ForegroundScanCoordinator` profil geçişinin `ScanRestartGuard` 30 sn / 5 başlangıç kotasına çarpıp çarpmadığı gerçek saat akışında ölçülmelidir.
3. **`enableEdgeToEdge()` alt gezinme çubuğu ve kamera deliği etkileşimi:** Robolectric `WindowInsets(top = 48.dp)` ile başlık temizlendiği kanıtlandı; farklı OEM ekran kesiklerinde (punch-hole / MIUI durum çubuğu yüksekliği) gerçek ekran doğrulaması yapılmadı.
4. **LAN HTTP + `:server:run` uçtan uca akış:** `src/debug/res/xml/network_security_config.xml` ve `ServerReachability` eklendi; gerçek cihazda Windows Güvenlik Duvarı + `http://<PC-IP>:8080` üzerinden `POST /v1/sos` yüklemesi ve Docker açık `:server:test` PostGIS testleri koşulmadı.
5. **Xiaomi MIUI / Realme UI `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` davranışı:** `BatteryOptimizationHelper` fallback zinciri Robolectric'te doğrulandı; OEM güvenlik duvarlarının diyalogu arka plan kısıtlaması olmadan kalıcı tutup tutmayacağı gerçek cihazda doğrulanmalıdır.
