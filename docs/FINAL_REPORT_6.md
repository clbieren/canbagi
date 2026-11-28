# CanBağı — Faz 4.2 + Simülatör v2 + Test Hijyeni Nihai Raporu (`FINAL_REPORT_6`)

- **Tarih:** 2026-11-28
- **Kapsam & Sabit Kurallar:** Kendi kriptografisi yazılmadı; gerçek kişisel veri/konum kullanılmadı; hiçbir bileşen (sunucu, panel, simülatör, arama motoru) **otomatik önceliklendirme veya ekip yönlendirmesi** üretmez; sentetik/simülasyon çıktıları saha kanıtı olarak sunulmaz; fiziksel cihaz bağlı olmadığından cihaz gerektiren tüm parçalar **`CİHAZ TESTİ BEKLİYOR`** olarak işaretlenmiştir.
- **Onaylı Kararlar:** `ADR-016` yapılandırılabilir (hukuki görüş bekliyor), `ADR-015` ertelendi (yerel Argon2id+TOTP), pilot için `multiHopEnabled=false`.

---

## 1. Özet Durum Tablosu

| İş Paketi | Durum | Kanıt / Açıklama |
|-----------|-------|------------------|
| **A1 Harita Tam Genişlik (`ResizeObserver`)** | **DERLENDİ+TEST GEÇTİ** | `IncidentMap.tsx` + `styles.css` (`min-width: 0`); Playwright doğrulaması: `1440×900` (`container=1000, canvas=998`, fark `2 px`), `1024×768` (`container=584, canvas=582`, fark `2 px`) |
| **A2 3 Zoom, `fitBounds` & Görünür `≥14 px` İşaret** | **DERLENDİ+TEST GEÇTİ** (WebGL piksel + gözle doğrulandı) | `incident-points-marker` (`r=9px` seçili / `r=7px` diğer) + gerçek metre doğruluk dairesi; `WEBGL_3ZOOM_CHECK`: `3 km=1414 px`, `500 m=1144 px`, `100 m=37840 px`; 3 zoom ekran görüntüsü (`02a-zoom-3km.png`, `02b-zoom-500m.png`, `02c-zoom-100m.png`) |
| **A3 Olay Güveni Şeffaflığı & Kırılım** | **DERLENDİ+TEST GEÇTİ** | Hesap kuralı değiştirilmedi (`en yüksek üye`), kartta ve detayda `"Olay güveni: en güvenilir üyeye göre (3 üyeden 1'i Düşük)"`, üye bazında gözlemci/kırılım, sighting'de `Hedef cihaz` + göreli zaman; `AUDIT_SERVER.md`'ye sabitlendi |
| **A4 Kartlarda Kısa Neden & `≥24 saat`** | **DERLENDİ+TEST GEÇTİ** | `"Doğrulanmamış"` kartlarda `"Kayıtsız cihaz"` / `"Tutarsız gözlemci"` / `"Tek gözlem"`; `TrustScoreEngine` `"≥24 saat"` / `"<24 saat"` |
| **A5 Gerçekçi Seed & Sentetik Alt Bilgi** | **DERLENDİ+TEST GEÇTİ** | Aralıklı dakikalar (`2, 4, 6, 11 dk`), farklı RSSI (`-64, -72, -76, -85 dBm`), 3 cihazlı olayda farklı cihazlara sighting, 1 olayda tek gözlemci; sabit alt bilgi `"Veriler SENTETİK TEST verisidir"` |
| **A6 Vitest + Playwright + Ekran Görüntüleri** | **DERLENDİ+TEST GEÇTİ** | Vitest `8/8` (axe-core 0 ihlal), Playwright `7/7`, 7 temiz PNG (`docs/screens/`) |
| **B1–B4 Simülatör v2 (`DETECTION_MODEL` + `SIM_REPORT_V2`)** | **DERLENDİ+TEST GEÇTİ** | Ayrık-olay yayın/tarama modeli (`< %5` analitik uyum), 30 tohum (Ort ± %95 CI), tornado, 3 ısı tablosu, kırılma analizi, `SIM_M1..SIM_M5` 5/5 mutasyon yakalandı |
| **C1 Mega Testlerin Bölünmesi** | **DERLENDİ+TEST GEÇTİ** | `CommandPacketCodecTest` 8 tek sorumluluklu test (`CMD_M1..M6` 6/6 tekil yakalama); `Faz4ServerB0Test` 3 ayrı test (`S24`, `S27`, `S28` 3/3 tekil yakalama) |
| **C2 Gerçek Docker Postgres `S26` SQLi** | **DERLENDİ+TEST GEÇTİ** | `PostgresPostGisIntegrationTest.c2_s26_sqlInjectionPayloadsSafeAcrossAllPostgresQueries` gerçek Postgres üzerinde SQLi yüklerini test eder ve kasıtlı `S26` SQL birleştirme mutasyonunu tekil olarak (`EXIT=1`, `COUNT=1`) yakaladı |
| **C3 30+30 Altın Vektör & Python Doğrulayıcı** | **DERLENDİ+TEST GEÇTİ** | `docs/golden/sync_vectors.json` **30/30 (0 fark)**, `docs/golden/command_vectors.json` **30/30 (0 fark)** |
| **C4 Denetim Belgeleri** | **DERLENDİ+TEST GEÇTİ** | `AUDIT_CORE.md`, `AUDIT_SERVER.md`, `AUDIT_PANEL.md`, `TEST_INVENTORY.md` güncellendi |
| **Cihaz Gerektiren Android Parçaları** | **CİHAZ BEKLİYOR** | Faz 0 Modül 2–7, `SensorBatchingAdapter`, `GattCommandExecutor` (fiziksel cihaz bağlı değil) |

---

## 2. Commit Listesi (Bu Blok)

1. `fcc43bb` — `Faz 4.2 Bolum A (A1-A6): harita ResizeObserver tam genislik, 3-zoom WebGL isaret+daire, olay guveni kurali, uye kirilimi, hedef cihazli sighting, gercekci seed ve ekran goruntuleri`
2. `2169753` — `Faz 4.2 Bolum B: Simulator v2 (DETECTION_MODEL.md, SimV2, SIM_REPORT_V2.md, 30-tohum CSV, 5/5 mutasyon) + harita yukleme beklemeli ekran goruntusu`
3. `a4a763a` — `Faz 4.2 Bolum C (C1-C4): tek sorumluluklu mutasyon testleri (CMD_M1-M6, S24/S27/S28), gercek Docker Postgres S26 SQLi, 30+30 altin vektor ve denetim belgeleri`

---

## 3. Test Sayıları, Kapsam, Yasak Tarama ve Mutasyon Tabloları

### Test Sayısı Karşılaştırması
| Modül | Faz 5 (`FINAL_REPORT_5`) | Şimdi (`FINAL_REPORT_6`) | Durum |
|-------|--------------------------|--------------------------|-------|
| `:protocol` | 20 | **27** (8 tek sorumluluklu `COMMAND_V1` + 30 altın vektör) | GEÇTİ |
| `:core` | 29 | **29** (30 `SYNC_V1` altın vektörü; dal `%87.0` / `%88.6`) | GEÇTİ |
| `:sim` | 2 | **9** (v1: 2 + v2: 7 [analitik + determinizm + 5 mutasyon testi]) | GEÇTİ |
| `:server` | 38 | **41** (`Faz4ServerB0Test` +2 bölünmüş + Docker Postgres `S26` SQLi) | GEÇTİ |
| `:app` | 24 | **24** + `lintStandardDebug` + `verifyNoTestCryptoInRelease` | GEÇTİ |
| `/panel` Vitest | 7 | **8** (axe-core 0 ihlal) | GEÇTİ |
| `/panel` Playwright E2E | 7 | **7** (1440×900 & 1024×768 harita genişliği + 3 zoom WebGL) | GEÇTİ |

### Yasak İfade Taraması (`android/*/src/main`, `server/src/main`, `panel/src`, `tools/sim/src/main`)
- `AfetMesh`, `Kürtçe/Kurdish`, `ACTION_CALL`, `"kesin konum"`, `otomatik ekip yönlendir`: **0 eşleşme**.
- `CALL_PHONE`: Yalnızca 2 KDoc yorum satırında yasak beyanı (`"CALL_PHONE izni hiçbir zaman istenmez"`), kod/manifestte **0 kullanım**.

### Mutasyon Yakalama Tabloları (Gerçek Çıktılar — Test Adı + Assertion)

#### A) `COMMAND_V1` (`CMD_M1..CMD_M6` — 6/6, Her Biri YALNIZCA Kendi Testiyle!)
| Mutasyon | Sonuç | Yakalayan Tekil Test (`COUNT=1`) & Assertion |
|----------|-------|----------------------------------------------|
| `CMD_M1_SKIP_CMD_SIG` | `EXIT=1` | `CommandPacketCodecTest.c1_m1_rejectsInvalidCommandSignature` — `java.lang.AssertionError at CommandPacketCodecTest.kt:52` |
| `CMD_M2_NO_AGE_EXPIRY` | `EXIT=1` | `CommandPacketCodecTest.c1_m2_rejectsExpiredCommandAge` — `java.lang.AssertionError at CommandPacketCodecTest.kt:69` |
| `CMD_M3_ACCEPT_NONCE_REPLAY` | `EXIT=1` | `CommandPacketCodecTest.c1_m3_rejectsReplayedNonce` — `java.lang.AssertionError at CommandPacketCodecTest.kt:86` |
| `CMD_M4_IGNORE_SCOPE` | `EXIT=1` | `CommandPacketCodecTest.c1_m4_rejectsOutOfScopeCommand` — `java.lang.AssertionError at CommandPacketCodecTest.kt:77` |
| `CMD_M5_NO_RATE_LIMIT` | `EXIT=1` | `CommandPacketCodecTest.c1_m5_rejectsRateLimitedBurst` — `java.lang.AssertionError at CommandPacketCodecTest.kt:96` |
| `CMD_M6_NO_LAST_BREATH` | `EXIT=1` | `CommandPacketCodecTest.c1_m6_rejectsInLastBreathMode` — `java.lang.AssertionError at CommandPacketCodecTest.kt:43` |

#### B) Sunucu Bölünmüş Testler (`S24`, `S27`, `S28`) + Gerçek Docker Postgres `S26`
| Mutasyon | Sonuç | Yakalayan Test & Assertion |
|----------|-------|----------------------------|
| `S24_UNSIGNED_COOKIE_ROLE` | `EXIT=1` | `Faz4ServerB0Test.c1_s24_forgedUnsignedRoleCookieIgnoredByServer` (`COUNT=1`) — `java.lang.AssertionError at Faz4ServerB0Test.kt:428` |
| `S27_NO_AUDIT_ROLE_CHECK` | `EXIT=1` | `Faz4ServerB0Test.c1_s27_auditEndpointAllowedOnlyForAdmin` — `java.lang.AssertionError at Faz4ServerB0Test.kt:397` |
| `S28_NO_PROD_SECURE_COOKIE` | `EXIT=1` | `Faz4ServerB0Test.c1_s28_prodCookiesHaveSecureHttpOnlyAndSameSiteStrictFlags` (`COUNT=1`) — `java.lang.AssertionError at Faz4ServerB0Test.kt:372` |
| `S26_REAL_POSTGRES_SQL_CONCAT` | `EXIT=1` | `PostgresPostGisIntegrationTest.c2_s26_sqlInjectionPayloadsSafeAcrossAllPostgresQueries` (`COUNT=1`, gerçek Docker Postgres!) — `java.lang.AssertionError at PostgresPostGisIntegrationTest.kt:389` |

#### C) Simülatör v2 (`SIM_M1..SIM_M5` — 5/5 Yakalandı)
| Mutasyon | Sonuç | Yakalayan Test (`SimV2Test`) & Assertion |
|----------|-------|------------------------------------------|
| `SIM_M1_FIX_DETECTION_1` | `EXIT=1` | `b4_m1_zeroRxSuccessProb_neverDetects` (+ `b1_discreteBleDetector_...`) — `AssertionError` |
| `SIM_M2_IGNORE_VICTIM_BATTERY_DEATH` | `EXIT=1` | `b4_m2_zeroInitialVictimBattery_neverHeard` (`COUNT=1`) — `AssertionError at SimV2Test.kt:66` |
| `SIM_M3_IGNORE_STATIONARY_RATIO` | `EXIT=1` | `b4_m3_allStationaryWithNoOverlap_neverReachesEdgeInternet` (`COUNT=1`) — `AssertionError at SimV2Test.kt:80` |
| `SIM_M4_IGNORE_DUTY_CYCLE` | `EXIT=1` | `b4_m4_veryLowDutyCycleReducesDetectionVsFullDutyCycle` (+ `b1_...`) — `AssertionError at SimV2Test.kt:97` |
| `SIM_M5_REMOVE_CONTACT_BUDGET` | `EXIT=1` | `b4_m5_contactBudgetZero_blocksMultiHopPeerTransfers` (`COUNT=1`) — `AssertionError at SimV2Test.kt:110` |

---

## 4. Spec–Kotlin–Python Uyum Denetimi (30+30 Vektör — 0 Fark)

- `SYNC_V1` (`docs/SYNC_V1.md` ↔ `SyncCodec` ↔ `verify_sync.py`): **30/30 (0 fark)**.
- `COMMAND_V1` (`docs/COMMAND_V1.md` ↔ `CommandPacketCodec` ↔ `verify_command.py`): **30/30 (0 fark)**.
- **Sıfır fark çıkmasına rağmen spesifikasyonda belirsiz olabilecek 5 nokta:**
  1. `SYNC_V1`: `SUMMARY_VECTOR` sayfaları arasında eş zamanlı yeni kayıt eklenirse `total_pages` tutarlılığı (snapshot vs canlı sayfalama) belirtilmemiştir.
  2. `SYNC_V1`: `carrier_hop_timestamp_sec` alanının gelecek/geçmiş saat kayması için tolerans penceresi tanımlanmamıştır.
  3. `SYNC_V1`: Aynı `message_id` için farklı `carrier_device_id`'lerden gelen kayıtların `sighting_count` birleştirme üst sınırı (`uint16` taşması) açıkça yazılmamıştır.
  4. `COMMAND_V1`: `OfflineCommandVerifier` nonce önbelleği dolduğunda (`maxNonceCache=512`) FIFO çıkarma yapılırsa eski ama `age_seconds <= 300` olan bir nonce'un tekrar oynatılabilme sınırı tanımlanmamıştır.
  5. `COMMAND_V1`: `issued_at_epoch_sec` yalnızca denetim amaçlıdır; afetzede cihazının saati yoksa sertifika iptali (revocation) çevrimdışı yapılamaz (yalnızca 12 saatlik kısa TTL korur).

---

## 5. Kendi Bulduğumuz ve Düzelttiğimiz Hatalar

1. **Harita Kanvası ~1/3 Genişlik (A1):** `IncidentMap.tsx` içinde `ResizeObserver` ve `min-width: 0` eksikti; CSS Grid yerleşimi bitmeden kurulan MapLibre kanvası dar kalıyordu. Düzeltildi (`1000→998 px` ve `584→582 px`).
2. **Ana Ekran Görüntüsünde "Harita yükleniyor…" Yarışı:** `01-main-high-light.png` ilk çekimde karo yüklenmesi bitmeden alınmıştı; `map-loading` gizlenene dek bekleme eklenip görsel doğrulandı.
3. **BLE Periyodik Faz Kilitlenmesi (`SimV2Test`):** `Ta = 2.0 s` ile `Ts = 1.0 s` ortak katlı seçildiğinde ardışık yayınlar aynı tarama fazında kilitlenip tespit olasılığını analitik `0.853`'ten `0.659`'a düşürdü (`%22.7` sapma). Bu gerçek bir BLE tasarım bulgusudur: `Ta` ile `Ts` ortak katlı olmamalı ve BLE `advDelay` jitter'ı korunmalıdır.

---

## 6. Simülatör v2 Bulguları — Eski Sonuçlara Göre Ne Değişti? (`docs/sim/SIM_REPORT_V2.md`)

- **Eski v1 (`FINAL_REPORT_5`, `p=%5, r=30 m, hop=3`)**: **`%99.5 ± %0.4`** (aşırı iyimser: `a=%100`, `s=%0`, ayrık yayın/tarama yok).
- **v2 Pilot Temel (`p=%5, r_eff=15 m, a=%50, d=0.15, s=%50, OEM=%5/s, pil=%20, hop=1`)**: **`%68.3 ± %5.9`** (duyulma `%74.7 ± %5.2`).
- **v2 Ağır Enkaz + Düşük Arka Plan (`p=%5, r_eff=8 m, a=%20, d=0.05, OEM=%20/s, hop=1`)**: **`%1.3 ± %1.2`** (duyulma `%2.0 ± %1.5`) — iyimser v1 tahminini sert biçimde düzeltti!
- **En Büyük Tornado Etkileri:** `r_eff=4 m` (`-63.7 puan`), `r_eff=8 m` (`-43.7 puan`), `OEM kill=%20/saat` (`-33.3 puan`), `a=%20` (`-33.0 puan`), `s=%80 durağan` (`-29.3 puan`), `afetzede pili=%10` (`-28.3 puan`), `d=0.05` (`-27.3 puan`), `kurtarıcı kümelenmesi AÇIK` (`+20.0 puan`).
- **Kırılma (`< %50`):** `r_eff = 4 m` durumunda **`p = %20`** olsa bile teslim yalnızca **`%16.3 ± %4.9`**'dur; `r_eff = 8 m` durumunda `p = %1..%10` tamamı `< %50`'dir.

---

## 7. Doğrulanmayan Varsayımlar
- Tüm Simülatör v2 parametreleri (`r_eff`, `a`, `d`, `OEM kill`, `s`, pil tüketim hızı) **hipotezdir — saha verisi değildir**.
- `PowerStateMachine`, `AutoTriggerMachine` (42 sentetik iz) ve `SearchEngine` ($\sigma \in \{4,8,12\}$ dB) eşikleri fiziksel cihazda kalibre edilmemiştir.
- `ADR-016` KVKK 30g/180g süreleri hukuki görüş beklemektedir.

---

## 8. Bekleyen Kararlar (Seçenek + Öneri)
1. **Faz 0 Fiziksel Cihaz Testi Önceliği:** Simülatör v2 en büyük iki darboğazın `r_eff` (enkaz/duvar menzili) ve `a / OEM kill / d` (ekran kapalı arka plan taraması) olduğunu kanıtladı. **Öneri:** Yeni özellik yazmadan önce 2–3 gerçek Android cihazda (Xiaomi/Samsung/Pixel) `Faz 0 Modül 2–7` ölçümlerinin yapılması.
2. **Düşük Pil Yayın Aralığı (`PowerStateMachine`):** Yürüyen gönüllü `8–15 m` içinden `15–25 sn`'de geçerken `Ta=20–30 s` yayını kaçırıyor. **Öneri:** Cihaz pil ölçümü sonrası `%5–%15` bandında `Ta` değerini küçültüp GATT'ı kapalı tutma seçeneğinin değerlendirilmesi.
3. **Kurtarıcı Kümelenmesi Modu:** Kümelenme tek başına `+20 puan` kazandırıyor. **Öneri:** Pilot dağıtımda genel halktan önce AFAD/gönüllü arama ekiplerine kurulum önceliği verilmesi.

---

## 9. Sizin Çalıştıracağınız Komut (Tek Komut — Windows PowerShell)

```powershell
$env:JAVA_HOME = "D:\AndroidStudio\jbr"; $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"; Push-Location C:\dev\canbagi\android; .\gradlew.bat :protocol:test :core:test :server:test :sim:test :sim:run :app:verifyNoTestCryptoInRelease :app:testStandardDebugUnitTest :app:lintStandardDebug; Pop-Location; python C:\dev\canbagi\tools\verify_py\verify_sync.py C:\dev\canbagi\docs\golden\sync_vectors.json; python C:\dev\canbagi\tools\verify_py\verify_command.py C:\dev\canbagi\docs\golden\command_vectors.json; Push-Location C:\dev\canbagi\panel; npm run build; npm test; Pop-Location
```

---

## 10. Güvenmediğim 5 Nokta (Dürüst Öz-Eleştiri)
1. **Simülatör v2 Çarpışma ve Kanal Modeli:** `rxSuccessProb = 0.75` sabit bir hipotezdir; 100 eşzamanlı afetzedenin aynı enkazda BLE 37/38/39 reklam kanallarında oluşturacağı gerçek RF çarpışması (capture effect) modellenmemiştir.
2. **Android Ekran Kapalı Tarama Filtresi:** Gerçek Android 12–15 OEM cihazlarında `ScanFilter` + donanım offload davranışı üreticiden üreticiye değişir; `d = 0.05` hipotezi sahada daha da kötü (sıfır tarama) olabilir.
3. **Panel Karo Sunucusu Bağımlılığı:** Ekran görüntülerinde açık OSM karoları kullanıldı; gerçek afet ortamında internet kesintisinde yerel çevrimdışı karo sunucusu olmadan harita yalnızca vektör daire/işaret ve liste ile çalışır.
4. **Simülatör v2 `SIM_M1` ve `SIM_M4` İkincil Test Kesişimi:** `b1_discreteBleDetector_matchesAnalyticalFormulaWithin5Percent` doğası gereği `DiscreteBleDetector`'ın tüm matematiğini test ettiği için `SIM_M1` ve `SIM_M4`'ü kendi tekil testleriyle birlikte yakalar (`SIM_M2`, `SIM_M3`, `SIM_M5` birebir `COUNT=1`).
5. **Fiziksel Cihaz Yokluğu:** Tüm BLE, pil, OEM Doze, sensör FIFO ve GATT komut doğrulamaları hâlâ **`CİHAZ TESTİ BEKLİYOR`** durumundadır.
