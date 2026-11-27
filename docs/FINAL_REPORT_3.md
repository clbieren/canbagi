# CanBağı — Faz 3 Nihai Rapor (`FINAL_REPORT_3`)

## 1. Yönetici Özeti ve Kapsam
Bu blokta **Bölüm A (Faz 2 kapanışları A1–A3)** ve **Bölüm B (Faz 3 Kotlin/Ktor Sunucu B1–B8)** eksiksiz kodlandı, derlendi ve doğrulandı.
- **Kapsam Dışı Tutulanlar (yapılmadı):** Web panel arayüzü, kenar düğümü, BLE ACK yayılımı, otomatik önceliklendirme/ekip yönlendirme kararı (sunucu yalnızca karar destek göstergeleri üretir), gerçek AFAD/112 entegrasyonu ve iOS.
- **Fiziksel Cihaz Durumu:** Fiziksel Android cihaz bağlı değildir; cihaz gerektiren Android bileşenleri (Faz 0 Modül 1–7, Faz 2 Keystore/SQLCipher/BLE/FGS ve Faz 3 B8 `HttpUploadApi`) **`CİHAZ TESTİ BEKLİYOR`** olarak işaretlenmiştir.

---

## 2. Mimari Kararlar
- **ADR-013 (`docs/DECISIONS.md`):** Sunucu dili ve çatısı **Kotlin / Ktor (`:server`)** olarak onaylandı ve `:protocol` saf Kotlin JVM modülü doğrudan paylaşıldı. Ortak hata (shared-bug) riski 70 altın vektör ve bağımsız Python çözücü + canlı Python HTTP sözleşme testi ile kapatıldı.
- Önceki onaylı kararlar (`ADR-001`..`ADR-012`) korundu.

---

## 3. Bölüm A Kapanış Kanıtları (A1–A3)
- **A1 — Release Kripto Koruması:**
  - `MainActivity.kt`, `ExtendedBleTester.kt` ve `GattSpikeTester.kt` içindeki `JvmEcdsaP256Signer` ve sabit test `deviceKey` kullanımları `android/app/src/debug/.../AppCryptoProvider.kt` kaynak setine taşındı.
  - `android/app/src/release/.../AppCryptoProvider.kt` yalnızca `AndroidPacketSigner` (Android Keystore) ve Keystore-sarılı `k_cihaz` okumasını içerir; test kriptosu yoktur.
  - `:app:verifyNoTestCryptoInRelease` görevi `src/main` ve `src/release` içinde `AesGcmLocationSealer`, `JvmEcdsaP256Signer` ve sabit test `deviceKey` referanslarını yasaklar. Kasıtlı ihlal enjeksiyonuyla kırıldığı kanıtlandı (**`INJECTED_VIOLATION_EXIT=1`**) ve geri alındı.
- **A2 — Compose JVM UI Testleri (`VictimSosComposeUiTest.kt`):**
  - Robolectric 4.14.1 + Compose `createComposeRule()` ile 2 uçtan uca JVM UI testi yazıldı ve **GEÇTİ**:
    1. SOS butonuna basıldığında fake `BleAdvertiser` başlatılıyor; 112 butonuna basıldığında `Intent.ACTION_DIAL` (`tel:112`) oluşuyor ve BLE yayını **DURMUYOR**.
    2. Hem "İptal Et" (`TOMBSTONE:CANCELLED`) hem "Güvendeyim" (`TOMBSTONE:SAFE`) butonları daha yüksek `seq` ile imzalı tombstone paketi üretiyor ve yayını durduruyor.
  - *Not:* Conscrypt'in Türkçe yerel ayar hatası (`wındows`) `testOptions.unitTests.all` içinde `-Duser.language=en -Duser.country=US` ile kalıcı olarak çözüldü.
- **A3 — Python Çapraz Test İlk Koşu + 5 Spesifikasyon Belirsizliği:**
  - `docs/phase0/AUDIT_PROTOCOL.md` içine ilk koşu sonucu (**60/60, 0 fark**; SightingRecord ile **70/70, 0 fark**) ve `docs/PROTOCOL_V1_1.md`'de netleştirilebilecek 5 somut nokta (yinelenen TLV tipi, 0 uzunluklu TLV, 33 B sıkıştırılmış vs X.509 SPKI `device_id`, `int24` sınır değeri, `note` UTF-8/sealed tutarsızlığı) eklendi.

---

## 4. API Sözleşmesi (`docs/api/openapi.yaml`) ve Güvenlik / Gizlilik
- **Uç Noktalar:**
  - `POST /v1/devices/register`: 33 B sıkıştırılmış P-256 açık anahtar + `device_id` sunucu doğrulaması + CSPRNG 32 B `k_cihaz` üretimi + `KeyWrapper` (`AesGcmKeyWrapper`, KMS arayüzlü) ile sarılı saklama + TLS zorunluluğu (`ALLOW_INSECURE_HTTP_TEST` yalnızca yerel testte).
  - `POST /v1/uploads`: `Content-Encoding: gzip` destekli + **gzip bombası korumalı** (`BoundedGzipInputStream`, 413), `(message_id, seq)` / `(kisa_id, seq)` / `(observer, target, age_window)` idempotent, ham bayt saklama + `:protocol` çözümleme, imzalı ACK dönüşü.
  - `GET /v1/acks?since=`: Ayrı sunucu P-256 anahtarıyla (`AckSigner`) imzalı ACK listesi.
  - `GET /v1/incidents`, `GET /v1/incidents/{id}`, `POST /v1/incidents/{id}/status`: JWT + RBAC (`viewer` salt okunur / `403`, `operator`/`admin` durum güncelleme), 2FA yer tutucu (`totp_verified`), her okuma ve değişiklikte `audit_log`.
- **Gizlilik / Sızıntı Koruması:** Hata gövdeleri kripto kahini (oracle) vermez (`ERR_CRYPTO_INVALID`); yanıtlar, loglar ve `audit_log` ham koordinat içermez.

---

## 5. 12 Adımlı Doğrulama Hattı ve Kural Tabanlı Güven Skoru (JaCoCo)
- **Doğrulama Hattı (`UploadValidationPipeline.kt`):** Boyut sınırı, v1.1 kodek çözme, kayıtlı cihaz / TLV `0x05` (`"kayıtsız/düşük güven"`), ECDSA+HMAC, `kisa_id`/`message_id` tutarlılığı, mini-beacon HMAC, mutlak zaman kurma (`ALIM_ZAMANI - age`; cihaz saatine güvenilmez), TTL, `SightingRecord` doğrulama, gözlemci konum tutarlılığı (>250 m -> `"tutarsız"`, konum yoksa bayrak yok), hız sınırlama (`RateLimiter` arayüzlü) ve mock/auto bayrakları.
- **Güven Skoru (`TrustScoreEngine.kt`):** Kural tabanlı, açıklanabilir `reasons` listesi, bağımsız gözlemci azalan getirisi (aynı gözlemci çift sayılmaz), 0–100 kırpma, `Doğrulanmamış / Düşük / Orta / Yüksek` seviyeleri (tüm eşikler `"başlangıç hipotezi"` olarak `ServerConfig`'de).
- **JaCoCo Kapsamı (`:server` — hedef ≥`%85` dal):**
  - `TrustScoreEngine`: **Dal `%96.43` (27/28)**, **Satır `%100.00` (48/48)**
  - `UploadValidationPipeline`: **Dal `%88.69` (149/168)**, **Satır `%97.67` (336/344)**
  - `PureKotlinDbscanClusterer`: **Dal `%95.45` (21/22)**, **Satır `%100.00` (25/25)**

---

## 6. Gerçek Docker Testcontainers PostgreSQL + PostGIS + Flyway Sonuçları
- **Docker Ortamı:** Docker Desktop `29.1.2` aktif; imaj `postgis/postgis:16-3.4-alpine`.
- **Postgres/PostGIS Testleri (ayrı rapor):**
  - Test sınıfı: `PostgresPostGisIntegrationTest`
  - **Toplam:** `3` test — **Geçen:** `3` — **Kalan:** `0` — **Süre:** `4.21 s`
  - Doğrulananlar:
    1. **Flyway sıfırdan kurulum (`V1 + V2`)** + 6 PostgreSQL/PostGIS deposunun (`devices`, `device_keys`, `sos_messages`, `sightings`, `incidents`, `acks`, `audit_log`) tam gidiş-dönüş ve idempotency testi.
    2. **Flyway yükseltme (`V1 -> V2`):** V1 verisi korunarak `operator_users.totp_enabled` ve `rate_limit_events` eklendiği kanıtlandı.
    3. **PostGIS `ST_ClusterDBSCAN` vs Saf Kotlin DBSCAN:** 8 noktalı (3 küme + 1 gürültü) sentetik Ankara veri kümesinde **%100 birebir aynı küme bölümlemesi ve gürültü kümesi** doğrulandı.

---

## 7. Altın Vektörler (70/70 HTTP) ve Bağımsız Python Sözleşme Testi
- **Ktor `testApplication` HTTP (`ServerHttpApiTest`):** `docs/golden/golden_vectors.json` içindeki **70 / 70** vektör (35 geçerli kabul, 35 geçersiz red) HTTP `POST /v1/uploads` üzerinden geçti.
- **Bağımsız Python HTTP Sözleşme Testi (`tools/verify_py/verify_server_contract.py`):**
  - Yalnızca `docs/api/openapi.yaml` ve `docs/PROTOCOL_V1_1.md`'ye dayanarak yazıldı; canlı yerel Netty Ktor sunucusuna karşı (`PythonContractIntegrationTest`) koşuldu:
  - Çıktı: **`PYTHON_CONTRACT_SUMMARY: passed=70 failed=0 total=70 register=201 acks=200 unauth_incidents=401`** (**0 fark**).
- **Bağımsız Python Protokol Çözücü (`tools/verify_py/verify_vectors.py`):** **`passed=70 failed=0 total=70`** (0 fark).

---

## 8. Mutasyon Testleri Tablosu (`S1..S10` — 10 / 10 Yakalandı)

| ID | Kasıtlı Mutasyon | Sonuç | Yakalayan Testler |
|----|------------------|-------|-------------------|
| `S1` | ECDSA imza doğrulamasını atla (`verifier = null`) | **`EXIT=1`** | `ServerHttpApiTest` (altın vektörler), `TrustAndValidationUnitTest` |
| `S2` | `/v1/devices/register` `device_id` eşleşmesini kaldır | **`EXIT=1`** | `ServerHttpApiTest.registerDevice_tlsGuardAndCompressed33BKey` |
| `S3` | TTL kontrolünü kaldır | **`EXIT=1`** | `TrustAndValidationUnitTest.pipeline_timeReconstruction...` |
| `S4` | Gözlemci tutarlılık eşiğini ters çevir (`<` yerine `>`) | **`EXIT=1`** | `TrustAndValidationUnitTest.pipeline_observerConsistencyFlag...` |
| `S5` | Idempotency anahtarını kır (`insertIfAbsent` hep `true`) | **`EXIT=1`** | `ServerHttpApiTest.gzipUpload_idempotency3x...` |
| `S6` | Güven skoru gözlemci tavanını (`maxObserverBonus`) kaldır | **`EXIT=1`** | `TrustAndValidationUnitTest.trustScoreEngine_allFactorsAndLevelsAndCaps` |
| `S7` | Panel durum güncelleme RBAC kontrolünü kaldır | **`EXIT=1`** | `ServerHttpApiTest.incidentsRbac_viewerForbiddenOnMutation...` |
| `S8` | Zaman kurmada cihaz saatini (`createdEpochSecHint`) kullan | **`EXIT=1`** | `TrustAndValidationUnitTest.pipeline_timeReconstruction...` |
| `S9` | Hız sınırlayıcı sayacını etkisizleştir | **`EXIT=1`** | `TrustAndValidationUnitTest.pipeline_observerConsistencyFlag...` |
| `S10` | Tombstone bayrağını yok say (`isTombstone = false`) | **`EXIT=1`** | `TrustAndValidationUnitTest.pipeline_observerConsistencyFlag...` |

---

## 9. Android Gerçek `HttpUploadApi` (B8) ve Yasak İfade Taramaları
- **B8 (`HttpUploadApi.kt` + `HttpUploadApiTest.kt`):** `OutboxUploader` ile çalışan gerçek REST istemcisi (gzip sıkıştırma, üretimde TLS zorunluluğu, 5xx/ağ hatalarında üstel geri çekilmeli yeniden deneme). Yerel `ServerSocket` sahte HTTP sunucusunda birim testle kanıtlandı; **`CİHAZ TESTİ BEKLİYOR`**.
- **Tüm Modüllerin Temiz Doğrulaması (`GRADLE_FULL_EXIT=0`):**
  - `:protocol:test` (28/28, Dal `%84.38`) + `:core:test` (16/16, Dal `%88.59`) + `:server:test` (14/14, Dal `%88.69`/`%96.43`) + `:app:testStandardDebugUnitTest` (24/24, Robolectric Compose UI + `HttpUploadApiTest` dahil)
  - `:app:assembleStandardDebug`, `:app:assembleNflTestDebug`, `:app:assembleStandardRelease` (R8), `:app:verifyNoTestCryptoInRelease`, `:app:lintStandardDebug` (0 hata).
- **Yasak İfade Taramaları:**
  - `AfetMesh`: **0**
  - `ACTION_CALL` (kod/manifest): **0**
  - `CALL_PHONE` (kod/manifest): **0** (yalnızca KDoc'ta "kullanılmaz" açıklaması)
  - `neverForLocation` (`src/main`): **0** (yalnızca KDoc açıklaması + `nflTest` varyantı)
  - Release/main içinde test kriptosu (`JvmEcdsaP256Signer`, `AesGcmLocationSealer`): **0**

---

## 10. Sonraki Adımlar (Faz 4 ve Gerçek Cihaz Testi)
1. **Gerçek Android Cihaz Doğrulaması:** Faz 0 Modül 1–7, Faz 2 Keystore/SQLCipher/BLE ve Faz 3 B8 `HttpUploadApi`'nin gerçek cihazlarda (en az 2–3 farklı OEM) test edilmesi.
2. **Faz 4 — Yetkili Web Paneli (`/panel`):** `docs/api/openapi.yaml` sözleşmesine bağlanan React + TypeScript + MapLibre GL paneli, operatör giriş/2FA akışı ve karar destek olay kartı görünümü.
3. **Üretim Sertleştirme:** `KeyWrapper` ve `AckSigner` için KMS/HSM adaptörleri, `RateLimiter` için Redis (`6380`) adaptörü.
