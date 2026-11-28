# CanBağı — Faz 4.1 (E1–E7 + A1–A6) & Faz 5–7 Cihazsız Mantık + Simülatör (B1–B3) Nihai Raporu

- **Tarih:** 2026-11-28
- **Kapsam Sınırı:** iOS, kenar düğümü, gerçek BLE ACK yayılımı Android uygulaması, UWB/Wi-Fi Aware/LoRa, mikrofon, yeni dil **YAPILMADI**. Hiçbir bileşen (sunucu, panel, simülatör, arama motoru) **otomatik kurtarma önceliklendirmesi veya ekip yönlendirmesi** üretmez. Fiziksel cihaz bağlı değildir; cihaz gerektiren tüm parçalar açıkça **`CİHAZ TESTİ BEKLİYOR`** olarak işaretlenmiştir.

---

## 1. Özet Durum Tablosu

### A) Panel Ekran Görüntüsü İncelemesi (E1–E7 — Ayrı Tablo)

| Madde | Durum | Kanıt / Dosyalar |
|-------|-------|------------------|
| **E1 Harita Yerleşimi** | **DERLENDİ+TEST GEÇTİ** | Harita `height: 60vh; min-height: 480px`, radyo bindirmesi kaldırıldı, kapalı `<details data-testid="map-alt-list">` harita altında; yükleniyor iskeleti + karo bloklama uyarısı Playwright E2E ile kanıtlandı (`panel/src/components/IncidentMap.tsx`, `panel/e2e/panel.spec.ts`) |
| **E2 Doğruluk Dairesi** | **DERLENDİ+TEST GEÇTİ** (WebGL piksel + gözle doğrulandı) | `preserveDrawingBuffer: true` + SwiftShader WebGL + `ScaleControl` + `"◯ Daire = bildirilen doğruluk yarıçapı"` göstergesi; `screenshots.spec.ts` `WEBGL_CIRCLE_CHECK: {"hasCanvas":true,"bluePixels":1238}` ve `docs/screens/02-map-closeup-light.png` |
| **E3 Boş Olay Hatası** | **DERLENDİ+TEST GEÇTİ** | Öksüz tombstone artık `0 cihaz, 0 kişi` boş olay oluşturmaz; mevcut olayı kapatırken istatistiği korur (`IncidentClustering.kt`, `Faz4ServerB0Test.e3_...`). Kök neden: `IncidentClustering.kt` hatası + Windows `server.bat` öksüz süreç sızıntısı (`docs/DEVLOG.md`) |
| **E4 Pil Tutarsızlığı** | **DERLENDİ+TEST GEÇTİ** | Özet pil = üyelerin bilinen pil değerlerinin EN DÜŞÜĞÜ (`%18` = `min(%45, %61, %18)`), bilinmiyorsa `"Bilinmiyor"` (`Faz4ServerB0Test.e4_...`, `panel.test.tsx`) |
| **E5 Veri Ayrımı & Temiz Seed** | **DERLENDİ+TEST GEÇTİ** | `screenshots.spec.ts` ve `panel.spec.ts` ayrı temiz sunucu örneklerinde (`taskkill /F /T`) koşar; `tools/seed/seed_synthetic.py` 20/20 imzalı kayıt (6 açık + 2 kapalı + 1 doğrulanmamış sinyal); XSS/test artığı demo ekranlarında yok |
| **E6 Liste Varsayılanları** | **DERLENDİ+TEST GEÇTİ** | Varsayılan `Açık Olaylar (6)`, kapalılar `Kapatılanlar (2)` sekmesinde; varsayılan sıralama son güncelleme; kartlarda tekrar eden `"Konum yaklaşık"` kaldırıldı (üst bant + detay panelinde korunuyor) |
| **E7 Ekran Görüntüleri (1440×900)** | **DERLENDİ+TEST GEÇTİ** | 8 temiz PNG `docs/screens/` altında: `01-main-high-light.png`, `01-main-high-dark.png`, `02-map-closeup-light.png`, `03-detail-reasons-light.png`, `03-detail-reasons-dark.png`, `04-unverified-light.png`, `05-audit-light.png`, `06-sse-disconnected-light.png` |

### B) Faz 4.1 Bölüm A (A1–A6) & Faz 5–7 Bölüm B (B1–B3)

| Modül / İş Paketi | Durum | Not |
|-------------------|-------|-----|
| **A1 Sunucu Mutasyon Hijyeni** | **DERLENDİ+TEST GEÇTİ** | `Faz4ServerB0Test` 11 tek sorumluluklu teste bölündü (+ B3 ile 12); `S1` (her zaman true), `S17` (`alg:none`), `S20..S25, S27, S28` gerçek anlamsal mutasyonlar yakalandı |
| **A2 Panel İzole Playwright & Vitest** | **DERLENDİ+TEST GEÇTİ** | 7/7 Vitest (axe-core 0 ihlal, `IncidentDetailPanel` %91.85, `StatusUpdateModal` %100, `TrustBadge` %100, `panelLogic` %100 satır/%85.71 dal) + `P5..P10` 6/6 mutasyon + 7/7 Playwright E2E |
| **A3 Harita WebGL Görsel Doğrulama** | **DERLENDİ+TEST GEÇTİ** | SwiftShader WebGL aktif (`bluePixels=1238`) + `02-map-closeup-light.png` gözle doğrulandı |
| **A4 Prod Kablolama (Seçenek A)** | **DERLENDİ+TEST GEÇTİ** | `Main.kt` `CANBAGI_DB_URL` ile otomatik `PostgresRepositories` + `PostGisDbscanClusterer` bağlar; `APP_ENV=prod` eksik DB veya `CANBAGI_SEED_ADMIN` ile başlamaz |
| **A5 KVKK Saklama Süresi (`RetentionJob` + ADR-016)** | **DERLENDİ+TEST GEÇTİ** | 30g anonimleştirme / 180g silme (`audit_log` hariç) gerçek Docker PostGIS Testcontainers'da doğrulandı; ADR-016 `"başlangıç hipotezi — hukuki görüş bekliyor"` |
| **B1.0 + B1.1 `SYNC_V1` + `SyncEngine` (`:core`)** | **DERLENDİ+TEST GEÇTİ** | `docs/SYNC_V1.md`, `SyncCodec`/`SyncEngine` (**%87.0 dal / %99.0 satır**), `docs/golden/sync_vectors.json`, bağımsız `verify_sync.py` (5/5, 0 fark), **8/8 mutasyon (`SYNC_M1..M8`)** |
| **B1.2 `:sim` Ayrık Olay Benzetimcisi** | **DERLENDİ+TEST GEÇTİ** | `tools/sim`, 30 tohum (Ort ± %95 CI), analitik Poisson doğrulaması tüm 15 kombinasyonda **`< %5` hata**, `docs/sim/sim_results.csv` + `docs/sim/SIM_REPORT.md` |
| **B2 `AutoTriggerMachine` (`:core`)** | **DERLENDİ+TEST GEÇTİ** | 42 açıkça sentetik izde 0 yanlış alarm / 0 kaçırma (**gerçek kalibrasyon DEĞİL**); 30–60 sn geri sayım her an iptal edilebilir, `trigger=auto` |
| **B2 Android `SensorBatchingAdapter` (`:app`)** | **CİHAZ BEKLİYOR** | Derlendi; donanım FIFO batching gerçek cihazda ölçülmedi; SOS'a otomatik bağlanmaz, yalnızca geri sayım/uyarı tetikler |
| **B3 `SearchEngine` (`:core`)** | **DERLENDİ+TEST GEÇTİ** | Medyan + EMA filtre, histerezisli `WARMER/COLDER/STEADY`, ızgara ısı haritası (ASLA mesafe/koordinat üretmez); sentetik log-distance ($\sigma \in \{4,8,12\}$ dB) kıyaslaması |
| **B3 `COMMAND_V1` + `GET /v1/responder/cert`** | **DERLENDİ+TEST GEÇTİ** | `docs/COMMAND_V1.md`, `CommandPacketCodec` + `OfflineCommandVerifier` (`:protocol`), `docs/golden/command_vectors.json`, `verify_command.py` (5/5, 0 fark), **4/4 mutasyon (`CMD_M1..M4`)**, sunucu `GET /v1/responder/cert` (operator/admin + `audit_log`) |
| **B3 Android `GattCommandExecutor` (`:app`)** | **CİHAZ BEKLİYOR** | Yalnızca soyutlama + `FakeGattCommandExecutor` kodlandı ve derlendi |
| **Bölüm B Atlanan Maddeler** | **ATLANDI YOK** | B1, B2 ve B3'ün tamamı öncelik sırasıyla tamamlandı |

---

## 2. Commit Listesi (Bu Blok)

1. `48797f9` — `Faz 4.1 Bolum A: panel UX/WebGL/seed/pil/bos-olay (E1-E7) ve server/panel sertlestirme (A1-A6)`
2. `0054ca9` — `Faz 5 B1.1: SYNC_V1 protokol sozlesmesi, SyncCodec/SyncEngine (:core, %87 dal), Python dogrulayici ve 8/8 mutasyon`
3. `f30cc4e` — `Faz 5 B1.2: :sim ayrik olay benzetimcisi, analitik dogrulama (<%5 hata), 30-tohum CSV ve SIM_REPORT.md`
4. `bdbe435` — `Faz 5-7 B2+B3: AutoTriggerMachine (42 sentetik iz) + SearchEngine + COMMAND_V1 + GET /v1/responder/cert + Python dogrulayici + 4/4 mutasyon`

---

## 3. Test Sayıları, Kapsam ve Mutasyon Tabloları

### Test Sayısı Karşılaştırması
| Modül | Önceki (Faz 4) | Şimdi (Faz 4.1 + 5–7) | Durum |
|-------|----------------|------------------------|-------|
| `:protocol` | 18 (+ altın vektör) | **20** (+ `CommandPacketCodecTest`) | GEÇTİ |
| `:core` | 16 | **29** (+ `SyncEngineTest`, `AutoTriggerMachineTest`, `SearchEngineTest`) | GEÇTİ |
| `:server` | 27 | **38** (Docker Testcontainers PostGIS 4/4 dahil) | GEÇTİ |
| `:sim` | — | **2** (15-nokta analitik doğrulama + determinizm/10k flood) | GEÇTİ |
| `:app` (JVM + Robolectric) | 24 | **24** + `lintStandardDebug` + `verifyNoTestCryptoInRelease` | GEÇTİ |
| `/panel` Vitest | 5 | **7** (axe-core 0 ihlal) | GEÇTİ |
| `/panel` Playwright E2E | 1 | **7** (1 temiz screenshot/WebGL + 6 izole fonksiyonel/güvenlik) | GEÇTİ |

### Kod Kapsamı
- `:core` (`com.canbagi.core`): **Dal `%88.6`**, Satır `%97.8`
- `:core` (`com.canbagi.core.sync`): **Dal `%87.0` (`314/361`)**, Satır **`%99.0`** (hedef ≥ `%85`)
- `/panel` Vitest: `IncidentDetailPanel.tsx` `%91.85`, `StatusUpdateModal.tsx` `%100`, `TrustBadge.tsx` `%100`, `panelLogic.ts` `%100` satır / `%85.71` dal

### Mutasyon Yakalama Tabloları (Gerçek Çıktılar)

#### A) Sunucu Gerçek Anlamsal Mutasyonları (`S1`, `S17`, `S20..S25, S27, S28`)
| Mutasyon | Sonuç | Yakalayan Test ve Assertion (İlk Satırlar) |
|----------|-------|--------------------------------------------|
| `S1_TRUE_ALWAYS_VERIFY` | `EXIT=1` | `ServerHttpApiTest.all70GoldenVectorsOverHttp_validAcceptedAndInvalidRejected` — `FP_INV07_BAD_SIG expected:<[rejected]> but was:<[duplicate]>` |
| `S17_TRUE_ALG_NONE` | `EXIT=1` | `Faz31HardeningTest.a5_jwtRejectsExpiredToken_futureNbf_andAlgNone` — `expected:<401 Unauthorized> but was:<200 OK>` |
| `S20_REFRESH_REUSE` | `EXIT=1` | `Faz4ServerB0Test.a1_refreshTokenIsSingleUse_reuseIsRejected` — `expected:<401 Unauthorized> but was:<200 OK>` |
| `S21_RESET_LOCKOUT` | `EXIT=1` | `Faz4ServerB0Test.a1_loginLockoutAfter5FailedAttempts` — `expected:<429 Too Many Requests> but was:<401 Unauthorized>` |
| `S22_SKIP_CSRF` | `EXIT=1` | `Faz4ServerB0Test.a1_csrfRequiredOnCookieMutations` — `expected:<403 Forbidden> but was:<200 OK>` |
| `S23_SSE_VIEWER_COORDS` | `EXIT=1` | `Faz4ServerB0Test.a1_sseRedactsCoordinatesForViewer_andIncludesForOperator` — `expected null, but was:<38.4237>` |
| `S24_UNSIGNED_COOKIE_ROLE` | `EXIT=1` | `Faz4ServerB0Test.a1_prodCookiesHaveSecureFlag_andAuditOnlyAdmin` — `expected:<403 Forbidden> but was:<200 OK>` |
| `S25_NO_LIMIT_CAP` | `EXIT=1` | `Faz4ServerB0Test.a1_paginationLimitUpperBoundClampedToMaxPageLimit` — `AssertionError: limit cap exceeded` |
| `S27_NO_AUDIT_ROLE_CHECK` | `EXIT=1` | `Faz4ServerB0Test.a1_prodCookiesHaveSecureFlag_andAuditOnlyAdmin` — `expected:<403 Forbidden> but was:<200 OK>` |
| `S28_NO_PROD_SECURE_COOKIE` | `EXIT=1` | `Faz4ServerB0Test.a1_prodCookiesHaveSecureFlag_andAuditOnlyAdmin` — `AssertionError: Secure flag missing` |

#### B) Panel Mutasyonları (`P5..P10` — 6/6 Yakalandı)
`P5` (otomatik önceliklendirme etiketi), `P6` (zorunlu not kaldırma), `P7` (`BAYAT` rozetini ters çevirme), `P8` (viewer durum düğmesini gösterme), `P9` (GeoJSON doğrulama uyarısını kaldırma), `P10` (`otomatik tetik` rozetini kaldırma) — tümü `panel/src/test/panel.test.tsx` tarafından `EXIT=1` ile yakalandı.

#### C) `SYNC_V1` Mutasyonları (`SYNC_M1..SYNC_M8` — 8/8 Yakalandı)
| Mutasyon | Sonuç | Yakalayan Test (`SyncEngineTest`) |
|----------|-------|-----------------------------------|
| `SYNC_M1_SEND_ACKED` | `EXIT=1` | `syncEngine_ackedRecordNotSentAsPayload_onlySignedAckPropagated` (`AssertionError at SyncEngineTest.kt:155`) |
| `SYNC_M2_NO_HOP_LIMIT` | `EXIT=1` | `syncEngine_hopLimitEnforced_singleHopAndMultiHop_andLoopGuard` (`AssertionError at SyncEngineTest.kt:197`) |
| `SYNC_M3_INVERT_PRIORITY` | `EXIT=1` | `syncEngine_priorityOrder_tombstoneThenNewThenUpdateThenLowBatteryThenFewestSightings` (`ArrayComparisonFailure at :128`) |
| `SYNC_M4_SKIP_CARRIER_SIG` | `EXIT=1` | `syncEngine_rejectsTamperedSourcePayload_badCarrierSig_andRespectsTransferBudget_andNoDoubleCount` (`AssertionError at :239`) |
| `SYNC_M5_NO_SUMMARY_SIZE_CAP` | `EXIT=1` | `syncCodec_summaryAndTransferRoundTrip_andStrictValidation` (`AssertionError at :84`) |
| `SYNC_M6_DEMOTE_TOMBSTONE` | `EXIT=1` | `syncEngine_priorityOrder_tombstoneThenNewThenUpdateThenLowBatteryThenFewestSightings` (`ArrayComparisonFailure at :127`) |
| `SYNC_M7_DOUBLE_COUNT_SAME_CARRIER` | `EXIT=1` | `syncEngine_rejectsTamperedSourcePayload_badCarrierSig_andRespectsTransferBudget_andNoDoubleCount` (`AssertionError at :223`) |
| `SYNC_M8_EXCEED_BUDGET` | `EXIT=1` | `syncEngine_rejectsTamperedSourcePayload_badCarrierSig_andRespectsTransferBudget_andNoDoubleCount` (`SyncProtocolException at :213`) |

#### D) `COMMAND_V1` Mutasyonları (`CMD_M1..CMD_M4` — 4/4 Yakalandı)
| Mutasyon | Sonuç | Yakalayan Test (`CommandPacketCodecTest`) |
|----------|-------|-------------------------------------------|
| `CMD_M1_SKIP_CMD_SIG` | `EXIT=1` | `offlineVerify_acceptsValid_andRejectsLastBreath_badSig_expired_scope_replay_rateLimit` (`AssertionError at :56`) |
| `CMD_M2_NO_AGE_EXPIRY` | `EXIT=1` | `offlineVerify_acceptsValid_andRejectsLastBreath_badSig_expired_scope_replay_rateLimit` (`AssertionError at :52`) |
| `CMD_M3_ACCEPT_NONCE_REPLAY` | `EXIT=1` | `offlineVerify_acceptsValid_andRejectsLastBreath_badSig_expired_scope_replay_rateLimit` (`AssertionError at :36`) |
| `CMD_M4_IGNORE_SCOPE` | `EXIT=1` | `offlineVerify_acceptsValid_andRejectsLastBreath_badSig_expired_scope_replay_rateLimit` (`AssertionError at :47`) |

---

## 4. Spec–Kotlin–Python Uyum Denetimi

| Protokol | Spec Dosyası | Altın Vektörler | Bağımsız Python Doğrulayıcı | Sonuç |
|----------|--------------|-----------------|-----------------------------|-------|
| **Protocol v1.1** | `docs/PROTOCOL_V1_1.md` | `docs/golden/golden_vectors.json` (70 vektör) | `tools/verify_py/verify_golden.py` + `verify_server_contract.py` | **70/70 (0 fark)** |
| **SYNC_V1** | `docs/SYNC_V1.md` | `docs/golden/sync_vectors.json` (5 vektör) | `tools/verify_py/verify_sync.py` | **5/5 (0 fark)** |
| **COMMAND_V1** | `docs/COMMAND_V1.md` | `docs/golden/command_vectors.json` (5 vektör) | `tools/verify_py/verify_command.py` | **5/5 (0 fark)** |

---

## 5. Kendi Bulduğumuz ve Düzelttiğimiz Hatalar

1. **Netty `BlockingAdapter` `UnsupportedOperationException` (`/v1/uploads`):** `call.receiveStream()` çağrısı Netty event-loop üzerinde yapıldığı için canlı sunucuda 500 dönüyordu; `withContext(Dispatchers.IO)` ile çözüldü.
2. **Öksüz Tombstone + Windows `server.bat` Süreç Sızıntısı (E3):** `IncidentClustering.kt` öksüz tombstone'lardan `0 cihaz, 0 kişi` olay oluşturuyordu ve önceki Playwright koşularından kalan `java.exe` port 8080'de birikmişti; her ikisi düzeltildi.
3. **`FullPacket` v1.1 `message_id` Ofseti (`SyncCodec.kt`):** İlk yazmada `2..18` varsayıldı (`device_id` 8 B önde olduğu için doğrusu `10..26`); birim testleri ilk koşuda yakaladı ve `docs/SYNC_V1.md`, `SyncCodec.kt` ve `verify_sync.py` aynı anda düzeltildi.
4. **`SYNC_M1` Hayatta Kalma Bulgusu:** İlk mutasyon koşusunda `engineB` zaten `pkt`'ye sahip olduğu için `SYNC_M1` yakalanmadı; test `engineB` boş olacak şekilde düzeltilince `SYNC_M1` `EXIT=1` ile yakalandı.
5. **`SearchEngine` Çift Uzunluklu Medyan Penceresi:** 2 elemanlı pencerede `sorted[1]` tek gürültü sıçramasını seçiyordu; gerçek çift-eleman medyan ortalaması `(sorted[mid-1]+sorted[mid])/2.0` ile düzeltildi.

---

## 6. Simülatör Bulguları ve Sınırları (`docs/sim/SIM_REPORT.md`)

- **Analitik Doğrulama:** Tüm 15 `(p, r)` kombinasyonunda `< %5` bağıl hata (`r=30 m`: `%1 -> %24.08 ± %0.85` [analitik `%24.63`], `%5 -> %74.63 ± %1.07` [analitik `%75.68`], `%10 -> %94.32 ± %0.56` [analitik `%94.08`]).
- **ACK Yayılımı Etkisi (`%5, 30 m, hop=3`):** ACK açıkken ortalama `1.128` aktarım, ACK kapalıyken `6.643` aktarım (**~5.9 kat gereksiz aktarım azalması**).
- **Tek Atlama vs Çok Atlama (`%5, 30 m`):** `hop=1` teslim `%95.6 ± %1.2` (medyan `44.0 dk`), `hop=3` teslim `%99.5 ± %0.4` (medyan `31.6 dk`).
- **10.000 Sahte Flood:** `InMemoryMessageStore` ortalama `9.840` sahte kaydı reddetti; gerçek afetzede teslimi `%99.5 ± %0.4` olarak korundu.
- **Neyi KANITLAMAZ:** Gerçek betonarme enkaz radyo fiziği, gerçek Android/iOS OEM arka plan kısıtları, gerçek afet sonrası insan hareketi veya yaşam kurtarma garantisi **KANITLANMAZ**.

---

## 7. Doğrulanmayan Varsayımlar (Cihaz / Saha / Hukuk Bekleyen)

- `PowerStateMachine` 6 kademeli pil eşikleri ve görev döngüleri (`CİHAZ TESTİ BEKLİYOR`)
- `AutoTriggerMachine` ivme (`4.5 m/s²`), sarsıntı süresi (`3 sn`) ve hareketsizlik (`10 sn`) eşikleri (yalnızca 42 sentetik izde test edildi; **gerçek kalibrasyon DEĞİL**)
- `SearchEngine` sentetik log-distance + gölgelenme ($\sigma \in \{4,8,12\}$ dB) modeli (**gerçek enkaz DEĞİL**)
- `RetentionJob` 30 gün anonimleştirme / 180 gün silme süreleri (**ADR-016: hukuki görüş bekliyor**)
- BLE GATT komut yürütme (`GattCommandExecutor`) ve FIFO sensör batching (`SensorBatchingAdapter`) (**`CİHAZ TESTİ BEKLİYOR`**)

---

## 8. Bekleyen Kararlar (Seçenek + Öneri)

1. **ADR-016 (KVKK Saklama Süreleri):** Seçenek A: 30g anonimleştirme / 180g silme (`RetentionJob` varsayılanı); Seçenek B: AFAD/KVKK hukuk görüşüne göre 7g/90g. **Öneri:** Hukuki görüş alınana kadar `RetentionJob` yapılandırılabilir bırakılıp onay sonrası kilitlensin.
2. **ADR-015 (Keycloak/OIDC):** Yerel Argon2id+TOTP çalışır durumda; kurum kurulumunda harici IdP (Keycloak) entegrasyonu Faz 6'da önerilir.
3. **MVP Atlama Politikası (`multiHopEnabled`):** Simülatör `hop=3` + ACK yayılımının gecikmeyi düşürdüğünü gösteriyor; ancak saha pil/OEM testi öncesi ilk pilot sürümde `multiHopEnabled=false` (tek atlama) ile başlayıp cihaz ölçümü sonrası açmak önerilir.

---

## 9. Sizin Çalıştıracağınız Komutlar (Windows PowerShell)

```powershell
# 1) Tüm Gradle testleri + Android lint + release kripto koruması
$env:JAVA_HOME = "D:\AndroidStudio\jbr"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
cd C:\dev\canbagi\android
.\gradlew.bat :protocol:test :core:test :server:test :sim:test :app:verifyNoTestCryptoInRelease :app:testStandardDebugUnitTest :app:lintStandardDebug

# 2) Simülatörü tek komutla çalıştırıp CSV + SIM_REPORT.md üretme
.\gradlew.bat :sim:run
# Çıktılar: C:\dev\canbagi\docs\sim\SIM_REPORT.md ve C:\dev\canbagi\docs\sim\sim_results.csv

# 3) Bağımsız Python protokol doğrulayıcıları
cd C:\dev\canbagi
python tools\verify_py\verify_sync.py docs\golden\sync_vectors.json
python tools\verify_py\verify_command.py docs\golden\command_vectors.json

# 4) Panel derleme + Vitest (axe-core dahil)
cd C:\dev\canbagi\panel
npm run build
npm test
```

---

## 10. Güvenmediğim 5 Nokta (Dürüst Öz-Eleştiri)

1. **`AutoTriggerMachine` Eşikleri:** 42 sentetik izde `0` yanlış alarm / `0` kaçırma elde edilmesi yanıltıcı olabilir; gerçek telefon düşmeleri, cepte merdiven inme ve gerçek deprem sismogramları (AFAD/PEER kayıtları) olmadan eşiklere güvenilmez.
2. **`SimRunner` Pil ve BLE Kayıp Modeli:** Benzetimde `%20` sabit BLE temas kaybı ve doğrusal pil düşüşü varsayıldı; gerçek Android cihazlarda BLE tarama/yayın çakışmaları ve OEM Doze uykusu çok daha keskin düşüşler yaratabilir.
3. **S26 (SQL Birleştirme Mutasyonu):** `PostgresRepositories.kt` tüm sorgularda JDBC `PreparedStatement` parametreleri kullanır; ancak `S26` mutasyonu doğrudan Docker Testcontainers üzerine otomatik enjekte edilmedi (statik parametreli sorgu incelemesiyle doğrulandı).
4. **Harita Karo Sunucusu:** Panel geliştirme ortamında açık OpenStreetMap karolarını kullanıyor; afet anında dış internet erişimi sınırlı olacağından yetkili kurulumda yerel çevrimdışı vektör/raster karo sunucusu şarttır.
5. **Fiziksel Cihaz Eksikliği:** Faz 0 Modül 2–7, `SensorBatchingAdapter` ve `GattCommandExecutor` hiçbir fiziksel Android cihazda (özellikle Xiaomi/Samsung/Huawei OEM'lerde) denenmemiştir; cihaz testi yapılmadan saha iddiası yapılamaz.
