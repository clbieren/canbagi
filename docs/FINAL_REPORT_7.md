# CanBağı — Faz 8: Uçtan Uca Bağlama (Cihazsız) + Simülatör Düzeltmeleri Nihai Raporu (`FINAL_REPORT_7`)

- **Tarih:** 2026-11-28
- **Commit:** `d1f5a15` (Bölüm A+B)
- **Kapsam Donduruldu:** Yeni özellik eklenmedi (kurtarıcı arama, uzaktan komut, otomatik tetikleme, çok atlama demo dışı). Hedef demo: **A telefonu SOS → B telefonu BLE ile yakalar+saklar → B internete bağlanır → sunucuya yükler → panelde görünür**. Fiziksel cihaz bağlı değildir (`CİHAZ TESTİ BEKLİYOR`).

---

## 1. Özet Durum Tablosu

| İş Paketi | Durum | Kanıt / Not |
|-----------|-------|-------------|
| **A1 Cihaz Kayıt İstemcisi + Keystore HMAC İçe Aktarım** | **DERLENDİ+TEST GEÇTİ** (AndroidKeyStore donanım kısmı **CİHAZ BEKLİYOR**) | `DeviceRegistrationClient.kt` + `KeystoreHmacStore.kt` (ADR-010 Öneri A); `device_id` doğrulama, 429/ağ/geçersiz yanıt yönetimi, kayıtsız mod (`TLV 0x05`) |
| **A2 Sunucu URL Ayarı + Cleartext Release Koruması** | **DERLENDİ+TEST GEÇTİ** | `ServerSettingsStore.kt`, `src/main/res/xml/network_security_config.xml` (`false`), `src/debug/res/xml/network_security_config.xml` (localhost/10.0.2.2), `verifyNoCleartextInRelease` Gradle görevi + `README.md` LAN/`adb reverse` kılavuzu |
| **A3 İmzalı ACK Outbox & Gönüllü Yükleme Hattı** | **DERLENDİ+TEST GEÇTİ** (fiziksel BLE tarama **CİHAZ BEKLİYOR**) | `VolunteerPipeline.kt` (`VerifiedOutboxSyncer`, `ServerAckSignatureVerifier`, `VolunteerRelayCoordinator`) + `HttpUploadApi.uploadWithAck`; kalıcı ret tekrar döngüsü yok, ACK'siz outbox temizlenmez |
| **A4 10 Adımlı Uçtan Uca Otomatik Kabul Testi (JVM)** | **DERLENDİ+TEST GEÇTİ** | `EndToEndDemoPipelineTest.phase8_endToEndDemoAcceptance_all10Steps` (gerçek Ktor + `:protocol` + `:core` + `FakeBleAirway`) — 10/10 adım geçti |
| **A5 Demo Modu Arayüzü** | **DERLENDİ+TEST GEÇTİ** (`assembleStandardDebug` APK üretildi) | `MainActivity.kt`: `[TEST MODU — Gerçek 112/AFAD'a gönderim YAPMAZ]`, sunucu/kayıt durumu, outbox sayısı, son yükleme zamanı, debug sunucu URL + Kaydet & Kayıt Ol + Şimdi Yükle |
| **A6 ADR-017 + ADR-010 Güncellemesi** | **DERLENDİ+TEST GEÇTİ** | `docs/DECISIONS.md` güncellendi (ADR-010: uygulandı; ADR-017: kayıt akışı + kayıtsız mod) |
| **B1–B4 Simülatör v2 Düzeltmeleri (`SIM_REPORT_V2.md`)** | **DERLENDİ+TEST GEÇTİ** | `QuantileMath` (`Medyan ≤ P90` her satırda assert), `%0` internet ve `100` afetzede kök neden açıklaması, `hop=1/3` ayrı karşılaştırma, eski v1 `GEÇERSİZ/İYİMSER` etiketi, 5 cümlelik jüri özeti |
| **B5 Panel Üretim Bundle Temizliği (`__canbagiSetZoom`)** | **DERLENDİ+TEST GEÇTİ** | `IncidentMap.tsx` `if (import.meta.env.DEV)` koruması; `panel/dist/assets/*.js` taraması: **`PROD_BUNDLE_SETZOOM_HITS: []`** |

---

## 2. MainActivity Bağlama Denetimi (Önce / Sonra)

| Bileşen | Faz 8 Öncesi | Faz 8 Sonrası |
|---------|--------------|---------------|
| **`INTERNET` İzni & `network_security_config`** | Yoktu | `INTERNET` izni + release `usesCleartextTraffic="false"` + `verifyNoCleartextInRelease` |
| **Cihaz Kaydı (`POST /v1/devices/register`)** | Yoktu | `DeviceRegistrationClient` ilk açılışta & düğmeyle çağrılır; `device_id` doğrulanır |
| **`k_cihaz` Saklama (ADR-010)** | Debug sabit `0x40..` / Release `unwrapBytes` | `AndroidKeystoreHmacStore` (`KeyProtection PURPOSE_SIGN / DIGEST_SHA256`, içe aktarım sonrası ham dizi sıfırlanır) |
| **Gönüllü Yükleme & İmzalı ACK** | `nearbyRecords = emptyList()`, `OutboxSyncWorker` sahte log | `VerifiedOutboxSyncer` + `HttpUploadApi.uploadWithAck` + `ServerAckSignatureVerifier` + kalıcı ret koruması |
| **Demo Durum & Sunucu Ayarı** | Yoktu | Sunucu/kayıt durumu, outbox sayısı, son yükleme, debug sunucu URL alanı, `[TEST MODU]` uyarısı |

---

## 3. A4 Uçtan Uca Kabul Testi Sonucu (`EndToEndDemoPipelineTest`, 10/10 Adım)

1. **Adım 1 (Kayıt):** A ve B `POST /v1/devices/register` ile `201 Created`, `device_id` eşleşti, 32 B `k_cihaz` döndü.
2. **Adım 2 (A SOS Yayın):** A imzalı v1.1 `FullPacket` + `MiniBeacon` üretti ve `FakeBleAirway`'de yayınladı.
3. **Adım 3 (B Yakalama & Saklama):** B yayını yakaladı, kendi anahtarıyla `SightingRecord` imzaladı, `InMemoryMessageStore`'da `"Cihazda Saklandı"` (`uploadedToServer=false`) oldu.
4. **Adım 4 (Gzip Yükleme):** B internet bağlantısıyla gzip `POST /v1/uploads` yaptı (`["accepted", "accepted"]`).
5. **Adım 5 (Sunucu Olay & Gözlem):** `GET /v1/incidents` 1 açık olay (`aranıyor`, `independentObserverCount=1`) ve `GET /v1/incidents/{id}` B'nin gözlem kaydını döndürdü.
6. **Adım 6 (İmzalı ACK & Rozet):** `GET /v1/acks` ECDSA P-256 imzası `EcdsaAckSigner.verifyAck` ile doğrulandı; B rozeti `"Sunucuya İletildi"` (`uploadedToServer=true`) oldu.
7. **Adım 7 (İdempotency):** Aynı zarf tekrar yüklenince `["duplicate", "duplicate"]` döndü; mükerrer olay oluşmadı (`incidents.size == 1`).
8. **Adım 8 (Tombstone):** A'nın `seq=1` `TOMBSTONE:SAFE` paketi olayı `"kapatıldı"` durumuna geçirdi.
9. **Adım 9 (Sahte İmza Reddi):** 1 bayt bozulmuş imzalı paket `"rejected"` döndü ve `/v1/acks` içinde ACK oluşmadı.
10. **Adım 10 (Kayıtsız Mod `TLV 0x05`):** Kayıtsız C cihazı `TLV 0x05` (33 B sıkıştırılmış anahtar) ile kabul edildi ve `"Doğrulanmamış"` / `"kayıtsız"` etiketi aldı.

---

## 4. Test Sayıları, Kapsam, 6 Tek Sorumluluklu Mutasyon ve Yasak Tarama

- **Gradle:** 79 görev `BUILD SUCCESSFUL` (`:protocol:test` 27, `:core:test` 29, `:server:test` 42, `:sim:test` 10, `:app:testStandardDebugUnitTest` 30, `:app:assembleStandardDebug`, `:app:lintStandardDebug`, `:app:verifyNoTestCryptoInRelease`, `:app:verifyNoCleartextInRelease`).
- **Panel:** `npm run build` geçti, `PROD_BUNDLE_SETZOOM_HITS: []`, Vitest `8/8` (axe 0 ihlal).
- **Yasak İfade Taraması:** `AfetMesh`, `Kürtçe`/`Kurdish`, `ACTION_CALL`, test kriptosu release'te, cleartext release'te, koordinat loglama: **0 ihlal**.

### Faz 8 Mutasyon Yakalama Tablosu (6/6 — Her Biri YALNIZCA Kendi Testiyle Yakalandı)
| Mutasyon | Sonuç | Yakalayan Tekil Test / Görev ve Assertion |
|----------|-------|-------------------------------------------|
| `F8_M1_SKIP_DEVICE_ID_CHECK` | `EXIT=1` | **YALNIZCA** `Phase8WiringAndMutationTest.f8_m1_registrationRejectsMismatchedDeviceIdFromServer` (`AssertionError at Phase8WiringAndMutationTest.kt:80`) |
| `F8_M2_ALLOW_IN_MEMORY_K_CIHAZ` | `EXIT=1` | **YALNIZCA** `Phase8WiringAndMutationTest.f8_m2_registrationRefusesNonKeystoreInMemoryHmacStore` (`AssertionError at Phase8WiringAndMutationTest.kt:96`) |
| `F8_M3_SKIP_ACK_SIG_VERIFY` | `EXIT=1` | **YALNIZCA** `Phase8WiringAndMutationTest.f8_m3_outboxRejectsInvalidServerAckSignature` (`AssertionError at Phase8WiringAndMutationTest.kt:114`) |
| `F8_M4_RETRY_PERMANENT_REJECT` | `EXIT=1` | **YALNIZCA** `Phase8WiringAndMutationTest.f8_m4_outboxDoesNotRetryPermanentlyRejectedRecord` (`AssertionError at Phase8WiringAndMutationTest.kt:132`) |
| `F8_M5_PERMIT_CLEARTEXT_IN_RELEASE` | `EXIT=1` | **YALNIZCA** `:app:verifyNoCleartextInRelease` (`Release cleartext guard failed: src\main\AndroidManifest.xml permits cleartext via 'usesCleartextTraffic="true"'`) |
| `F8_M6_CLEAR_OUTBOX_WITHOUT_ACK` | `EXIT=1` | **YALNIZCA** `Phase8WiringAndMutationTest.f8_m6_outboxNotClearedWhenServerAckMissing` (`AssertionError at Phase8WiringAndMutationTest.kt:154`) |

---

## 5. Simülatör v2 Düzeltmeleri ([SIM_REPORT_V2.md](sim/SIM_REPORT_V2.md))

- **B1 (`P90 < Medyan` Hatası):** `size=2` iken `deliveredTimes[size/2]` en büyük elemanı (P100), `((size-1)*0.9).toInt()` ise en küçük elemanı (P0) seçiyordu. Doğrusal enterpolasyonlu `QuantileMath.quantile` ve 30 tohum havuzlaması ile düzeltildi; tüm 19 Tornado satırında `Medyan ≤ P90` assert ile doğrulandı (`b1_quantileMath_medianNeverExceedsP90ForAnySampleSize`). Sağdan sansürleme kuralı rapora eklendi.
- **B2 (`%0` İnternet ve `100` Afetzede):** `%0` internetin `+9 puan` görünmesi ölçüm tanımı farkıydı (`P(insana ulaştı)` vs `P(sunucu)`; sunucu teslimi `%0`); `100` afetzedenin `+3.8 puan` görünmesi `SimV2Runner.kt` içinde yanlışlıkla `maxHop=3` bırakılmasından kaynaklanıyordu (`hop=1` sabitlenince `-0.1 puan` ile temelle örtüştü).
- **B3 (`hop=1/3` & Eski v1 Etiketi):** Orta-gerçekçi senaryo `hop=1` (`%98.7 ± %1.2`) ve `hop=3` (`%100.0 ± %0.0`) olarak ayrıldı; eski `FINAL_REPORT_5` v1 satırı **`GEÇERSİZ/İYİMSER, kullanılmaz`** olarak işaretlendi.
- **B4:** Raporun en başına 5 cümlelik **"Jüri / Başvuru İçin Güvenli Özet"** eklendi.

---

## 6. Kendi Bulduğumuz Hatalar

1. **`SimV2` `size=2` Quantile Hatası:** `deliveredTimes[size/2]` vs `((size-1)*0.9).toInt()` ters sıralama veriyordu; `QuantileMath` ile çözüldü.
2. **`SimV2Runner` 100-Afetzede Karışık Değişken Hatası:** `maxHop=3` sızmıştı; `maxHop=1` sabitlenerek tek-değişkenli duyarlılık düzeltildi.
3. **`IncidentMap.tsx` Cleanup Bloğunda `__canbagiSetZoom` Sızıntısı:** Üretim bundle taraması (`PROD_BUNDLE_SETZOOM_HITS`) `delete window.__canbagiSetZoom` satırının `if (import.meta.env.DEV)` dışında kaldığını yakaladı; düzeltilince `[]` oldu.
4. **`AndroidManifest.xml` Eksik `INTERNET` İzni:** Faz 8 denetimi `INTERNET` izninin eksik olduğunu buldu ve ekledi.

---

## 7. Doğrulanmayan Varsayımlar (Cihaz Bekleyen)

- `AndroidKeystoreHmacStore` gerçek TEE/StrongBox donanımında `KeyProperties.KEY_ALGORITHM_HMAC_SHA256` içe aktarımı (`CİHAZ TESTİ BEKLİYOR`).
- A telefonu BLE yayını → B telefonu gerçek BLE tarama/GATT alımı → `HttpUploadApi` canlı Wi-Fi/USB yüklemesi (`CİHAZ TESTİ BEKLİYOR`).
- `OutboxSyncWorker` Android Doze / OEM arka plan davranışı (`CİHAZ TESTİ BEKLİYOR`).

---

## 8. İlk Telefon Seansı İçin Adım Adım Kontrol Listesi (Sizin Çalıştıracaklarınız)

1. **APK Yolu (Hazır derlendi):**
   - `C:\dev\canbagi\android\app\build\outputs\apk\standard\debug\app-standard-debug.apk`
2. **İki Telefona Kurulum (USB ile sırayla):**
   ```powershell
   adb install -r C:\dev\canbagi\android\app\build\outputs\apk\standard\debug\app-standard-debug.apk
   adb reverse tcp:8080 tcp:8080   # USB bağlı telefon için (güvenlik duvarı gerektirmez)
   ```
   *(Aynı Wi-Fi üzerinden bağlanacaksanız `ipconfig | Select-String "IPv4"` ile dizüstü IP'sini alıp `README.md` içindeki 8080 firewall kuralını ekleyin.)*
3. **Sunucu ve Paneli Başlatma:**
   ```powershell
   # Terminal 1 — Sunucu (yerel test modu)
   $env:JAVA_HOME = "D:\AndroidStudio\jbr"; $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
   $env:ALLOW_INSECURE_HTTP_TEST = "true"
   cd C:\dev\canbagi\android
   .\gradlew.bat :server:run

   # Terminal 2 — Panel
   cd C:\dev\canbagi\panel
   npm run dev
   ```
4. **Ekran Ekran Ne Görmelisiniz:**
   - **Açılış (A & B):** Üst kartta `[TEST MODU — Gerçek 112/AFAD'a gönderim YAPMAZ]`, `sunucu: ulaşılıyor · cihaz: kayıtlı (<6 hane>…)`.
   - **A Telefonu (Afetzede sekmesi):** Kişi sayısı seç → **"Enkazdayım — Yardım Çağrısı Oluştur"** → yeşil `"Koruma Modu Aktif"`, `BLE SOS yayını aktif (TEST)`.
   - **B Telefonu (Gönüllü / Faz 0 Modül 2):** A'nın BLE yayını görülür → outbox sayacı artar (`Cihazda Saklandı`) → **"Şimdi Yükle"** → `"Sunucuya İletildi"`.
   - **Dizüstü Tarayıcı (`http://localhost:5173`):** Panelde yeni açık olay kartı, harita işareti + doğruluk dairesi ve B'nin gözlem kaydı görünür.
5. **Hangi Logları Kaydetmelisiniz:**
   ```powershell
   adb logcat -d -s CanBagiSpike:I CanBagiServer:I > C:\dev\canbagi\docs\phase0\first_phone_session_logcat.txt
   ```
   Ayrıca her iki telefonun Faz 0 **Modül 1 → "CSV Kopyala"** çıktısını `docs/phase0/device_matrix.csv`'ye ekleyin.

---

## 9. Güvenmediğim 5 Nokta

1. **Android Keystore `HmacSHA256` İçe Aktarım Uyumluluğu:** `AndroidKeystoreHmacStore` API 26+ belgelerine göre yazıldı ancak bazı eski OEM cihazlarda (Android 8/9) `KeyStore.SecretKeyEntry` ile dışarıdan ham HMAC anahtarı içe aktarımında kısıtlar görülebilir — ilk telefon seansında mutlaka doğrulanmalıdır.
2. **Gönüllü Sekmesinde Canlı BLE Tarayıcı Bağlantısı:** `VolunteerRelayCoordinator` ve `VerifiedOutboxSyncer` kodlandı ve JVM'de test edildi, ancak fiziksel BLE donanımından gelen ham `ScanRecord` → GATT okuma → `onFullPacketCaptured` köprüsü gerçek iki telefonda henüz çalıştırılmadı (`CİHAZ TESTİ BEKLİYOR`).
3. **`HttpUploadApi.fetchLatestAckFor` Regex Ayrıştırması:** Faz 8'de hafif tutmak için JSON regex kullanıldı; sunucu ACK yanıt biçimi değişirse `kotlinx.serialization` ile tam modele geçmek daha sağlamdır.
4. **Debug `network_security_config.xml` LAN IP'leri:** Android `<domain-config>` yalnızca hostname/sabit IP kabul ettiğinden `192.168.x.x` için telefon testinde en sorunsuz yol `adb reverse tcp:8080 tcp:8080` (`127.0.0.1:8080`) kullanımıdır.
5. **Fiziksel Cihazda Pil & OEM Doze:** Tüm BLE yayın, tarama ve WorkManager yüklemeleri henüz gerçek telefonda ölçülmedi.
