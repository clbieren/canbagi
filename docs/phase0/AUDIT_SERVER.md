# Dürüst Denetim Notu — Faz 3 Sunucu Modülü (`:server`)

- **Durum:** DERLENDİ + TÜM BİRİM, HTTP, TESTCONTAINERS POSTGRES/POSTGIS VE BAĞIMSIZ PYTHON SÖZLEŞME TESTLERİ GEÇTİ.
- **Kapsam Sınırı:** Web panel UI, kenar düğümü, BLE ACK yayılımı, otomatik önceliklendirme/ekip yönlendirme kararı, gerçek AFAD/112 entegrasyonu ve iOS **YAPILMADI** (bilinçli kapsam dışı). Sunucu yalnızca karar destek göstergeleri üretir.

---

## 1. Kapsam ve Tasarım Uyum Tablosu

| Bileşen | Durum | Kanıt |
|---------|-------|-------|
| **B1 OpenAPI 3 (`docs/api/openapi.yaml`)** | uyumlu | `/v1/devices/register`, `/v1/uploads` (gzip), `/v1/acks`, `/v1/incidents`, `/v1/incidents/{id}`, `/v1/incidents/{id}/status` |
| **B2 12 Adımlı Doğrulama Hattı** | uyumlu | `UploadValidationPipeline.kt` — JaCoCo **Dal `%88.69` (149/168)**, **Satır `%97.67` (336/344)** (hedef ≥`%85`) |
| **B3 Kural Tabanlı Güven Skoru** | uyumlu | `TrustScoreEngine.kt` — JaCoCo **Dal `%96.43` (27/28)**, **Satır `%100.00` (48/48)**; eşikler `"başlangıç hipotezi"` olarak `ServerConfig`'de |
| **B4 PostgreSQL + PostGIS + Flyway** | uyumlu (gerçek Docker Testcontainers) | `V1__initial_schema.sql`, `V2__add_incident_indexes_and_2fa.sql`, `PostgresPostGisIntegrationTest` (3/3 geçti, 4.21 s) |
| **B5 Olay Kümeleme** | uyumlu | `PostGisDbscanClusterer` (`ST_ClusterDBSCAN`) == `PureKotlinDbscanClusterer` %100 eşdeğer bölümleme; cihaz/kişi sayısı ayrı; OSM yok |
| **B6 Docker Compose & Ortam** | uyumlu | `docker-compose.yml` (Postgres **5433**, Redis **6380**), `.env.example` (gerçek sır yok), `README.md` PowerShell yönergeleri |
| **B7 70 Altın Vektör + Python Sözleşme Testi** | uyumlu | `ServerHttpApiTest` 70/70 + `tools/verify_py/verify_server_contract.py` canlı Netty HTTP 70/70 (0 fark) |
| **B7 10 Zor Mutasyon (`S1..S10`)** | uyumlu | 10/10 yakalandı (`EXIT=1`) |
| **B8 Android `HttpUploadApi`** | **KODLANDI + JVM MOCK TEST GEÇTİ, CİHAZ TESTİ BEKLİYOR** | `HttpUploadApi.kt`, `HttpUploadApiTest.kt` (gzip, TLS zorunluluğu, üstel geri çekilme 100/200 ms) |

---

## 2. Kalan Kapsanmayan Dalların Kısa Gerekçesi
- `UploadValidationPipeline` (19/168 kapsanmayan dal): savunmacı null kontrolleri ve bazı nadir bileşik hata yolları (ör. mini-beacon `k_cihaz` varken yapısal değil yalnızca HMAC hatası ayrımı).
- `TrustScoreEngine` (1/28 kapsanmayan dal): `observerDiminishingBonuses` listesinin boş yapılandırılması fallback dalı (`?: 1`).

---

## 3. Bilinen Sınırlamalar / Açık Kararlar
- `AesGcmKeyWrapper` ve `EcdsaAckSigner` test/yerel uygulamalarıdır; üretimde KMS/HSM arkasındaki arayüz uygulamalarıyla değiştirilecektir.
- `InMemorySlidingWindowRateLimiter` tek süreç içindir; çoklu sunucu örneğinde `RateLimiter` arayüzüne Redis uygulaması takılacaktır (`docker-compose.yml` Redis 6380 hazırdır).
- `totp_verified` 2FA kontrolü yer tutucu bayrak (`require2faForMutations`) olarak hazırdır; gerçek TOTP kaydı Faz 4/panel ile etkinleştirilecektir.

---

## 4. Faz 3.1 (A1–A6) Sertleştirme ve S1..S19 Mutasyon Kanıtları
- **A1 (Tek Sorumluluklu Testler + S1..S19):** Önceki birleşik `pipeline_observerConsistencyFlag_tombstoneClosure_andRateLimit` testi üç ayrı tek sorumluluklu teste (`observerConsistencyFlag_...`, `tombstoneWithHigherSeq_...`, `deviceRateLimit_...`) bölündü ve `Faz31HardeningTest` eklendi. `S1..S19` (19/19) kasıtlı enjekte edilip gerçek başarısız test adları ve ilk 3 assertion satırı ile yakalandığı kanıtlandı.
- **A3 (Cihaz Kaydı Kötüye Kullanımı):** `/v1/devices/register` için IP + global hız sınırı, 1000 kayıt patlamasında `REGISTRATION_BURST_WARNING` denetim kaydı ve <24s yeni kayıtlı cihazda azaltılmış güven skoru (`40` vs `55`) doğrulandı.
- **A4 (ADR-014 — `unresolved_sightings`):** Tam paketi olmayan Mini-Beacon sighting'leri `unresolved_sightings` tablosunda tutulur; 10.000 sahte beacon-only flood güveni yükseltmez ve olay oluşturmaz; 2 bağımsız gözlemci `"Doğrulanmamış Sinyal"` adayı üretir; aynı gözlemcinin tekrarı sayılmaz; sonradan gelen tam paket `kisa_id` eşleşmesiyle çözer.
- **A5 (Güvenlik Sertleştirmesi):** Kodda gömülü varsayılan JWT sırrı kaldırıldı; `APP_ENV=prod` profilinde eksik/zayıf sır veya `ALLOW_INSECURE_HTTP_TEST=true` sunucuyu başlatmaz; JWT `alg:none`/`exp`/`nbf` sıkı denetimi; PostgreSQL `V3` `audit_log` append-only tetikleyicisi Testcontainers'da `UPDATE` ve `DELETE` reddiyle kanıtlandı; reddedilen kayda ACK dönülmez.


## 5. Faz 4.1 (E3, E4, A1, A4, A5) Güncellemeleri ve Gerçek Anlamsal Mutasyonlar
- **E3 (Boş Olay Hatası):** `IncidentClustering.kt` içinde öksüz tombstone'un yeni olay oluşturması engellendi; mevcut olayı kapatırken son bilinen konum/kişi/pil özetleri korunuyor. `Faz4ServerB0Test.e3_orphanTombstoneDoesNotCreateEmptyIncident_andValidTombstoneClosesExistingPreservingStats` önce kırmızı, düzeltme sonrası yeşil geçti.
- **E4 (Pil Tutarsızlığı):** Olay özet pil alanı `summaryMembers.mapNotNull { it.batteryPercent }.minOrNull()` olarak bilinen üye pillerinin en düşüğüne bağlandı (`null` ise panel `"Bilinmiyor"` gösterir).
- **A1 (Gerçek Anlamsal Mutasyonlar):** `Faz4ServerB0Test` 11 tek sorumluluklu teste bölündü. Gerçek anlamsal mutasyonlar `S1` (her zaman geçerli doğrulayıcı), `S17` (`alg:none` kabulü) ve `S20..S25, S27, S28` (refresh reuse, lockout sıfırlama, CSRF atlama, viewer SSE koordinat sızıntısı, imzasız çerez rolü, sayfalama üst sınırı kaldırma, `/v1/audit` rol kontrolü kaldırma, prod `Secure` çerez kaldırma) tek tek enjekte edilip `EXIT=1` ile yakalandı.
- **A4 (Prod Bağlantısı — Seçenek A):** `Main.kt` `CANBAGI_DB_URL` tanımlıysa otomatik olarak `PostgresDatabaseFactory` + tüm `Postgres*Repository` + `PostGisDbscanClusterer` bağlar. `APP_ENV=prod` profilinde eksik `CANBAGI_DB_URL` veya `CANBAGI_SEED_ADMIN` varlığında başlangıç reddedilir.
- **A5 (KVKK Saklama Süresi — ADR-016):** `RetentionJob.kt` 30 gün anonimleştirme (`geom=NULL`) + 180 gün kapalı kayıt silme + `audit_log` dokunulmazlığı (`UPDATE`/`DELETE` yok) gerçek Docker PostGIS Testcontainers testinde (`retentionJob_anonymizes30dAndDeletes180d_whilePreservingAuditLog`) doğrulandı. Süreler ADR-016'da `"başlangıç hipotezi — hukuki görüş bekliyor"` olarak işaretlendi.


## 6. Faz 4.2 (A3, A4, C1, C2) Güncellemeleri
- **A3 (Olay Güveni Hesap Kuralı — Sabitlendi):** Olay güven seviyesi, olaydaki aktif (veya tümü kapalıysa son) üyeler arasında **en yüksek güven skoruna sahip üyenin** seviyesi/skoru/gerekçeleri olarak türetilir (`IncidentClustering.kt` `representative = summaryMembers.maxBy { it.trustScore }`). Bu kural değiştirilmedi; `low_trust_member_count`, üye bazında `observer_count`/`trust_reasons` ve sighting bazında `target_device_id_prefix` eklenerek panelde şeffaf biçimde gösterildi.
- **A4:** Güven gerekçesi metni `"kayıtlı cihaz ≥24 saat"` / `"yeni kayıtlı cihaz <24 saat"` olarak netleştirildi.
- **C1 (`Faz4ServerB0Test`):** `a1_prodCookiesHaveSecureFlag_andAuditOnlyAdmin` testi 3 ayrı tek sorumluluklu teste (`c1_s28_prodCookiesHaveSecureFlag`, `c1_s27_auditEndpointAllowedOnlyForAdmin`, `c1_s24_forgedUnsignedRoleCookieIgnoredAndRejected`) bölündü.
- **C2 (Gerçek S26 SQL Enjeksiyonu — Docker PostGIS):** `PostgresPostGisIntegrationTest.c2_s26_sqlInjectionPayloadsSafeAcrossAllPostgresQueries` gerçek Postgres üzerinde `' OR '1'='1`, `'; DROP TABLE devices; --`, `UNION SELECT`, `' --` yüklerini tüm depolar üzerinden doğrular; `PostgresDeviceRepository.findByDeviceId` içine kasıtlı SQL birleştirme mutasyonu (`S26`) enjekte edilip yakalandığı kanıtlandı.
