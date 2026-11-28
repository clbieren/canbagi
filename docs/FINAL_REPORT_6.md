# CanBağı — Faz 4.2 + Simülatör v2 + Test Hijyeni Nihai Raporu (`FINAL_REPORT_6`)

- **Tarih:** 2026-11-28
- **Kapsam & Sabit İlkeler:** Fiziksel cihaz bağlı değildir (`CİHAZ TESTİ BEKLİYOR`). ADR-016 (KVKK saklama süreleri) yapılandırılabilir bırakıldı; ADR-015 (Keycloak) ertelendi; pilot için `multiHopEnabled=false`. Hiçbir bileşen otomatik kurtarma önceliklendirmesi/yönlendirmesi üretmez. Sentetik/simülasyon sonuçları saha kanıtı olarak sunulmaz.

---

## 1. Özet Durum Tablosu

| İş Paketi | Durum | Kanıt / Not |
|-----------|-------|-------------|
| **A1 Harita Tam Genişlik (`ResizeObserver`)** | **DERLENDİ+TEST GEÇTİ** | `IncidentMap.tsx` + `styles.css` (`min-width: 0`); Playwright `1440x900` (`1000` vs `998 px`, fark `2 px`) ve `1024x768` (`584` vs `582 px`, fark `2 px`) |
| **A2 Seçili Olaya `fitBounds` + ≥14 px İşaret + 3 Zoom WebGL** | **DERLENDİ+TEST GEÇTİ** | `incident-points-marker` (`r=9/7 px`) + `incident-circles` gerçek metre dairesi + `fitBounds` (`zoom 15..18`); WebGL piksel: `3 km=1414`, `500 m=1144`, `100 m=37840`; 3 zoom PNG (`02a-zoom-3km.png`, `02b-zoom-500m.png`, `02c-zoom-100m.png`) |
| **A3 Olay Güveni Şeffaflığı & Üye Kırılımı** | **DERLENDİ+TEST GEÇTİ** | Hesap kuralı değiştirilmedi (`maxBy trustScore`); kart + detayda `"Olay güveni: en güvenilir üyeye göre (X üyeden Y'si Düşük)"`, üye bazında gözlemci + gerekçe kırılımı, sighting'de `Hedef cihaz` + göreli zaman farkı (`AUDIT_SERVER.md` belgeledi) |
| **A4 Doğrulanmamış Kart Nedeni & `≥24 saat`** | **DERLENDİ+TEST GEÇTİ** | `"Kayıtsız cihaz"` / `"Tutarsız gözlemci"` / `"Tek gözlem"` kısa etiketi + `"kayıtlı cihaz ≥24 saat"` |
| **A5 Gerçekçi Sentetik Seed & Alt Bilgi** | **DERLENDİ+TEST GEÇTİ** | Aralıklı dakikalar (`2, 4, 6, 11 dk`), farklı RSSI (`-64..-85 dBm`), 3 cihazlı olayda farklı cihazlara sighting, 1 olayda tek gözlemci, sabit alt bilgi `"Veriler SENTETİK TEST verisidir"` |
| **A6 Vitest + Playwright + Ekran Görüntüleri** | **DERLENDİ+TEST GEÇTİ** | Vitest `8/8` (axe 0 ihlal) + Playwright `7/7` + temiz `docs/screens/` (`01-main-high-{light,dark}`, `02a/02b/02c`, `03-detail-reasons-{light,dark}`) |
| **B1 Ayrık-Olay Tespit Modeli (`DETECTION_MODEL.md`)** | **DERLENDİ+TEST GEÇTİ** | `DiscreteBleDetector`: `P(duyma) ≈ 1 - (1 - d·pr)^(T/Ta)` 4 faz-kilitsiz senaryoda `< %5` hata; ortak katlı `Ta/Ts` faz kilitlenmesi bulgusu belgelendi |
| **B2–B3 Simülatör v2 (`SIM_REPORT_V2.md`, 30 tohum)** | **DERLENDİ+TEST GEÇTİ** | 24s ufuk, afetzede pil ölümü, `a/d/r_eff/s/OEM/internet/bütçe/10k flood`, Tornado duyarlılık, 3 ısı tablosu, kırılma analizi (`< %50`), v1→v2 karşılaştırma, 4 tasarım bulgusu |
| **B4 Simülatör v2 Doğrulama & 5 Mutasyon** | **DERLENDİ+TEST GEÇTİ** | Determinizm + `SIM_M1..SIM_M5` 5/5 yakalandı (`EXIT=1`) |
| **C1 Mega Test Bölme (`CMD_M1..M6`, `S24/S27/S28`)** | **DERLENDİ+TEST GEÇTİ** | `CommandPacketCodecTest` 8 tek sorumluluklu test + `Faz4ServerB0Test` 3 ayrı test; her mutasyon kendi testiyle yakalandı |
| **C2 Gerçek `S26` SQL Enjeksiyonu (Docker Postgres)** | **DERLENDİ+TEST GEÇTİ** | `PostgresPostGisIntegrationTest.c2_s26_sqlInjectionPayloadsSafeAcrossAllPostgresQueries` gerçek Postgres üzerinde `S26` mutasyonunu `EXIT=1` ile yakaladı |
| **C3 30+30 Altın Vektör & Python Doğrulama** | **DERLENDİ+TEST GEÇTİ** | `sync_vectors.json` `30/30` (15 geçerli + 15 saldırı) ve `command_vectors.json` `30/30` (15 geçerli + 15 saldırı) — **0 fark** |
| **C4 Denetim Belgeleri & Envanter** | **DERLENDİ+TEST GEÇTİ** | `AUDIT_CORE.md`, `AUDIT_SERVER.md`, `AUDIT_PANEL.md`, `TEST_INVENTORY.md` güncellendi |
| **Donanım / Saha Bileşenleri (`SensorBatchingAdapter`, `GattCommandExecutor`, Faz 0 Modül 2–7)** | **CİHAZ BEKLİYOR** | Fiziksel Android cihaz yok |

---

## 2. Commit Listesi (Bu Blok)

1. `fcc43bb` — `Faz 4.2 Bolum A (A1-A6): harita ResizeObserver tam genislik, 3-zoom WebGL isaret+daire, olay guveni kurali, uye kirilimi, hedef cihazli sighting, gercekci seed ve ekran goruntuleri`
2. `2169753` — `Faz 4.2 Bolum B: Simulator v2 (DETECTION_MODEL.md, SimV2, SIM_REPORT_V2.md, 30-tohum CSV, 5/5 mutasyon) + harita yukleme beklemeli ekran goruntusu`
3. `a4a763a` — `Faz 4.2 Bolum C (C1-C4): tek sorumluluklu mutasyon testleri (CMD_M1-M6, S24/S27/S28), gercek Docker Postgres S26 SQLi, 30+30 altin vektor ve denetim belgeleri`

---

## 3. Test Sayıları, Kapsam, Mutasyonlar ve Yasak İfade Taraması

### Test Sayısı Karşılaştırması
| Modül | Önceki (`FINAL_REPORT_5`) | Şimdi (`FINAL_REPORT_6`) | Durum |
|-------|---------------------------|--------------------------|-------|
| `:protocol` | 20 | **27** (`CommandPacketCodecTest` 8 tekil test + 30 vektör) | GEÇTİ |
| `:core` | 29 | **29** (30 sync vektörü, `com.canbagi.core.sync` Dal `%87.0` / Satır `%99.0`) | GEÇTİ |
| `:server` | 38 | **41** (`S24/S27/S28` 3 ayrı test + Docker Postgres `c2_s26_sqlInjection...`) | GEÇTİ |
| `:sim` | 2 | **9** (v1: 2 + v2: 7 analitik/determinizm/5 mutasyon testi) | GEÇTİ |
| `:app` | 24 | **24** + `lintStandardDebug` + `verifyNoTestCryptoInRelease` | GEÇTİ |
| `/panel` Vitest | 7 | **8** (axe-core 0 ihlal) | GEÇTİ |
| `/panel` Playwright E2E | 7 | **7** (1440×900 & 1024×768 genişlik + 3 zoom WebGL + 6 güvenlik/fonksiyonel) | GEÇTİ |

### Gerçek Mutasyon Yakalama Tablosu (Bölüm B & C)
| Mutasyon | Sonuç | Yakalayan Tekil Test ve Assertion |
|----------|-------|-----------------------------------|
| `SIM_M1_FIX_DETECTION_1` | `EXIT=1` | `SimV2Test.b4_m1_zeroRxSuccessProb_neverDetects` (`AssertionError at SimV2Test.kt:55`) + `b1_discreteBleDetector_...` |
| `SIM_M2_IGNORE_VICTIM_BATTERY_DEATH` | `EXIT=1` | **YALNIZCA** `SimV2Test.b4_m2_zeroInitialVictimBattery_neverHeard` (`AssertionError at SimV2Test.kt:66`) |
| `SIM_M3_IGNORE_STATIONARY_RATIO` | `EXIT=1` | **YALNIZCA** `SimV2Test.b4_m3_allStationaryWithNoOverlap_neverReachesEdgeInternet` (`AssertionError at SimV2Test.kt:80`) |
| `SIM_M4_IGNORE_DUTY_CYCLE` | `EXIT=1` | `SimV2Test.b4_m4_veryLowDutyCycleReducesDetectionVsFullDutyCycle` (`AssertionError at SimV2Test.kt:97`) + `b1_discreteBleDetector_...` |
| `SIM_M5_REMOVE_CONTACT_BUDGET` | `EXIT=1` | **YALNIZCA** `SimV2Test.b4_m5_contactBudgetZero_blocksMultiHopPeerTransfers` (`AssertionError at SimV2Test.kt:110`) |
| `CMD_M1_SKIP_CMD_SIG` | `EXIT=1` | **YALNIZCA** `CommandPacketCodecTest.c1_m1_rejectsInvalidCommandSignature` (`AssertionError at CommandPacketCodecTest.kt:52`) |
| `CMD_M2_NO_AGE_EXPIRY` | `EXIT=1` | **YALNIZCA** `CommandPacketCodecTest.c1_m2_rejectsExpiredCommandAge` (`AssertionError at CommandPacketCodecTest.kt:69`) |
| `CMD_M3_ACCEPT_NONCE_REPLAY` | `EXIT=1` | **YALNIZCA** `CommandPacketCodecTest.c1_m3_rejectsReplayedNonce` (`AssertionError at CommandPacketCodecTest.kt:86`) |
| `CMD_M4_IGNORE_SCOPE` | `EXIT=1` | **YALNIZCA** `CommandPacketCodecTest.c1_m4_rejectsOutOfScopeCommand` (`AssertionError at CommandPacketCodecTest.kt:77`) |
| `CMD_M5_NO_RATE_LIMIT` | `EXIT=1` | **YALNIZCA** `CommandPacketCodecTest.c1_m5_rejectsRateLimitedBurst` (`AssertionError at CommandPacketCodecTest.kt:96`) |
| `CMD_M6_NO_LAST_BREATH` | `EXIT=1` | **YALNIZCA** `CommandPacketCodecTest.c1_m6_rejectsInLastBreathMode` (`AssertionError at CommandPacketCodecTest.kt:43`) |
| `S24_UNSIGNED_COOKIE_ROLE` | `EXIT=1` | **YALNIZCA** `Faz4ServerB0Test.c1_s24_forgedUnsignedRoleCookieIgnoredByServer` (`AssertionError at Faz4ServerB0Test.kt:428`) |
| `S27_NO_AUDIT_ROLE_CHECK` | `EXIT=1` | `Faz4ServerB0Test.c1_s27_auditEndpointAllowedOnlyForAdmin` (`AssertionError at Faz4ServerB0Test.kt:397`) |
| `S28_NO_PROD_SECURE_COOKIE` | `EXIT=1` | **YALNIZCA** `Faz4ServerB0Test.c1_s28_prodCookiesHaveSecureHttpOnlyAndSameSiteStrictFlags` (`AssertionError at Faz4ServerB0Test.kt:372`) |
| `S26_REAL_POSTGRES_SQL_CONCAT` | `EXIT=1` | **YALNIZCA** `PostgresPostGisIntegrationTest.c2_s26_sqlInjectionPayloadsSafeAcrossAllPostgresQueries` (`AssertionError at PostgresPostGisIntegrationTest.kt:389` — gerçek Docker Postgres!) |

### Yasak İfade Taraması
- `AfetMesh`, `Kürtçe`/`Kurdish`, `ACTION_CALL`, `"kesin konum"`, `"otomatik ekip yönlendir"`: **0 eşleşme**.
- `CALL_PHONE`: yalnızca 2 KDoc yorum satırı (`"CALL_PHONE ve otomatik arama KESİNLİKLE YOKTUR"` / `"CALL_PHONE izni hiçbir zaman istenmez"`).

---

## 4. Spec–Kotlin–Python Uyum Denetimi (C3)

- `SYNC_V1` (`docs/SYNC_V1.md` ↔ `SyncCodec` ↔ `verify_sync.py`): **30/30 (0 fark)**.
- `COMMAND_V1` (`docs/COMMAND_V1.md` ↔ `CommandPacketCodec` ↔ `verify_command.py`): **30/30 (0 fark)**.
- **Sıfır fark çıktığı için spesifikasyonda belirsiz olabilecek 5 nokta (açık liste):**
  1. `SYNC_V1`: `SummaryVectorFrame` sayfalama sırasında yeni kayıt eklenirse sayfalar arası anlık tutarlılık (snapshot/cursor) kuralı tanımsız.
  2. `SYNC_V1`: `carrier_hop_timestamp_sec` için saat kayması tolerans aralığı (gelecek zaman reddi) henüz sınırlandırılmadı.
  3. `SYNC_V1`: `source_payload` içinde TLV `0x05` (kayıtsız cihaz açık anahtarı) varsa taşıyıcının bunu nasıl güven derecesine eşleyeceği `SYNC_V1`'de açık değil.
  4. `COMMAND_V1`: `age_seconds` için afetzede cihazında ağ/taşıma gecikmesi payı ile sertifika `issued_at_epoch_sec` arasındaki etkileşim yalnızca `age <= ttl` ile sınırlı (sertifika kendi başına çevrimdışı saat olmadan 12 saatten sonra yenilenmezse sonsuz süre kullanılabilir riski).
  5. `COMMAND_V1`: `seenNonces` LRU önbelleği dolup (`512`) en eski nonce çıkarıldığında eski ama `age <= 300s` olan komutun teorik tekrar penceresi.

---

## 5. Kendi Bulduğumuz ve Düzelttiğimiz Hatalar

1. **Harita Kanvası 1/3 Genişlik Hatası (A1):** `IncidentMap.tsx` içinde `ResizeObserver` ve `.map-pane/.map-container` üzerinde `min-width: 0` eksikti; düzeltme sonrası `1440x900` (`1000 vs 998 px`) ve `1024x768` (`584 vs 582 px`) doğrulandı.
2. **İlk Ekran Görüntüsünde Haritanın `"Harita yükleniyor..."` Kalması:** `screenshots.spec.ts` `map-loading` iskeletinin gizlenmesini beklemeden ekran görüntüsü alıyordu; `expect(map-loading).toBeHidden()` eklendi ve `01-main-high-light.png` tam yüklü haritayla yenilendi.
3. **Periyodik BLE Yayın–Tarama Faz Kilitlenmesi (`SimV2Test`):** `Ta=2.0 s` ile `Ts=10.0 s` veya `1.0 s` tam kat olduğunda ardışık kaçırmaların pozitif korelasyonla tespit olasılığını `%85.3`'ten `%65.9`'a düşürdüğü keşfedildi (`SimV2Test` ile ortaya çıktı ve belgelendi).

---

## 6. Simülatör v2 Bulguları — Eski Sonuçlara Göre Ne Değişti? ([SIM_REPORT_V2.md](sim/SIM_REPORT_V2.md))

- **Eski v1 (`FINAL_REPORT_5`, `p=%5, r=30m, hop=3`):** **`%99.5 ± %0.4`** (iyimser: `a=%100`, `s=%0`, ayrık yayın/tarama yok).
- **Yeni v2 Pilot Temel (`p=%5, r_eff=15m, a=%50, d=0.15, s=%50, pil=%20, hop=1`):** **`%68.3 ± %5.9`** (duyulma `%74.7 ± %5.2`).
- **Yeni v2 Ağır Enkaz + Zayıf Arka Plan (`p=%5, r_eff=8m, a=%20, d=0.05, OEM=%20/s, hop=1`):** **`%1.3 ± %1.2`** (sert gerçeklik düşüşü).
- **Kırılma (`< %50` 24s teslim):** `r_eff = 4 m` için `p=%20`'de bile **`%16.3 ± %4.9`**; `r_eff = 8 m` için `p ≤ %10`'da tümü `< %50`.
- **Tasarımı Etkileyen 4 Bulgu:** (1) En baskın darboğaz `r_eff` (`-63.7 puan`) ve OEM/arka plan sağlığı (`-33.3 puan`), (2) `d=0.05` ekran kapalı görev döngüsü tek başına `-27.3 puan` düşürüyor, (3) Kurtarıcı kümelenmesi tek başına `+20.0 puan` (`%68.3 -> %88.3`) kazandırıyor, (4) ACK yayılımı çok atlamada gereksiz aktarımı ~3x azaltıyor (`22 -> 7`).

---

## 7. Doğrulanmayan Varsayımlar

- `r_eff ∈ {4, 8, 15, 30, 50} m`, `a ∈ {20, 50, 80}%`, `d ∈ {0.05..0.50}`, `OEM kill ∈ {0, 5, 20}%/saat` ve afetzede pil düşüş hızı **hipotezdir** (`CİHAZ TESTİ BEKLİYOR`).
- `AutoTriggerMachine` eşikleri yalnızca 42 sentetik izle test edildi (**gerçek kalibrasyon DEĞİL**).
- `RetentionJob` 30g/180g süreleri hukuki onay bekliyor (`ADR-016`).

---

## 8. Bekleyen Kararlar (Seçenek + Öneri)

1. **Faz 0 Fiziksel Cihaz Ölçümü Önceliği:** Simülatör v2 en büyük belirsizliğin `r_eff` ve OEM arka plan ölümü (`a`, `d`, `OEM kill`) olduğunu kanıtladı. **Öneri:** Yeni özellik eklemeden önce 2–3 gerçek Android cihazda (Xiaomi/Samsung/Pixel) Modül 2–7 saha ölçümünü yapıp `SimV2Config` içine gerçek ölçülmüş değerleri girmek.
2. **Kurtarıcı Kümelenmesi / Gönüllü Modu:** Simülatör v2 kurtarıcı kümelenmesinin `+20 puan` kazandırdığını gösteriyor. **Öneri:** Saha pilotunda önce AFAD/arama-kurtarma gönüllüleri için ekran-açık yüksek görev döngülü (`d ≥ 0.30`) tarama profilini önceliklendirmek.
3. **`COMMAND_V1` Çevrimdışı Sertifika Ömrü:** Mutlak saat olmadığından 12 saatlik sertifikanın uzun süre çevrimdışı kalma riski var. **Öneri:** Afetzede cihazında son bilinen monotonic boot sayacı + sunucu zaman ipucu (`createdEpochSecHint`) ile sertifika yenileme politikası netleştirilsin.

---

## 9. Sizin Çalıştıracağınız Komutlar (Tek Komut)

```powershell
$env:JAVA_HOME = "D:\AndroidStudio\jbr"; $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
cd C:\dev\canbagi\android
.\gradlew.bat :protocol:test :core:test :server:test :sim:test :sim:run :app:verifyNoTestCryptoInRelease :app:testStandardDebugUnitTest :app:lintStandardDebug
cd C:\dev\canbagi
python tools\verify_py\verify_sync.py docs\golden\sync_vectors.json
python tools\verify_py\verify_command.py docs\golden\command_vectors.json
cd C:\dev\canbagi\panel; npm run build; npm test
```

---

## 10. Güvenmediğim 5 Nokta

1. **`SimV2` Sabit Adım (`10 dk`) ve Yürüyüş Modeli:** Gerçek afet sonrası sokak tıkanıklıkları, enkaz kenarında bekleme süreleri ve anlık BLE çakışmaları 10 dakikalık zaman adımından farklı davranabilir.
2. **Ağır Enkazda (`4–8 m`) `%1.3–%16.3` Teslim Gerçeği:** Simülatör v2 açıkça gösterdi ki düşük kurulum + ağır enkaz + OEM arka plan öldürme birleşince BLE store-and-forward tek başına çok düşük olasılığa düşer; beklenti yönetimi kritik.
3. **`COMMAND_V1` Saat Bağımsız Sertifika Bitişi:** Afetzede cihazında güvenilir duvar saati olmadığı için 12 saatlik sertifikanın gerçek duvar saatine göre iptali çevrimdışı tam garanti edilemez.
4. **Playwright Harita Testinde `window.__canbagiSetZoom`:** 3 zoom düzeyini deterministik test etmek için eklendi; üretim derlemesinde `import.meta.env.DEV` arkasına alınması daha temiz olur.
5. **Fiziksel Cihaz Eksikliği:** Hiçbir BLE yayını, OEM Doze testi, FIFO ivmeölçer veya GATT komutu gerçek telefonda çalıştırılmadı.
