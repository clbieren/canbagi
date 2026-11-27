# CanBağı — Faz 3.1 + Faz 4 Nihai Rapor (`FINAL_REPORT_4`)

## 1. Özet Tablosu

| Bileşen / Faz | Durum | Not / Kanıt |
|---------------|-------|-------------|
| **Faz 3.1 A1 (Tek Sorumluluklu Testler + S1..S19 Kanıtlı Mutasyonlar)** | **DERLENDİ + TEST GEÇTİ** | 19/19 mutasyon yakalandı; gerçek başarısız test adları ve ilk 3 assertion satırı aşağıda Bölüm 3'te |
| **Faz 3.1 A2 (Test Envanteri + B7 Senaryo Eşleştirme)** | **DERLENDİ + TEST GEÇTİ** | `docs/phase0/TEST_INVENTORY.md` güncellendi; tüm B7 senaryoları eşleştirildi |
| **Faz 3.1 A3 (Cihaz Kaydı Kötüye Kullanımı)** | **DERLENDİ + TEST GEÇTİ** | IP+global hız sınırı, 1000 kayıt patlamasında `REGISTRATION_BURST_WARNING`, <24s kayıtlı cihazda azaltılmış puan (`40` vs `55`) |
| **Faz 3.1 A4 (ADR-014 `unresolved_sightings`)** | **DERLENDİ + TEST GEÇTİ** | 10.000 sahte beacon-only flood -> 0 olay, güven `0`; 2 bağımsız gözlemci adayı; aynı gözlemci sayılmaz; tam paket gelince çözülür |
| **Faz 3.1 A5 (Güvenlik Sertleştirmesi + DB Append-Only)** | **DERLENDİ + TEST GEÇTİ** | Kodda varsayılan sır yok, `APP_ENV=prod` kilidi, strict JWT `exp`/`nbf`/`alg:none`, PostgreSQL V3 `audit_log` trigger `UPDATE`/`DELETE` reddi (Testcontainers), reddedilene ACK yok |
| **Faz 4 B0 (Sunucu Auth/TOTP/CSRF/SSE/Audit/Filtreler)** | **DERLENDİ + TEST GEÇTİ** | Argon2id (BouncyCastle), RFC 6238 TOTP (`dev.samstevens.totp`), `HttpOnly; SameSite=Strict` çerez, CSRF, SSE `?since=`, `/v1/audit` yalnız admin, `CreateUserCli`, 4/4 B0 mutasyonu yakalandı |
| **Faz 4 B1–B2 (Yetkili Web Paneli `/panel`)** | **DERLENDİ + TEST GEÇTİ** | React+TS strict+Vite+MapLibre GL (OSM karo URL config'te), doğruluk dairesi, yaş/BAYAT solma, renk+metin+simge güven rozeti + gerekçeler, cihaz/kişi ayrı, koyu/açık WCAG AA, sıkı CSP |
| **Faz 4 B3 (`/tools/seed/seed_synthetic.py`)** | **DERLENDİ + TEST GEÇTİ** | Gerçek `/v1/devices/register` + `/v1/uploads` (gzip) API'sine 8 senaryo, 15/15 imzalı TEST paketi kabul |
| **Faz 4 B4–B5 (Vitest + axe + Playwright E2E + CSP + Panel Mutasyonları)** | **DERLENDİ + TEST GEÇTİ** | Vitest 5/5 + **axe-core 0 ihlal** + 4/4 panel mutasyonu + canlı Ktor+Vite Playwright E2E **1/1 geçti (`2.5s`)** + 5 ekran görüntüsü |
| **Android Fiziksel Cihaz Bileşenleri (Faz 0 Modül 1–7, Faz 2 BLE/Keystore/SQLCipher, Faz 3 B8 `HttpUploadApi`)** | **CİHAZ BEKLİYOR** | Fiziksel Android cihaz bağlı değil; JVM/Robolectric birim/UI testleri geçti |
| **Kenar Düğümü, PMTiles Çevrimdışı Harita, BLE ACK Yayılımı, Otomatik Önceliklendirme/Yönlendirme, Gerçek AFAD/112, iOS, Kürtçe/Diğer Diller** | **YAPILMADI** | Bilinçli kapsam dışı |

---

## 2. Commit Listesi
- `ef73472` — Faz 3 Bölüm A kapanışları: A1 release kripto koruması, A2 Robolectric Compose UI testi, A3 çapraz test + ADR-013
- `410722f` — Faz 3 B1–B7: Ktor sunucu, OpenAPI 3, 12 adımlı doğrulama, güven skoru, PostGIS/Flyway, 70 altın vektör HTTP, 10 mutasyon ve Python sözleşme testi
- `dde2d2f` — Faz 3 B8–B9: Android `HttpUploadApi`, README Docker yönergeleri, `AUDIT_SERVER` ve `FINAL_REPORT_3`
- `1eeacae` — Faz 3.1 Bölüm A (A1–A6): S1–S19 kanıtlı mutasyonlar, kayıt kötüye kullanımı, ADR-014 `unresolved_sightings`, prod sır/TLS kilidi ve `audit_log` append-only trigger
- *(bu commit)* — Faz 4 Bölüm B (B0–B6): Argon2id + TOTP + CSRF + SSE + `/v1/audit`, `/panel` React+TS+MapLibre GL, `/tools/seed`, Playwright E2E + `docs/screens/` ve `FINAL_REPORT_4`

---

## 3. Test, Kapsam ve Mutasyon Kanıtları

### 3.1 Test Sayıları ve Kapsam
- **`:protocol`:** 28/28 geçti — JaCoCo Dal `%84.38`, Satır `%98.58`
- **`:core`:** 16/16 geçti — JaCoCo Dal `%88.59`, Satır `%97.57`
- **`:server`:** 27/27 geçti (Gerçek Docker Testcontainers PostgreSQL/PostGIS `16-3.4-alpine` 3/3 geçti, V3 `audit_log` `UPDATE`/`DELETE` reddi dahil) — JaCoCo `TrustScoreEngine` Dal `%96.43`, `UploadValidationPipeline` Dal `%88.69`
- **`:app`:** 24/24 geçti (Robolectric + Compose UI + `HttpUploadApiTest`), `lintStandardDebug` 0 hata, `verifyNoTestCryptoInRelease` geçti
- **`/panel`:** TypeScript `tsc --noEmit` + Vite build geçti, ESLint 0 uyarı/0 hata, Vitest 5/5 geçti (`TrustBadge.tsx` `%100`, `panelLogic.ts` `%97.67`, `IncidentDetailPanel.tsx` `%76.29`), **axe-core 0 erişilebilirlik ihlali**, **Playwright E2E 1/1 geçti (`2.5s`)**.

### 3.2 Sunucu Mutasyon Kanıt Tablosu (`S1..S19` + `B0_M1..B0_M4` — 23 / 23 Yakalandı)

*Not (A1 açıklaması):* Faz 3'te `S9` ve `S10` birleşik `pipeline_observerConsistencyFlag_tombstoneClosure_andRateLimit` testiyle yakalanmıştı; Faz 3.1'de bu test 3 tek sorumluluklu teste (`observerConsistencyFlag_...`, `tombstoneWithHigherSeq_...`, `deviceRateLimit_...`) bölünerek her mutasyonun yalnızca kendi konusu olan testle yakalanması sağlandı.

| ID | Kasıtlı Mutasyon | Çıkış | Gerçek Başarısız Test ve İlk Assertion Satırı |
|----|------------------|-------|-----------------------------------------------|
| `S1` | ECDSA imza doğrulamasını atla | `EXIT=1` | `Faz31HardeningTest.a4_twoIndependentObservers... :: ComparisonFailure: expected:<[accep]ted> but was:<[rejec]ted>` |
| `S2` | `register` `device_id` eşleşmesini kaldır | `EXIT=1` | `ServerHttpApiTest.registerDevice_tlsGuardAndCompressed33BKey :: AssertionError: expected:<400 Bad Request> but was:<201 Created>` |
| `S3` | TTL kontrolünü kaldır | `EXIT=1` | `TrustAndValidationUnitTest.pipeline_timeReconstruction... :: ComparisonFailure: expected:<[rejec]ted> but was:<[accep]ted>` |
| `S4` | Gözlemci tutarlılık eşiğini ters çevir (`<`) | `EXIT=1` | `TrustAndValidationUnitTest.observerConsistencyFlag_flagsFarObserverOver250m_andNotNullLocationObserver :: AssertionError: >250 m uzaktaki gözlemci tutarsız bayrağı üretmeli` |
| `S5` | Idempotency anahtarını kır | `EXIT=1` | `ServerHttpApiTest.gzipUpload_idempotency3x... :: ComparisonFailure: expected:<[duplicate]> but was:<[accepted]>` |
| `S6` | Güven skoru gözlemci tavanını kaldır | `EXIT=1` | `TrustAndValidationUnitTest.trustScoreEngine_allFactorsAndLevelsAndCaps :: AssertionError: expected:<95> but was:<100>` |
| `S7` | Durum güncelleme RBAC kontrolünü kaldır | `EXIT=1` | `ServerHttpApiTest.incidentsRbac_viewerForbiddenOnMutation... :: AssertionError: expected:<403 Forbidden> but was:<200 OK>` |
| `S8` | Zaman kurmada cihaz saatini kullan | `EXIT=1` | `Faz31HardeningTest.a2_deviceClockYearsAheadAndBehind... :: AssertionError: expected:<1759999400> but was:<946684800>` |
| `S9` | Hız sınırlayıcı sayacını etkisizleştir | `EXIT=1` | `TrustAndValidationUnitTest.deviceRateLimit_rejectsRequestsBeyondPerMinuteLimit :: ComparisonFailure: expected:<[rejected]> but was:<[duplicate]>` |
| `S10` | Tombstone bayrağını yok say | `EXIT=1` | `TrustAndValidationUnitTest.tombstoneWithHigherSeq_closesRecordAndIncidentMembership :: AssertionError: Tombstone bayrağı set edilmeli` |
| `S11` | Aynı gözlemciyi güven skorunda çift say | `EXIT=1` | `Faz31HardeningTest.a1_sameObserverReportedTwiceInSameTarget... :: AssertionError: Aynı gözlemci 2 kez sayılmamalı (35+20+15=70, 80 DEĞİL) expected:<70> but was:<80>` |
| `S12` | ACK imzasını atla (`ByteArray(64)`) | `EXIT=1` | `ServerHttpApiTest.gzipUpload_idempotency3x... :: AssertionError` |
| `S13` | Gzip açılmış boyut sınırını kaldır | `EXIT=1` | `ServerHttpApiTest.gzipUpload_idempotency3x... :: AssertionError: expected:<413 Payload Too Large> but was:<400 Bad Request>` |
| `S14` | `audit_log` yazımını kaldır | `EXIT=1` | `Faz31HardeningTest.a3_registrationBurst1000Requests... :: AssertionError: Toplu kayıt patlamasında REGISTRATION_BURST_WARNING kaydı üretilmeli` |
| `S15` | `ALLOW_INSECURE_HTTP_TEST` prod korumasını kaldır | `EXIT=1` | `Faz31HardeningTest.a5_prodEnvRefusesEmptyWeakSecretOrInsecureHttp :: AssertionError: ALLOW_INSECURE_HTTP_TEST prod'da reddedilmeli` |
| `S16` | JWT `exp` denetimini kaldır | `EXIT=1` | `Faz31HardeningTest.a5_jwtRejectsExpiredToken_futureNbf_andAlgNone :: AssertionError: expected:<401 Unauthorized> but was:<200 OK>` |
| `S17` | JWT `alg:none` kabul et | `EXIT=1` | `Faz31HardeningTest.a5_jwtRejectsExpiredToken_futureNbf_andAlgNone :: AssertionError: expected:<200 OK> but was:<401 Unauthorized>` |
| `S18` | `register` hız sınırını kaldır | `EXIT=1` | `Faz31HardeningTest.a3_registrationBurst1000Requests... :: AssertionError: expected:<50> but was:<1000>` |
| `S19` | Reddedilen kayda da ACK dön | `EXIT=1` | `Faz31HardeningTest.a5_rejectedRecordReceivesNoAck... :: AssertionError: Reddedilen kayda ACK dönülmemeli` |
| `B0_M1` | `/v1/audit` admin RBAC kontrolünü kaldır | `EXIT=1` | `Faz4ServerB0Test.incidentsFiltersPagination_auditAdminOnly... :: AssertionError: expected:<403 Forbidden> but was:<200 OK>` |
| `B0_M2` | Mutasyonlarda CSRF kontrolünü kaldır | `EXIT=1` | `Faz4ServerB0Test.incidentsFiltersPagination_auditAdminOnly... :: AssertionError: expected:<403 Forbidden> but was:<200 OK>` |
| `B0_M3` | Girişte TOTP doğrulamasını atla | `EXIT=1` | `Faz4ServerB0Test.loginWithArgon2AndTotp... :: AssertionError: expected:<401 Unauthorized> but was:<200 OK>` |
| `B0_M4` | Başarısız giriş kilitlemesini kaldır | `EXIT=1` | `Faz4ServerB0Test.loginWithArgon2AndTotp... :: AssertionError: expected:<429 Too Many Requests> but was:<200 OK>` |

### 3.3 Panel Mutasyon Tablosu (`P1..P4` — 4 / 4 Yakalandı)

| ID | Kasıtlı Mutasyon | Çıkış | Gerçek Başarısız Test |
|----|------------------|-------|------------------------|
| `P1` | Bayat (`isStale`) mantığını boz (`false`) | `EXIT=1` | `panel.test.tsx > yaşlanma ve BAYAT eşiğini doğru hesaplar :: expected false to be true` |
| `P2` | Güven rozeti simgesini boz (`✓` -> `X`) | `EXIT=1` | `panel.test.tsx > güven rozetini renk + metin + simge ile sunar :: expected 'X' to be '✓'` |
| `P3` | Cihaz ve kişi sayısını birleştir (`Toplam 8`) | `EXIT=1` | `panel.test.tsx > cihaz sayısı ve kişi sayısını KESİNLİKLE ayrı biçimlendirir :: expected 'Toplam 8' to be '3 cihaz, bildirilen toplam 5 kişi'` |
| `P4` | RBAC arayüz korumasını kaldır (`return true`) | `EXIT=1` | `panel.test.tsx > RBAC: viewer durum değiştiremez :: expected true to be false` |

---

## 4. Spesifikasyon – Sunucu – Python Uyum Denetimi
- `docs/golden/golden_vectors.json` (70 vektör): Kotlin `:protocol` **70/70**, bağımsız Python `tools/verify_py/verify_vectors.py` **70/70**, Ktor HTTP `ServerHttpApiTest` **70/70**, canlı Netty HTTP Python sözleşme testi `tools/verify_py/verify_server_contract.py` **70/70** (**0 fark**).
- `tools/seed/seed_synthetic.py` (8 senaryo, 15 imzalı Protokol v1.1 paketi): canlı Ktor sunucusu **15/15 kabul**.
- Yasak ifade taramaları: `AfetMesh=0`, `Kurdish=0`, `ACTION_CALL=0`, `PanelDecisionWords=0`, `TestCryptoInRelease=0`.

---

## 5. Kendi Bulduğumuz ve Düzelttiğimiz Hatalar
1. **SSE Yeniden Bağlanma Fırtınası (`panel/src/App.tsx`):** `EventSource` `useEffect`'i `refreshIncidents`'a (dolayısıyla `selectedId`'ye) bağımlıydı; her olay seçiminde SSE yeniden bağlanıp geçmiş olayları replay ederek onlarca `LIST_INCIDENTS` isteği üretiyordu. `useRef` + 250 ms debounce ile düzeltildi (Playwright E2E yakaladı).
2. **Çıkışta Aktif Sekmenin Sıfırlanmaması (`panel/src/App.tsx`):** `admin` kullanıcı `Denetim Kaydı` sekmesindeyken çıkış yapıp `viewer` ile girince sekme `'audit'` üzerinde kalıp boş ekran gösteriyordu. `handleLogout` içinde `setActiveTab('incidents')` ve `setSelectedId(null)` ile düzeltildi (Playwright E2E yakaladı).
3. **`SightingRecord` Bayt Sırası (`tools/seed/seed_synthetic.py`):** İlk yazışta `age_min` alanı gözlemci konumundan sonra yazıldığı için sunucu 5 sighting kaydını `ERR_DECODE_FAILED` ile reddetti; `PROTOCOL_V1_1.md` Bölüm 4'e göre `sampleCount` hemen arkasına alınarak 15/15 kabul sağlandı.

---

## 6. Doğrulanmayan Varsayımlar ve Riskler
- **Fiziksel Android Cihaz Testi:** BLE Legacy/Extended/Coded PHY, FGS ekran kapalı süreklilik, OEM Doze/pil ölçümü, Keystore/SQLCipher ve `HttpUploadApi` gerçek cihazlarda henüz ölçülmedi (`CİHAZ TESTİ BEKLİYOR`).
- **Üretim Dağıtımı:** `Main.kt` şu an yerel test/demo için `InMemory*` depolarıyla başlar; üretim dağıtımında PostgreSQL/PostGIS (`PostgresRepositories.kt`), KMS `KeyWrapper`, HSM `AckSigner`, Redis `RateLimiter` ve kendi OSM karo sunucusuna bağlanmalıdır.
- **Güven Skoru ve Bayatlama Eşikleri:** 24 saat kayıt olgunluğu, 30 dk bayat eşiği, 250 m gözlemci tutarlılık yarıçapı ve güven ağırlıkları `"başlangıç hipotezi"`dir; gerçek saha tatbikatıyla kalibre edilmelidir.

---

## 7. Bekleyen Kararlar (Seçenekler + Öneri)
1. **Üretimde `Main.kt` DB Bağlantı Profili:** (A) `CANBAGI_DB_URL` verilince otomatik `PostgresRepositories` kullan, (B) ayrı prod launcher. **Öneri:** Seçenek A (tek ikili, env ile Postgres/InMemory seçimi).
2. **Üretim Harita Karoları:** (A) Kurum içi PMTiles/TileServer-GL, (B) harici ticari karo API. **Öneri:** Seçenek A (afet anında dış bağımlılığı ve OSM politika riskini sıfırlar).
3. **Kurumsal Kimlik Sağlayıcı (ADR-015):** (A) Keycloak/OIDC, (B) yerel Argon2id+TOTP sürdürme. **Öneri:** Seçenek A (kurum içi merkezi hesap iptali ve 2FA politikası için).

---

## 8. Sizin Çalıştıracağınız Adımlar (Windows PowerShell)
1. **Docker Compose (PostgreSQL/PostGIS `5433` + Redis `6380`):**
   ```powershell
   cd C:\dev\canbagi
   Copy-Item .env.example .env
   docker compose up -d
   ```
2. **CLI ile Operatör/Admin Kullanıcı Oluşturma (UI'dan kullanıcı yönetimi yoktur):**
   ```powershell
   $env:JAVA_HOME = "D:\AndroidStudio\jbr"
   cd C:\dev\canbagi\android
   .\gradlew.bat :server:run -PmainClass=com.canbagi.server.cli.CreateUserCliKt --args="admin GucluParola!2026 admin"
   ```
3. **Sunucuyu Başlatma (yerel test ortamı):**
   ```powershell
   $env:JAVA_HOME = "D:\AndroidStudio\jbr"
   $env:APP_ENV = "test"
   $env:ALLOW_INSECURE_HTTP_TEST = "true"
   $env:CANBAGI_JWT_SECRET = "yerel-test-icin-en-az-32-karakterlik-gizli-anahtar-0123"
   $env:CANBAGI_SEED_ADMIN_USER = "admin"
   $env:CANBAGI_SEED_ADMIN_PASS = "AdminPass!2026"
   $env:CANBAGI_SEED_ADMIN_TOTP_SECRET = "JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP"
   cd C:\dev\canbagi\android
   .\gradlew.bat :server:run
   ```
4. **Sentetik Veri Yükleme (8 senaryo, tek komut):**
   ```powershell
   cd C:\dev\canbagi
   python tools\seed\seed_synthetic.py http://127.0.0.1:8080
   ```
5. **Yetkili Web Panelini Açma:**
   ```powershell
   cd C:\dev\canbagi\panel
   npm run build
   npm run preview -- --port 4173
   # Tarayıcıdan http://127.0.0.1:4173 adresine gidin (admin / AdminPass!2026 + TOTP)
   ```

---

## 9. Panel Ekran Görüntüleri (Playwright ile Otomatik — `docs/screens/`)
- [01-login.png](screens/01-login.png) — Yetkili Operatör Giriş + RFC 6238 TOTP ekranı
- [02-incidents-light.png](screens/02-incidents-light.png) — Ana ekran bölünmüş görünüm (Açık Tema, MapLibre harita + olay listesi + SSE Bağlı)
- [03-incidents-dark.png](screens/03-incidents-dark.png) — Ana ekran Koyu Tema (WCAG AA kontrast)
- [04-detail-status.png](screens/04-detail-status.png) — Olay ayrıntısı, doğruluk dairesi uyarısı, XSS kaçışlı durum geçmişi
- [05-audit-admin.png](screens/05-audit-admin.png) — Yalnızca Admin rolüne açık Denetim Kaydı tablosu

---

## 10. Güvenmediğim 5 Nokta (Dürüst Öz-Eleştiri)
1. **Panel Bileşen Kapsamı (`App.tsx` / `IncidentMap.tsx`):** Vitest birim kapsamı `panelLogic.ts` (`%97.67`) ve `TrustBadge.tsx` (`%100`) üzerinde çok yüksek olsa da `App.tsx` ve `IncidentMap.tsx` ağırlıklı olarak Playwright E2E ile test edildi; `jsdom` içinde WebGL olmadığı için MapLibre katman boyama (`fill`/`line`) gerçek GPU'lu bir tarayıcıda ayrıca gözle doğrulanmalıdır.
2. **Oturum Yenileme (`/v1/auth/refresh`) Otomasyonu:** Sunucu tarafında `/v1/auth/refresh` ve kısa ömürlü oturum çerezi hazır ve testli olsa da panel istemcisinde 401 sonrası otomatik sessiz refresh yerine doğrudan giriş ekranına yönlendirme yapılmaktadır; uzun nöbetlerde sessiz refresh eklenmelidir.
3. **`Main.kt` Üretim DB Bağlantısı:** `PostgresRepositories.kt` Testcontainers ile tam doğrulandı ancak `Main.kt` varsayılan olarak `InMemory*` depolarıyla açılıyor; üretim dağıtımı öncesi `CANBAGI_DB_URL` algılayıp `PostgresDatabaseFactory`'yi bağlayan kablo eklenmelidir.
4. **Tek Süreçli Bellek İçi SSE & RateLimiter:** `SseEventBus` ve `InMemorySlidingWindowRateLimiter` tek sunucu örneği için uygundur; yatay ölçeklemede Redis Pub/Sub ve Redis sliding-window uygulamasına geçilmelidir.
5. **Fiziksel Cihaz BLE/Pil/GATT Ölçümleri:** Faz 0–3 Android kodu derlenip birim/UI testlerinden geçmiş olsa da gerçek Android telefonlarda (Samsung/Xiaomi/Huawei Doze & BLE yığını) henüz saha ölçümü yapılmamıştır.
