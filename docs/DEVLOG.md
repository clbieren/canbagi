# Geliştirme Günlüğü (DEVLOG) — CanBağı

Saat damgasız sıra numarasıyla her küçük adımın sonucu, karşılaşılan sorunlar ve kararlar kaydedilir.

---

## Adım 1 — Ortam Doğrulaması ve Modül 1 İlk Derleme
- **Hedef:** JDK, Android SDK, `adb`, Gradle Wrapper doğrulaması ve Modül 1 (`standard` + `nflTest`) derleme/test/lint kontrolü.
- **Sonuç:** GEÇTİ (`assembleStandardDebug`, `assembleNflTestDebug`, `testStandardDebugUnitTest`, `lintStandardDebug` -> `BUILD SUCCESSFUL`).
- **Ortam:**
  - `JAVA_HOME`: `D:\AndroidStudio\jbr` (OpenJDK 21.0.10, `jlink.exe` mevcut)
  - `adb`: 1.0.41 (37.0.0-14910828, `C:\Users\clbie\AppData\Local\Android\Sdk\platform-tools\adb.exe`)
  - Gradle: 8.14, Kotlin 2.0.21, AGP 8.7.3
- **Karşılaşılan Sorunlar ve Kararlar:**
  1. Varsayılan `PATH` içinde `java` ve `adb` yoktu; IntelliJ JBR 21.0.8 `jlink.exe` içermediği için AGP `JdkImageTransform` başarısız oldu; `openjdk-25` Gradle 8.14 ile uyumsuzdu. Android Studio'nun gömülü `D:\AndroidStudio\jbr` (JDK 21.0.10, `jlink.exe` mevcut) kullanılarak sorun çözüldü.
  2. Depo ASCII yola (`C:\dev\canbagi`) taşındığı için `android/gradle.properties` içindeki deneysel `android.overridePathCheck=true` satırı kaldırıldı.
- **Kendini Denetim:**
  - Rapor uyumu: Modül 1 donanım yetenek tarayıcısı ve `standard`/`nflTest` varyant ayrımı ADR-006/ADR-007 ile uyumlu.
  - Yasak kontrolü: `ACTION_CALL`, `CALL_PHONE`, koordinat loglama veya kişisel veri yok (`neverForLocation` yalnızca `nflTest` varyantında).
  - Sınır/cihaz durumu: Modül 1 **DERLENDİ+TEST GEÇTİ, CİHAZDA TEST EDİLMEDİ**.
  - Uyarılar: Yalnızca Gradle 9.0 deprecation notu var; lint hata sayısı 0.

---

## Adım 2 — Faz 1 Saf Kotlin Protokol Modülü (`:protocol`)
- **Hedef:** Android'den bağımsız `:protocol` Gradle modülü; Mini-Beacon (19B yük / Flags dahil 26B <= 31B), Tam Paket (<= 160B), `kisa_id = HMAC-SHA256(k_cihaz, message_id)[0..3]`, `(kisa_id, seq)` geçici anahtarı, `age_min` + mod-256 `seq` taşması, HMAC-SHA256 etiket, ECDSA P-256 imza arayüzü + JVM test imzalayıcısı, `LOCATION_PRIVACY_MODE` ve sınır/saldırı testleri.
- **Sonuç:** GEÇTİ (`:protocol:test` 15 test geçti, `:app:testStandardDebugUnitTest` 3 test geçti, `assembleStandardDebug`, `assembleNflTestDebug`, `lintStandardDebug` -> `BUILD SUCCESSFUL`).
- **Karşılaşılan Sorunlar ve Kararlar:**
  - Mini-Beacon'ı R-03'teki `Flags dahil <= 26 B` hedefine sığdırmak için koordinatlar signed int24 (`1e-4` derece ≈ 11m), pil %5 adımlı 5-bit, HMAC etiketi 4B seçildi -> 19B yük + 7B çerçeve = 26B.
  - ECDSA P-256 imzaları Android API 26+ ve JVM arasında sabit boyut (64B R||S) koruması için DER <-> P1363 dönüştürücüsüyle normalize edildi.
- **Kendini Denetim:**
  - Rapor/ADR uyumu: ADR-004 (`kisa_id`, `(kisa_id, seq)`, `age`), ADR-005 (`LOCATION_PRIVACY_MODE`), R-03 (`<= 26 B` / `<= 31 B`) ile birebir uyumlu.
  - Yasak kontrolü: Kendi kripto yok (standart JCA `HmacSHA256`, `SHA256withECDSA`, `AES/GCM/NoPadding`), JSON ile BLE yok, koordinat loglama yok.
  - Sınır kanıtı: 26B, 31B, 32B, 119B, 160B, 161B, `seq=0/255/256`, `age=0/65535/65536`, `lat/lon ±90/±180` ve taşmaları birim testle kanıtlandı.
  - Denetim notu: `docs/phase0/AUDIT_PROTOCOL.md` yazıldı.

---

## Adım 3 — Faz 0 Modül 2 (Legacy Advertising, Scan Response, `ScanRecord` Ayrıştırıcı)
- **Hedef:** 19B Mini-Beacon Legacy yayını + Scan Response + ham `ScanRecord.bytes` AD ayrıştırıcı (3B `Flags` ve aktif bayt tespiti) + `standard`/`nflTest` karşılaştırma taraması.
- **Sonuç:** GEÇTİ (`:protocol:test`, `:app:testStandardDebugUnitTest`, `assembleStandardDebug`, `assembleNflTestDebug`, `lintStandardDebug` -> `BUILD SUCCESSFUL`).
- **Karşılaşılan Sorunlar ve Kararlar:** Sentetik Faz 0 test anahtarı ve `location=null` kullanılarak hiçbir gerçek koordinat veya kişisel veri üretilmedi; Company ID ve Service UUID `SpikeConfig` üzerinden okundu.
- **Kendini Denetim:**
  - Rapor/ADR uyumu: ADR-003 (yerel BLE API), ADR-006 (`standard` vs `nflTest`), ADR-007 (`BuildConfig`), R-03/R-04 ile uyumlu.
  - Yasak kontrolü: Temiz.
  - Cihaz durumu: **KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, CİHAZDA TEST EDİLMEDİ**.
  - Denetim notu & test kılavuzu: `docs/phase0/AUDIT_MODULE2.md`, `docs/phase0/MANUAL_TESTS_MODULE2.md`.

---

## Adım 4 — Faz 0 Modül 3 (Extended Advertising ve Coded PHY / Long Range)
- **Hedef:** BLE 5.0 Extended Advertising (`LE_1M` ve `LE_CODED`) ile Faz 1 `FullPacketCodec` (`<= 160B`, koordinatsız sentetik TEST paketi) yayını ve `setLegacy(false)` + `PHY_LE_ALL_SUPPORTED` taraması.
- **Sonuç:** GEÇTİ (`:protocol:test`, `:app:testStandardDebugUnitTest`, `assembleStandardDebug`, `assembleNflTestDebug`, `lintStandardDebug` -> `BUILD SUCCESSFUL`).
- **Karşılaşılan Sorunlar ve Kararlar:** Donanım desteği eksik cihazlarda çökme yerine net durum mesajı dönmesi için `ExtendedBleHelper.canUseMode` kapısı eklendi ve birim testle doğrulandı.
- **Kendini Denetim:**
  - Rapor/ADR uyumu: R-05 (Extended/Coded PHY donanım desteği riski), ADR-003, ADR-007 ile uyumlu.
  - Yasak kontrolü: Temiz.
  - Cihaz durumu: **KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, CİHAZDA TEST EDİLMEDİ**.
  - Denetim notu & test kılavuzu: `docs/phase0/AUDIT_MODULE3.md`, `docs/phase0/MANUAL_TESTS_MODULE3.md`.

---

## Adım 5 — Faz 0 Modül 4 (Foreground Service `connectedDevice` ve Ekran Kapalı Süreklilik)
- **Hedef:** `foregroundServiceType="connectedDevice"` ile ekran kapalı BLE yayın/tarama sürekliliği ve nabız/gecikme izleme servisi.
- **Sonuç:** GEÇTİ (`:protocol:test`, `:app:testStandardDebugUnitTest`, `assembleStandardDebug`, `assembleNflTestDebug`, `lintStandardDebug` -> `BUILD SUCCESSFUL`).
- **Karşılaşılan Sorunlar ve Kararlar:** Android 14+ (API 34+) zorunluluğu için `FOREGROUND_SERVICE_CONNECTED_DEVICE` izni ve API 29+ `ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE` çağrısı eklendi; OEM Doze ertelemelerini sayısallaştırmak için `FgsUptimeTracker` yazıldı.
- **Kendini Denetim:**
  - Rapor/ADR uyumu: R-02 (OEM FGS öldürme), R-08 (Android 14+ FGS kısıtları) ile uyumlu.
  - Yasak kontrolü: Temiz.
  - Cihaz durumu: **KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, CİHAZDA TEST EDİLMEDİ**.
  - Denetim notu & test kılavuzu: `docs/phase0/AUDIT_MODULE4.md`, `docs/phase0/MANUAL_TESTS_MODULE4.md`.

---

## Adım 6 — Faz 0 Modül 5 (`PendingIntent` Tabanlı Filtreli Arka Plan Taraması)
- **Hedef:** Donanım filtreli `PendingIntent` arka plan taraması (`PendingScanReceiver`, `PendingIntentScanManager`) ve son uygulamalardan kaydırma / `adb shell am kill` ölçüm kılavuzu.
- **Sonuç:** GEÇTİ (`:protocol:test`, `:app:testStandardDebugUnitTest`, `assembleStandardDebug`, `assembleNflTestDebug`, `lintStandardDebug` -> `BUILD SUCCESSFUL`).
- **Karşılaşılan Sorunlar ve Kararlar:**
  - Android 14+ güvenlik kuralına uyum için explicit component `Intent` + `FLAG_MUTABLE` kullanıldı; `PendingScanReceiver` `exported=false` yapıldı.
  - Adım 5'te yanlışlıkla izlenen `android/.kotlin/errors/` log dosyası git indeksinden çıkarıldı ve `**/.kotlin/` `.gitignore`'a eklendi.
- **Kendini Denetim:**
  - Rapor/ADR uyumu: R-06 (PendingIntent OEM kısıtları, Force stop ayrımı), ADR-003, ADR-007 ile uyumlu.
  - Yasak kontrolü: Temiz.
  - Cihaz durumu: **KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, CİHAZDA TEST EDİLMEDİ**.
  - Denetim notu & test kılavuzu: `docs/phase0/AUDIT_MODULE5.md`, `docs/phase0/MANUAL_TESTS_MODULE5.md`.

---

## Adım 7 — Faz 0 Modül 6 (GATT Bağlantı Başarısı ve Hata 133 / Status 8 Oranı)
- **Hedef:** `BluetoothGattServer` (Faz 1 sentetik <=160B Tam Paket) + 10 denemelik `BluetoothGatt` istemci döngüsü (`autoConnect=false`, `TRANSPORT_LE`, üstel geri çekilme, hata 133/status 8 ve ortalama süre ölçümü).
- **Sonuç:** GEÇTİ (`:protocol:test`, `:app:testStandardDebugUnitTest`, `assembleStandardDebug`, `assembleNflTestDebug`, `lintStandardDebug` -> `BUILD SUCCESSFUL`).
- **Karşılaşılan Sorunlar ve Kararlar:** Android 13+ (API 33+) yeni `onCharacteristicRead` imzası ile eski API 26–32 imzası birlikte desteklendi; her deneme için 10s zaman aşımı ve `close()` temizliği eklendi.
- **Kendini Denetim:**
  - Rapor/ADR uyumu: R-01 (Hata 133/Status 8), ADR-003 (yerel BLE API), ADR-007 ile uyumlu.
  - Yasak kontrolü: Temiz.
  - Cihaz durumu: **KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, CİHAZDA TEST EDİLMEDİ**.
  - Denetim notu & test kılavuzu: `docs/phase0/AUDIT_MODULE6.md`, `docs/phase0/MANUAL_TESTS_MODULE6.md`.

---

## Adım 8 — Faz 0 Modül 7 (Pil Ölçümü) ve Spike UI Kontrol Bağlantısı
- **Hedef:** 1 saatlik ekran kapalı yayın pil ölçümü (`BatteryBenchmarkRecorder`, `BatteryBenchmarkCalculator`) ve `MainActivity.kt` içinde Modül 2–7 için sade test kontrol kartlarının bağlanması.
- **Sonuç:** GEÇTİ (`:protocol:test`, `:app:testStandardDebugUnitTest`, `assembleStandardDebug`, `assembleNflTestDebug`, `lintStandardDebug` -> `BUILD SUCCESSFUL`).
- **Karşılaşılan Sorunlar ve Kararlar:** Ağ durumunu (`WIFI`/`CELL`/`NONE`) okuyabilmek için yalnızca `ACCESS_NETWORK_STATE` izni eklendi; UI süsleme yapılmadı, yalnızca cihaz testlerini çalıştıracak düğmeler ve durum metinleri eklendi.
- **Kendini Denetim:**
  - Rapor/ADR uyumu: R-07 (pil ölçümü ve uçak modu kıyası), kapsam sınırı ("UI süsleme YAPMA") ile uyumlu.
  - Yasak kontrolü: Temiz.
  - Cihaz durumu: **KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, CİHAZDA TEST EDİLMEDİ**.
  - Denetim notu & test kılavuzu: `docs/phase0/AUDIT_MODULE7.md`, `docs/phase0/MANUAL_TESTS_MODULE7.md`.

---

## Adım 9 — Tam Temiz Doğrulama, Yasak İfade Taraması ve Nihai Rapor
- **Hedef:** `clean` derleme (`standard` + `nflTest`), tüm birim testler (`:protocol` + `:app`), `lintStandardDebug`, `AfetMesh` ve yasak ifade taramaları, `RISKS.md` güncellemesi ve `docs/FINAL_REPORT_2026-11-26.md` üretimi.
- **Sonuç:** GEÇTİ (`BUILD SUCCESSFUL`, 28/28 birim test geçti, lint 0 hata, `AfetMesh`=0, `ACTION_CALL`=0, `CALL_PHONE`=0 kod kullanımı, `neverForLocation` yalnızca `nflTest` manifestinde).
- **Karar:** Gerçek cihaz kanıtı olmadan ilerlenmeyecek; cihaz testi bekleyen Faz 0 Modül 1–7 adımları nihai raporda sıralanarak teslim edildi.

---

## Adım 10 — Düzeltme Turu 1 / Ortam Denetimi ve ADR-008, ADR-009, ADR-010
- **Hedef:** Repoda makineye özgü yol kontrolü, `README.md` ortam kurulum belgesi, araç sürüm sapması (Gradle 8.14) ve protokol kararları (ADR-008, ADR-009, ADR-010).
- **Sonuç:** GEÇTİ (izlenen dosyalarda makineye özgü JDK/SDK yolu 0; `README.md` ve `docs/DECISIONS.md` güncellendi).
- **Karar:** Önceki nihai rapordaki "Rapora uyum: UYUMLU" tablosunun hatalı olduğu (tasarım belgesinden sapmaların sapma olarak yazılmadığı) kabul edildi; bu turda sözleşme v1.1'e çekilip denetim baştan dürüstçe yazılacak.

---

## Adım 11 — Düzeltme Turu 1 / Protokol Sözleşmesi v1.1, JaCoCo ve Release Mühür Koruması
- **Hedef:** `docs/PROTOCOL_V1_1.md` sözleşmesi; Tam Pakette `device_id` (8 B), `sealed_key_id` (1 B), isteğe bağlı TLV (`0x01..0x04`, bilinmeyen atlama / bozuk reddi), 200 B tavanı, `createdEpochSecHint` (İPUCU); Mini-Beacon'da `urgency` kaldırılıp `people_count` (4 bit) + `pil` (4 bit %6 adım) + `accuracy_log` (1 B, 1 m–10 km) eklenmesi (20 B yük / 27 B ≤ 31 B); kaba ızgara `0.001°` (~110 m); `AesGcmLocationSealer`'ın yalnızca test kaynak setine taşınması + `verifyNoTestCryptoInRelease` görevi; 500x ECDSA stres testi; `:protocol` JaCoCo entegrasyonu.
- **Sonuç:** GEÇTİ (`:protocol:test`, `:protocol:jacocoTestReport`, `:app:verifyNoTestCryptoInRelease`, `assembleStandardDebug`, `assembleNflTestDebug`, `testStandardDebugUnitTest`, `lintStandardDebug` -> `BUILD SUCCESSFUL`).
- **Karar:** `AesGcmLocationSealer` tamamen `protocol/src/test/kotlin` altına taşındığı için üretim/release kodunda referans edilmesi derleme zamanında imkânsızdır; ayrıca `verifyNoTestCryptoInRelease` Gradle göreviyle ikinci katman koruma sağlanmıştır.

---

## Adım 12 — Düzeltme Turu 1 / Modül 6 GATT İş Parçacığı Yarışı Düzeltmesi
- **Hedef:** Binder thread GATT callback'leri ile ana thread `Handler` zaman aşımı arasındaki yarış koşulunu Android'den bağımsız, tek seri yürütücü üzerinde çalışan `GattBenchmarkCoordinator` sınıfına çıkarıp `attemptToken` ile çift bitirmeyi önlemek ve yarış senaryolarını birim testle kanıtlamak.
- **Sonuç:** GEÇTİ (`GattBenchmarkCoordinatorTest` 4 test geçti — 50 tekrarlı çok-threadli timeout+callback yarışı dahil; `assembleStandardDebug`, `assembleNflTestDebug`, `lintStandardDebug` -> `BUILD SUCCESSFUL`).
- **Karşılaşılan Sorun:** `GattSpikeTester` içinde `connector` ile `coordinator` karşılıklı referansı Kotlin tür çıkarımında döngü hatası verdi; açık tür (`: GattBenchmarkCoordinator`) verilerek çözüldü.

---

## Adım 13 — Düzeltme Turu 1 / Mutasyon Testleri, Dürüst Denetim, Test Envanteri ve Rapor
- **Hedef:** 4 kasıtlı protokol mutasyonu + 1 release sealer ihlali testi, `AUDIT_PROTOCOL.md` yeniden yazımı, `TEST_INVENTORY.md`, tam temiz derleme/test/JaCoCo/lint doğrulaması ve `docs/CORRECTION_REPORT_1.md`.
- **Sonuç:** GEÇTİ (`BUILD SUCCESSFUL`, **35 / 35** birim test geçti [eski 28 -> +7], JaCoCo `:protocol` satır `%79.79` / dal `%58.33`, 5/5 mutasyon yakalandı ve geri alındı, lint 0 hata).
- **Düzeltilen Eski Hata:** İlk rapordaki hatalı "Rapora uyum: UYUMLU" tablosu yerine her satırı kanıtlı ve sapmaları (`ADR-008`, `ADR-009`, `ADR-010`, `ADR-005`) açıkça işaretleyen yeni `AUDIT_PROTOCOL.md` yazıldı.

---

## Adım 14 — Kapanış A1 (%7 Pil), A7 (ADR-010 & TLV 0x05), A2 (Dal Kapsamı ≥%80)
- **Hedef:** Mini-Beacon pil adımını %7 (`round(pct/7.0)`, ADR-011) yapmak, kaba konumda `floor` yuvarlaması, ADR-010'u 2 yollu mimari + TLV `0x05` (33 B sıkıştırılmış P-256) olarak güncellemek ve `:protocol` dal kapsamını ≥%80'e çıkarmak.
- **Sonuç:** GEÇTİ (`:protocol:test` + `:protocol:jacocoTestReport` -> **Dal `%82.95`** [MiniBeaconCodec `%93.5`, FullPacketCodec `%85.3`], **Satır `%98.32`**).

---

## Adım 15 — Kapanış A3 (60 Altın Vektör) ve A4 (Bağımsız Python Çözücü)
- **Hedef:** `docs/golden/golden_vectors.json` (15 geçerli mini-beacon + 15 geçerli tam paket + 30 geçersiz = 60 vektör) + `GoldenVectorsTest` + yalnızca `docs/PROTOCOL_V1_1.md`'ye göre yazılmış bağımsız `tools/verify_py/verify_vectors.py`.
- **Sonuç:** GEÇTİ (`KOTLIN_EXIT=0`, `PYTHON_VERIFY_SUMMARY: passed=60 failed=0 total=60`, `PYTHON_EXIT=0`, fark sayısı = 0).

---

## Adım 16 — Kapanış A5 (Mutasyonlar M6–M14), A6 (Release R8) ve A8 Bölüm A Kapanışı
- **Hedef:** M6–M14 mutasyonlarının koşulması, yakalanmayanlar için test boşluğu kapatılması, `assembleStandardRelease` (R8/ProGuard) doğrulaması ve Bölüm A tam temiz kapanışı.
- **Sonuç:** GEÇTİ (`BUILD SUCCESSFUL`, 144/144 görev).
- **Bulunan ve Kapatılan Test Boşluğu:** M8 (`kisa_id`) ve M9 (`device_id`) ilk koşuda `EXIT=0` döndü (çünkü önceki testler yalnızca bayt bozuyor, HMAC/ECDSA erken patlıyordu). Geçerli HMAC+ECDSA'lı sahte `kisa_id`/`device_id` testi eklendi; yeniden koşuda M8 ve M9 `EXIT=1` ile yakalandı (9/9).
- **Release R8 (A6):** `isMinifyEnabled = true` + `proguard-rules.pro` ile imzasız `assembleStandardRelease` ve `verifyNoTestCryptoInRelease` temiz geçti.
- **Bölüm A Kapanış Özeti:** A1–A8 tamamlandı; Bölüm B (Faz 2)'ye geçilmeye hazır.

---

## Adım 17 — Faz 2 B0 (`SightingRecord` v1 Kanonik İkili Biçimi)
- **Hedef:** `docs/PROTOCOL_V1_1.md` Bölüm 4 + `SightingRecordCodec` (observer_device_id 8 B, `kisa_id+seq` veya `message_id`, RSSI avg/max + örnek sayısı, PHY, opsiyonel gözlemci konumu µ°, `observation_age_min` [mutlak saat yok], ECDSA P-256 64 B imza, imza DIŞINDA `carrier_hop_count` 1 B) + altın vektörler + Python çapraz doğrulama.
- **Sonuç:** GEÇTİ (`:protocol:test` geçti, `PYTHON_VERIFY_SUMMARY: passed=70 failed=0 total=70`, fark = 0). RSSI'dan mesafe hesaplanmaz.

---

## Adım 18 — Faz 2 B1 (`:core` Saf Kotlin Modülü, ≥%80 Dal Kapsamı ve C1–C5 Mutasyonları)
- **Hedef:** Android bağımsız `:core` Gradle modülü (`PowerStateMachine`, `SosLifecycle`, `MessageStore`/`InMemoryMessageStore`, `SightingAggregator`, `OutboxPolicy`), JaCoCo ≥%80 dal kapsamı ve 5 zor mutasyon testi (`C1..C5`).
- **Sonuç:** GEÇTİ (`:core:test` + `:core:jacocoTestReport` -> **Dal `%88.59`**, **Satır `%97.57`**; 5/5 mutasyon yakalandı; 10.000 sahte kimlik flood testi geçti).
- **Denetim Notu:** `docs/phase0/AUDIT_CORE.md`.

---

## Adım 19 — Faz 2 B2–B5 (Soyutlama, Android Keystore/Room+SQLCipher/WorkManager/FGS/GATT, Compose UI ve Nihai Rapor 2)
- **Hedef:** B2 soyut arayüzler + strateji (ADR-012), B3 Android uygulamaları (Keystore ECDSA, Room+SQLCipher + şema dışa aktarımı, `ProtectionModeService`, `ScanFilter` + tek-thread GATT, WorkManager + sahte `UploadApi`, 112 `ACTION_DIAL`), B4 işlevsel Compose Afetzede/Gönüllü ekranları, `SightingRecordCodec` ek dal testleri, tam doğrulama ve `docs/FINAL_REPORT_2.md`.
- **Sonuç:** GEÇTİ (`BUILD SUCCESSFUL`, `assembleStandardDebug`, `assembleNflTestDebug`, `assembleStandardRelease` [R8], `lintStandardDebug` 0 hata, `verifyNoTestCryptoInRelease`, **64/64** birim test geçti, Python **70/70** altın vektör geçti).
- **Karşılaşılan Sorun:** KSP, `ScanRecordParser.kt` KDoc satırındaki `[len][type][data...]` ifadesini referans link sanıp derleme hatası verdi; `` `<len><type><data...>` `` olarak düzeltildi.
- **Denetim Notu & Nihai Rapor:** `docs/phase0/AUDIT_PHASE2.md`, `docs/FINAL_REPORT_2.md`.

---

## Adım 20 — Faz 3 Bölüm A Kapanışları (A1 Release Kripto Koruması, A2 Compose JVM UI Testi, A3 Çapraz Test İlk Koşu + ADR-013)
- **Hedef:** (A1) `MainActivity`, `ExtendedBleTester`, `GattSpikeTester` içindeki `JvmEcdsaP256Signer` ve sabit test `deviceKey` kullanımlarını `src/debug` (`AppCryptoProvider`) kaynak setine taşıyıp `src/release` içinde Android Keystore tabanlı `AppCryptoProvider` sağlamak ve `verifyNoTestCryptoInRelease` korumasını ihlal enjeksiyonuyla kanıtlamak; (A2) Robolectric + Compose JVM UI testi (`VictimSosComposeUiTest`) ile SOS başlatma, 112 `ACTION_DIAL` (yayın durmadan) ve İptal/Güvendeyim imzalı tombstone üretimini doğrulamak; (A3) `AUDIT_PROTOCOL.md`'ye Python ilk koşu çıktısını (0 fark) ve spesifikasyondaki 5 olası belirsizliği eklemek + `ADR-013` (Kotlin/Ktor sunucu).
- **Sonuç:** GEÇTİ (`:app:verifyNoTestCryptoInRelease`, `:app:testStandardDebugUnitTest` 22/22, `assembleStandardDebug`, `assembleNflTestDebug`, `assembleStandardRelease` [R8], `lintStandardDebug` -> `BUILD SUCCESSFUL`). İhlal enjeksiyonu (`JvmEcdsaP256Signer` -> `src/release`) `INJECTED_VIOLATION_EXIT=1` ile kırıldığı kanıtlanıp geri alındı.
- **Karşılaşılan Sorun:** Robolectric Conscrypt yerel kütüphane yüklemesi Türkçe yerel ayarda `"Windows".toLowerCase()` -> `"wındows"` ürettiği için `UnsatisfiedLinkError` verdi; `testOptions.unitTests.all` içine `-Duser.language=en -Duser.country=US` eklenerek çözüldü.
- **Kendini Denetim:** Rapor/ADR uyumlu; yasak kontrolü temiz (`ACTION_CALL`/`CALL_PHONE` yok, release'te test kriptosu yok); Bölüm A tamamen kapatıldı.

---

## Adım 21 — Faz 3 B1–B7 (`:server` Kotlin/Ktor, OpenAPI 3, 12 Adımlı Doğrulama, Güven Skoru, PostGIS/Flyway, 70 Altın Vektör HTTP, 10 Mutasyon, Python Sözleşme Testi)
- **Hedef:** `docs/api/openapi.yaml` sözleşmesi, `:server` Ktor modülü (`UploadValidationPipeline`, `TrustScoreEngine`, `JwtAuth`/RBAC, `PostgresRepositories`, `PostGisDbscanClusterer`, `PureKotlinDbscanClusterer`, Flyway `V1`/`V2`), `docker-compose.yml` (5433/6380), `.env.example`, 70 altın vektör HTTP testi, gerçek Docker Testcontainers PostgreSQL/PostGIS testleri, ≥%85 dal kapsamı, 10 zor mutasyon (`S1..S10`) ve canlı sunucuya karşı bağımsız Python HTTP sözleşme testi.
- **Sonuç:** GEÇTİ (`:server:test` 14/14, `PostgresPostGisIntegrationTest` 3/3 [4.21 s], `TrustScoreEngine` Dal `%96.43` / `UploadValidationPipeline` Dal `%88.69`, 10/10 mutasyon `EXIT=1`, `PYTHON_CONTRACT_SUMMARY: passed=70 failed=0 total=70`).
- **Karşılaşılan Sorun:** Docker Desktop 29.1.2, Testcontainers 1.20.4'ün varsayılan Docker API 1.32 isteğini reddetti; `server/build.gradle.kts` içinde `-Dapi.version=1.44` / `DOCKER_API_VERSION=1.44` eklenerek çözüldü.

---

## Adım 22 — Faz 3 B8 (Android `HttpUploadApi`) ve B9 Tam Doğrulama + `FINAL_REPORT_3.md`
- **Hedef:** Gerçek Android `HttpUploadApi` (gzip + TLS zorunluluğu + üstel geri çekilmeli yeniden deneme) + `HttpUploadApiTest` + `README.md` Docker/PowerShell yönergeleri + 4 modülde tam doğrulama + `docs/phase0/AUDIT_SERVER.md` + `docs/FINAL_REPORT_3.md`.
- **Sonuç:** GEÇTİ (`GRADLE_FULL_EXIT=0`, 82/82 birim/UI/entegrasyon testi, `lintStandardDebug` 0 hata, `verifyNoTestCryptoInRelease` geçti, `PYTHON_VECTORS_EXIT=0` 70/70, yasak taramalar 0).
- **Cihaz Durumu:** `HttpUploadApi` ve tüm Android donanım/BLE/Keystore bileşenleri **`CİHAZ TESTİ BEKLİYOR`**.

---

## Adım 23 — Faz 3.1 Bölüm A Kapanışı (A1 S1..S19 Kanıtlı Mutasyonlar, A2 Test Envanteri, A3 Kayıt Kötüye Kullanımı, A4 ADR-014 `unresolved_sightings`, A5 Güvenlik Sertleştirmesi, A6 Doğrulama)
- **Hedef:** Birleşik sunucu testini tek sorumluluklu testlere bölüp S1..S19'u gerçek başarısız test adları ve ilk 3 assertion satırıyla kanıtlamak; `TEST_INVENTORY.md` + Faz 3 B7 senaryo eşleştirmesi; `/v1/devices/register` IP+global hız sınırı, 1000 kayıt patlamasında `REGISTRATION_BURST_WARNING` ve <24s kayıtlı cihazda azaltılmış güven skoru; ADR-014 `unresolved_sightings` + 2 bağımsız gözlemci adayı + 10.000 beacon-only flood; `APP_ENV=prod` sır/TLS başlangıç kilidi, strict JWT `exp`/`nbf`/`alg:none`, PostgreSQL `V3` `audit_log` append-only tetikleyicisi, reddedilen kayda ACK dönmeme.
- **Sonuç:** GEÇTİ (`:server:test` 25/25, Testcontainers PostGIS V3 `audit_log` `UPDATE`/`DELETE` reddi geçti, S1..S19 **19/19** yakalandı, tüm 4 modül temiz derleme/test/lint geçti).
- **Kendini Denetim:** Bölüm A eksiksiz kapatıldı; Bölüm B (Faz 4 Yetkili Web Paneli)'ye geçilmeye hazır.

---

## Adım 24 — Faz 4 B0 (Sunucu Auth/Argon2id/TOTP/CSRF/SSE/Audit/Filtreler + 4 B0 Mutasyonu)
- **Hedef:** `docs/api/openapi.yaml` güncellemesi, BouncyCastle Argon2id + `dev.samstevens.totp` RFC 6238 TOTP girişi, `HttpOnly; SameSite=Strict` çerez, CSRF koruması, kilitleme, `GET /v1/stream` (SSE `?since=`), `GET /v1/audit` (yalnız admin), `GET /v1/incidents` filtre/sayfalama, `CreateUserCli`, sıkı CSP/güvenlik başlıkları ve 4 B0 mutasyon testi.
- **Sonuç:** GEÇTİ (`:server:test` 27/27, `B0_M1..B0_M4` 4/4 `EXIT=1` yakalandı).

---

## Adım 25 — Faz 4 B1–B6 (Yetkili Web Paneli `/panel`, `/tools/seed`, Vitest + axe, Playwright E2E + Ekran Görüntüleri, `FINAL_REPORT_4.md`)
- **Hedef:** React+TS strict+Vite+MapLibre GL paneli, sentetik veri üretici (`/tools/seed/seed_synthetic.py`, 8 senaryo), Vitest+Testing Library+axe-core (0 ihlal), 4 panel mutasyonu (`P1..P4`), canlı Ktor+Vite Playwright E2E testi ve `docs/screens/` ekran görüntüleri + yasak taramalar + `docs/FINAL_REPORT_4.md`.
- **Sonuç:** GEÇTİ (`npm run build` 0 hata, `npm run lint` 0 uyarı/0 hata, Vitest 5/5 + axe 0 ihlal, `P1..P4` 4/4 `EXIT=1`, `SEED_SUMMARY: sent=15 accepted=15 rejected=0`, Playwright E2E 1/1 `2.5s`, 5 ekran görüntüsü üretildi, yasak taramalar 0).
- **Playwright ile Bulunan ve Düzeltilen 2 Gerçek Hata:** (1) `App.tsx` SSE `useEffect` bağımlılık dizisi yüzünden her seçimde yeniden bağlanıp geçmiş olayları replay ediyordu -> `useRef` + 250 ms debounce ile düzeltildi; (2) `handleLogout` aktif sekmeyi sıfırlamadığı için `admin` çıkışından sonra `viewer` girişinde boş sekme açılıyordu -> `setActiveTab('incidents')` ile düzeltildi.


---

## Faz 4.1 Bölüm A (E1–E7 + A1–A6) — Kapanış ve Doğrulama

- **E3 Kök Neden Analizi (Önceki 7 Boş Kapalı Olay):**
  1. `IncidentClustering.kt` önceki sürümde bir tombstone kaydının ilişkili aktif SOS'u olmasa bile `activeCount=0, people=0` kapalı olay üretmesine izin veriyordu.
  2. Windows'ta `cmd /c server.bat` ile başlatılan Ktor süreçleri önceki Playwright koşularından sonra port 8080'de öksüz `java.exe` olarak kalmış ve birden fazla seed + test koşusunun kayıtlarını bellekte biriktirmişti.
  3. Her iki kök neden giderildi: `IncidentClustering.kt` öksüz tombstone'u yok sayar, mevcut olayı kapatırken istatistikleri korur; `run_e2e_stack.py` her paket öncesi/sonrası port 8080 süreç ağacını `taskkill /F /T` ile temizler.
- **E1, E2, E4, E5, E6, E7:** Harita 60vh/min 480px yapıldı, radyo bindirmesi `<details>` alternatif listeye taşındı, karo hatası uyarısı ve ölçek çubuğu + doğruluk dairesi göstergesi eklendi; `preserveDrawingBuffer: true` + SwiftShader WebGL ile `bluePixels=1238` piksel doğrulaması ve `02-map-closeup-light.png` görsel incelemesi geçti; pil tutarsızlığı en düşük bilinen üye piline bağlandı; 8 temiz 1440x900 ekran görüntüsü üretildi.
- **A1–A6:** `:server` 37/37 test (Docker Testcontainers PostGIS 4/4 dahil), gerçek anlamsal mutasyonlar (`S1`, `S17`, `S20..S25`, `S27`, `S28`), `/panel` 7/7 Vitest + axe 0 ihlal + `P5..P10` 6/6 mutasyon, 7/7 izole Playwright E2E, `ADR-015` (ertelendi) + `ADR-016` (KVKK saklama süresi — hukuki görüş bekliyor), `Main.kt` Seçenek A otomatik Postgres/PostGIS bağlantısı ve `RetentionJob` tamamlandı.
- **Öz-Denetim:** Kapsam dışı öğeye dokunulmadı; yasak terim/izin yok; otomatik önceliklendirme/ekip yönlendirme yok; gerçek kişi verisi yok.


---

## Faz 5–7 Bölüm B (B1, B2, B3) + `FINAL_REPORT_5.md`

- **B1.0 + B1.1 (`0054ca9`):** `docs/SYNC_V1.md`, `:core` `SyncCodec`/`SyncEngine` (JaCoCo dal `%87.0`, satır `%99.0`), `docs/golden/sync_vectors.json`, bağımsız `tools/verify_py/verify_sync.py` (`5/5`, 0 fark), 8/8 mutasyon (`SYNC_M1..SYNC_M8`) yakalandı.
- **B1.2 (`f30cc4e`):** `:sim` (`tools/sim`) ayrık-zaman benzetimcisi, 30 tohum (Ort ± %95 CI), 15 `(p, r)` analitik Poisson doğrulaması (`< %5` bağıl hata), ACK açık/kapalı (~5.9x aktarım tasarrufu), 10.000 sahte flood (`9.840` ret), `docs/sim/sim_results.csv` ve `docs/sim/SIM_REPORT.md` üretildi.
- **B2 + B3 (`bdbe435`):** `AutoTriggerMachine` (42 sentetik iz, `trigger=auto`, 30–60 sn iptal edilebilir geri sayım) + `SensorBatchingAdapter` (`CİHAZ TESTİ BEKLİYOR`), `SearchEngine` (medyan+EMA, histerezis, ızgara ısı haritası; ASLA mesafe/koordinat üretmez), `docs/COMMAND_V1.md` + `CommandPacketCodec` + `OfflineCommandVerifier` + `verify_command.py` (`5/5`, 0 fark) + 4/4 mutasyon (`CMD_M1..CMD_M4`) + sunucu `GET /v1/responder/cert` (operator/admin + `audit_log`) + `GattCommandExecutor` (`CİHAZ TESTİ BEKLİYOR`).
- **Kapanış:** Tüm Gradle modülleri (`:protocol`, `:core`, `:server`, `:sim`, `:app:lintStandardDebug`, `:app:verifyNoTestCryptoInRelease`) ve `/panel` (`build` + `vitest`) yeşil; `docs/FINAL_REPORT_5.md` yazıldı.


---

## Faz 4.2 + Simülatör v2 + Test Hijyeni (`fcc43bb`, `2169753`, `a4a763a`) — Kapanış

- **Bölüm A (`fcc43bb`):** Harita `ResizeObserver` + `min-width: 0` ile tam genişlik (`1440x900`: `1000 vs 998 px`, `1024x768`: `584 vs 582 px`), her zoom'da görünür `≥14 px` işaret + gerçek metre doğruluk dairesi + `fitBounds` (`15..18`), 3 zoom WebGL piksel doğrulaması (`3km=1414`, `500m=1144`, `100m=37840`), olay güveni türetim kuralı + üye kırılımı + hedef cihazlı sighting, `"Kayıtsız cihaz"`, `"≥24 saat"`, gerçekçi seed ve sentetik alt bilgi tamamlandı.
- **Bölüm B (`2169753`):** `docs/sim/DETECTION_MODEL.md`, `SimV2.kt`, `SimV2Runner.kt`, `SimV2Test.kt`, `docs/sim/SIM_REPORT_V2.md` + `sim_v2_results.csv` (30 tohum, 24s ufuk, Ort ± %95 CI, Tornado + 3 ısı tablosu + kırılma analizi `< %50`; eski v1 `%99.5` -> pilot temel `%68.3 ± %5.9`, ağır enkaz `%1.3 ± %1.2`), `SIM_M1..SIM_M5` 5/5 mutasyon yakalandı; `Ta/Ts` tam kat faz kilitlenmesi keşfedilip belgelendi.
- **Bölüm C (`a4a763a`):** Mega testler tek sorumluluklu testlere bölündü (`CMD_M1..M6`, `S24/S27/S28` 1-e-1 yakalandı), gerçek Docker Postgres üzerinde `S26` SQL enjeksiyonu yakalandı, `sync_vectors.json` (30/30) ve `command_vectors.json` (30/30) bağımsız Python doğrulayıcılarıyla 0 farkla geçti, `AUDIT_CORE/SERVER/PANEL.md` ve `TEST_INVENTORY.md` güncellendi.
- **Bölüm D:** Yasak ifade taraması temiz (kod/manifestte 0 ihlal), `docs/FINAL_REPORT_6.md` yazıldı.


---

## Faz 8 — Uçtan Uca Bağlama (Cihazsız) + Simülatör Düzeltmeleri + `FINAL_REPORT_7.md`

- **MainActivity Denetimi (Önce -> Sonra):** Öncesinde `INTERNET` izni, `network_security_config`, `POST /v1/devices/register` istemcisi, Keystore HMAC içe aktarımı, imzalı ACK doğrulamalı outbox ve demo durum satırı eksikti. Faz 8'de (`d1f5a15`) `DeviceRegistrationClient`, `AndroidKeystoreHmacStore` (ADR-010 uygulandı), `ServerSettingsStore`, `verifyNoCleartextInRelease`, `VerifiedOutboxSyncer`, `VolunteerRelayCoordinator`, `HttpUploadApi.uploadWithAck`, `MainActivity` demo durum arayüzü, `ADR-017` ve 10 adımlı `EndToEndDemoPipelineTest` tamamlandı.
- **Simülatör v2 & Panel B1–B5:** `QuantileMath` ile `Medyan ≤ P90` hatası düzeltildi; `%0` internet (ölçüm farkı) ve `100` afetzede (`maxHop=3` sızıntısı) açıklandı/düzeltildi; `hop=1/3` ayrı koşuldu; eski v1 `GEÇERSİZ/İYİMSER` işaretlendi; 5 cümlelik jüri özeti eklendi; `window.__canbagiSetZoom` `import.meta.env.DEV` içine alındı (`PROD_BUNDLE_SETZOOM_HITS: []`).
- **Mutasyon & Doğrulama:** 79 Gradle görevi `BUILD SUCCESSFUL`, `F8_M1..F8_M6` 6/6 tekil testle yakalandı (`EXIT=1`), `docs/FINAL_REPORT_7.md` yazıldı.

---

## 2026-11-28 — Faz 9: Telefon Seansı Hazırlığı (Cihazsız Son Blok)

### Bölüm A — Gerçek Yol Kablolama Denetimi (Önce / Sonra)
| Zincir Halkası | Faz 8 Sonu (Önce) | Faz 9 Sonu (Sonra) |
|---|---|---|
| `MainActivity` → `LocalStore` | Anonim `InMemoryMessageStore` sarmalayıcısı | `AppLocalStoreProvider` → `RoomSqlCipherLocalStore` (`CanBagiDatabase.openEncrypted`) |
| `MainActivity` → `ProtectionModeService` | Başlat/durdur vardı; süreç ölümü uyarısı yoktu | `ProtectionDesiredStore` + `ProtectionWatchdog` ("Koruma Modu durdu" + tek dokunuşla yeniden başlatma; `BOOT_COMPLETED` yok) |
| `AndroidBleScanner` → `SightingAggregator` → `LocalStore` | `AndroidBleScanner` hiç bağlanmamıştı | `AndroidBleScanner` + `AndroidGattClientTransport` + `VolunteerCapturePipeline` (son-5 RSSI debounce, GATT tam paket, başarısızsa ADR-014 `(kisa_id, seq)` çözümsüz kayıt) |
| `OutboxSyncWorker` | `"fake UploadApi — Faz 3 bekliyor"` logluyordu | Gerçek `RoomSqlCipherLocalStore` + `HttpUploadApi` + `VerifiedOutboxSyncer` |
| `FakeInMemoryUploadApi` | `src/main` içindeydi | `src/main`'den kaldırıldı (sahteler yalnızca `src/test` altında) |
| `BlePermissions` | Sabit `Build.VERSION.SDK_INT`, eski/yeni matris testleri eksik | API 26, 29, 30, 31, 33, 34, 35 matrisi + `PermissionMatrixTest` |

- **Bölüm B (`dba0883`):** 7 adımlı Türkçe kurulum sihirbazı (`OnboardingWizardScreen`), KVKK `"TASLAK: hukuki görüş bekliyor"` açık rıza kapısı (rızasız SOS/yükleme kapalı, yalnızca 112 çalışır; rıza geri çekilince yayın durur), `Build.MANUFACTURER` OEM pil rehberi ve Compose JVM testleri.
- **Bölüm C (`f776556`):** Tüm Android log etiketleri `CANBAGI` olarak tekleştirildi; 5 MB halka tamponlu, koordinat filtreli `SessionRecorder`, `FileProvider` + tek dokunuşla `.txt` Seans Raporu paylaşımı ve birim testleri.
- **Bölüm D (`1341ac3`):** `tools/session/{kontrol,kur,baslat,log,temizle}.ps1` (Parser 0 hata + `-WhatIf` kuru koşu tamam) + 1 sayfalık `docs/SESSION_GUIDE.md` + `device_matrix.csv` sütun eşlemesi.
- **Bölüm E:** 6/6 tek sorumluluklu mutasyon (`F9_M1`–`F9_M6`) yakalandı; tüm Gradle + `/panel` testleri, release korumaları, lint ve yasaklı ifade taramaları (0 ihlal) geçti.

---

## 2026-11-28 — Faz 9.1 (10 Görev — Denetim, Hata Düzeltme ve Seans Sertleştirme)
- **Görev 1:** `docs/SESSION_GUIDE.md` güncellendi: S1–S5 internetsiz + uçak modu + BT açık + `adb reverse` kapalı; S6 için iki yol (Wi-Fi/LAN IP vs USB+`adb reverse`); pil ölçümü kuralları (USB/şarj yasak, uçak modu ayrı satırlar); 8 maddelik sorun giderme tablosu (`onStartFailure` 1–5 kodları dahil); `rapor_<A|B>_<model>_<senaryo aralığı>.txt` dışa aktarma kuralı. `AdvertiseFailureCodes` + `AndroidBleTransports.onStartFailure` loglaması + `AdvertiseFailureCodesTest` eklendi.
- **Görev 2:** `tools/session/kur.ps1` varsayılan olarak `adb reverse` kurmayacak şekilde güncellendi (`-Reverse` anahtarı eklendi); `tools/session/temizle.ps1` bağlı cihazlarda `adb reverse --remove-all` çalıştırır. Tüm 5 `.ps1` betiği PowerShell Parser (`parseErrors=0`) ve `-WhatIf` kuru koşusu ile doğrulandı.
- **Görev 3:** Robolectric NATIVE (`1080x2400`, açık tema) ile 10 Compose ekran görüntüsü (`a_wizard_consent.png` .. `j_session_report.png`) `docs/screens/android/` altına üretildi; `AndroidScreenshotsTest` (10/10) ve ortak `SessionReportSection` bileşeni eklendi.
- **Görev 4:** `docs/phase0/AUDIT_SOS_LOCATION.md` yazıldı. 3 açık hata düzeltildi: konumsuz SOS'ta kullanıcıya `"Konum alınamadı"` uyarısı, `(0.0, 0.0)` Null Island koruması ve `fixAgeSeconds > 300s` eski konum işaretlemesi (`SosLocationAuditTest`, 4/4). Tasarım kararları (gerçek `LocationManager` vs Fused, protokol v1.2 `fix_age` TLV) `KARAR BEKLİYOR` olarak listelendi.
- **Görev 5:** `docs/phase0/AUDIT_SOS_SCREEN_POWER.md` yazıldı. `SosScreenPowerPolicy` (`keepScreenOn=false`, `ongoing=true`, `autoCancel=false`, `VISIBILITY_PUBLIC`, `FOREGROUND_SERVICE_IMMEDIATE`) `ProtectionModeService`'e bağlandı; `power_saving_tip` ekranı kapatma önerisiyle güncellendi (`SosScreenPowerAuditTest`, 3/3). Otomatik parlaklık düşürme ve kilit ekranı aktivitesi `KARAR BEKLİYOR` olarak listelendi.
- **Görev 6:** `docs/DECISIONS.md` içine **ADR-018: Acil Durum Rızası** eklendi (`HUKUKİ GÖRÜŞ BEKLİYOR · KARAR BEKLİYOR`; uygulama/kod yazılmadı).
- **Görev 7:** Koyu tema WCAG AA kontrast hatası (`CanBagiPalette` ile açık/koyu tema ≥4.5:1) ve ekran döndürme/süreç yeniden oluşturmada SOS UI durumu kaybı (`SharedPrefsSosUiStateStore`) düzeltildi. `%200` yazı boyutu, WCAG AA, TalkBack odak sırası ve durum kalıcılığı `AccessibilityAndResilienceComposeTest` (4/4) ile doğrulandı.
- **Görev 8:** `UserErrorMessages.kt` (9 hata yolu; ≤120 karakter, teknik jargonsuz, "ne yapmalıyım" eylemli), `docs/phase0/ERROR_MESSAGES.md` tablosu ve `ErrorPathsAndMessagesTest` (3/3) eklendi.
- **Görev 9 & 10:** `DEVLOG.md` yinelenen Faz 4.2 bölümü tek bölüme indirildi; `FINAL_REPORT_8.md` tam test sayıları (199 toplam, `FINAL_REPORT_7`'ye göre +53), G4/G5/G7/G8 hata tablosu, doğrulanmayan varsayımlar, güvenmediğimiz 5 nokta, tasarım kararı bekleyen maddeler ve 5/5 yeni mutasyon (`F91_M1`–`F91_M5`) ile tamamlandı. Tüm Gradle (79 görev), `/panel` (build + 8/8 Vitest), yasak tarama (0 ihlal) ve 5 `.ps1` Parser (`parseErrors=0`) doğrulamaları geçti.

---

## 2026-11-28 — Faz 9.2 (7 Görev — Gerçek Konum, Eski Konum Yarıçapı, Panik Arayüzü, Güç/Protokol Denetimi)
- **Görev 1:** `PassiveNoOpLocationSource` yerine GMS'siz `AndroidLocationSource` (`AndroidLocationManagerGateway` + `LocationProviderGateway`) eklendi ve `MainActivity`'ye bağlandı. GPS/NETWORK/PASSIVE en iyi son bilinen seçim, `fix_age`, 2 dk eşiği + 10 sn arka plan taze konum, SOS aktifken `seq+1` güncelleme (1 dk / 5 dk / pil kademesi sınırı), izin yok/servis kapalı konumsuz yayın, `isMock` yerel uyarı, `(0,0)`/NaN/aralık dışı reddi (`AndroidLocationSourceTest`, 7/7).
- **Görev 2:** `LocationAccuracyExpander` (`LocationAccuracyConfig`, varsayılan `0.8 m/sn` "başlangıç hipotezi", alt sınır ham doğruluk, üst sınır `5000 m`, bilinmeyen `fix_age` için son bilinen 5 dk varsayımı) eklendi ve `VictimSosController`'a bağlandı; `docs/PROTOCOL_V1_1.md` istemci davranışı notu eklendi (protokol baytları değişmedi). `StaleLocationRadiusTest` (5/5) eklendi.
- **Görev 3:** Afetzede ve Gönüllü ekranlarından ham enum (`ACTIVE`, `IDLE`, `seq=`) ve teknik jargon (`BLE`) kaldırıldı; tüm durum metinleri `strings.xml` Türkçe oldu ("Yardım çağrınız yayınlanıyor", her zaman görünür simgeli konum satırı, çağrı süresi + son yayın + pil, 112/uçak modu uyarılı güç önerisi, İptal/Güvendeyim için tek onay penceresi). `VictimScreenPanicUiTest` (2/2) eklendi; `ERROR_MESSAGES.md` güncellendi.
- **Görev 4:** `SosScreenPowerAuditTest` gerçek davranış testleriyle güçlendirildi: `src/main` kaynak taraması (`g4a`), Robolectric `MainActivity` pencere `FLAG_KEEP_SCREEN_ON == 0` (`g4b`), Robolectric `ProtectionModeService` gerçek `Notification` + `NotificationChannel` (`g4c`). `MainActivity` `FLAG_KEEP_SCREEN_ON` mutasyonu hem `g4b` (`expected:<0> but was:<128>`) hem `g4a` tarafından yakalandı.
- **Görev 5:** `:protocol` 27 vs 37 farkı `git log --stat -- android/protocol` ile incelendi: son değişiklik `a4a763a` (Faz 4.2 C, `CommandPacketCodecTest` bölünmesi); Faz 8/9/9.1'de protokole dokunulmadı (`FINAL_REPORT_7` elle yazım hatasıydı, kapsam ihlali yok). `tools/test_inventory.py` eklendi ve `docs/phase0/TEST_INVENTORY.md` XML çıktılarından otomatik üretildi.
- **Görev 6:** Yeni panik-güvenli Türkçe metinlerle toplam 14 Compose ekran görüntüsü (`a..n`, `1080×2400`, açık tema; konum alındı, konum alınamadı, 47 dk eski konum, iptal onay penceresi, %200 yazı boyutu, pil %10, gönüllü iki rozet, Bluetooth kapalı dahil) `docs/screens/android/` altına üretildi.
- **Görev 7:** `SosScreenPowerAuditTest` Robolectric Looper temizliği düzeltildi (`AppNotIdleException` giderildi); tam Gradle (79 görev, **218 toplam test**, 0 hata), `/panel` (build + 8/8 Vitest), yasak ifade + ham UI enum taraması (0 ihlal), 5 `.ps1` Parser (`parseErrors=0`), `tools/test_inventory.py` ve **6/6 yeni mutasyon** (`F92_M1`–`F92_M6`) geçti. `docs/FINAL_REPORT_9.md` yazıldı.

---

## 2026-11-29 — Faz 9.3: Kullanıcı Tarafı Tasarım + Ekran Düzeltmeleri
- **Adım 1 (Tasarım Sistemi & T2):** `docs/DESIGN_SYSTEM.md`, `CanBagiDesignSystem.kt` (açık/koyu renk token'ları, tipografi 32/28/22/20/16sp, 8dp ızgara, 24dp kart, ≥56dp dokunma alanı, 10 Material vektör simgesi) ve `DesignSystemContrastTest` (26 renk çifti WCAG AA ≥4.5:1) eklendi.
- **Adım 2 (G1–G6 Altyapısı & `strings.xml`):** `BleAdvertiser.lastSuccessMonotonicMs()` gerçek yayın zamanı (G2), `VictimSosController.evaluateBroadcastLiveness()` (`aralık×3` ≥15 sn durma algısı + `ProtectionWatchdog`), ikinci SOS engeli (G5), `PowerStateMachine` tabanlı ≤%15 pil uyarısı (G6e), `WarningBannerSelector` (rıza > Bluetooth > izin > konum tek bant) ve jargonsuz Faz 9.3 Türkçe `strings.xml` metinleri eklendi.
- **Adım 3 (4 Ekran + Alt Sayfa + 2 Sekmeli `MainActivity`):** `Phase2Screens.kt` (Ekran 1 `ReadySosScreen`, Ekran 2 koyu temalı `ActiveSosScreen`, `StopSosBottomSheetOverlay`, Ekran 3 `VolunteerNearbySection`), `OnboardingWizardScreen.kt` (4 perdelik sade sihirbaz, RSSI/ADR yok) ve `MainActivity.kt` (2 sekmeli 64dp alt gezinme + yalnızca debug dişli menü + 1 sn canlılık sayacı + haptik + `reduceMotion`) tamamen `CanBagiTokens` üzerinden yeniden yazıldı.
- **Adım 4 (T1 + T3):** `VictimScreenPanicUiTest` (7/7 tek sorumluluklu T1 testi), güncellenen `VictimSosComposeUiTest` / `OnboardingAndConsentComposeTest` / `AccessibilityAndResilienceComposeTest` ve 20 yeni ekran görüntüsü (`01_hazir.png` .. `19_kucuk_ekran_360x640_aktif.png`; eski görüntüler silindi, her görüntü testi ilgili öğenin ekranda olduğunu `assertIsDisplayed()` ile doğruladı) — 105/105 `:app` testi geçti.
- **Adım 5 (T4 + T5 Kapanış):** 9/9 tek sorumluluklu mutasyon (`F93_M1`–`F93_M9`) yakalandı; tam Gradle (79 görev, **231 toplam test**, 0 hata), `/panel` (build + 8/8 Vitest), yasak ifade + token dışı sabit renk/boyut + ham UI enum taraması (`0` ihlal), 5 `.ps1` Parser (`parseErrors=0`) ve `tools/test_inventory.py` geçti. `docs/FINAL_REPORT_10.md` yazıldı.

### Faz 9.4 — Aktif/Hazır Ekran Düzen Düzeltmesi (`2026-11-29`)
- **G1–G3 (`96cc816`):** `ActiveSosScreen` (`112'yi Ara` + `Çağrıyı Durdur`) ve `ReadySosScreen` (`112'yi Ara`) alt eylem çubukları kaydırılan içeriğin dışına, alta sabitlendi (`navigationBarsPadding`, `20dp` kenar boşluğu, gölgesiz, `HorizontalDivider`); bilgi kartı `"Ayrıntılar"` içine alındı ve ana ekranda 10 sn sonra kendiliğinden kapanacak şekilde güncellendi; `<700dp` ekranda durum dairesi `120dp` (`activeStatusCircleDiameterCompact`); `CanBagiBottomNavBar` aktif çağrıda gizlenir, bitince geri gelir.
- **G4–G6 (`96cc816`):** `09a_durdur_neden_sayfasi.png` eklendi ve 21 PNG'nin tamamı (`docs/screens/android/`) yeniden üretildi; `VictimScreenPanicUiTest` (`F93_M2` mesajı + gerçek `PulseAlphaSemanticsKey` saat ilerletmeli `reduceMotion` testi) ve `PinnedActionBarLayoutTest` (4 test: `360×640dp/%200` sınır, `120dp` daire, 10 sn bilgi kartı, alt gezinme çubuğu) eklendi.
- **G7 (Kapanış & 4/4 Mutasyon):** `F94_M1`–`F94_M4` mutasyonlarının tamamı ilgili tekil testlerce yakalandı; temiz Gradle (`clean` + 84 görev, lint dahil), `/panel` (`8/8` Vitest, `axe=0`), token taraması (`0`), `tools/session/*.ps1` Parser (`0` hata) ve `tools/test_inventory.py` (**237 toplam test**, `+6` vs `231`) geçti. `docs/FINAL_REPORT_11.md` yazıldı.

### Faz 9.5 — Android/iOS Risk Önlemleri (`2026-11-29`)
- **G1–G2 (`673d20a`):** `UploadTrigger` (FGS-öncelikli yükleme + WorkManager yedeği + `inFlight` tekilleştirme) ve `BluetoothStateRecoveryManager` / `AndroidBluetoothStateMonitor` (`STATE_OFF`/`ON` + uçak modu + üstel bekleme maks 5 deneme) eklendi ve test edildi.
- **G3 (`f63f375`):** Saat denetimi (`docs/phase0/AUDIT_CLOCKS.md`) tamamlandı; `SosLifecycle.kt:50` varsayılan saati `nanoTime/1e6` yapıldı; Robolectric `deepSleep` + 3 saatlik derin uyku testi (`DeepSleepClockResilienceTest`) eklendi.
- **G4–G7 (`a46bc90`):** `AndroidDeviceHealthChecker` + genişletilmiş `WarningBannerSelector`, `SystemChangeDetector` (OTA algısı) + `OemBatteryGuidance` ek üretici ipuçları, `ScanRestartGuard` + `BleErrorTracker` + `GattRetryCoordinator` (133/8 sonrası `close()` + 300–1000 ms + maks 3 deneme) ve `ResilientHmacKeyImporter` / `ResilientLocalStoreOpener` yedek yolları eklendi ve test edildi.
- **G8 (`9791fce`):** `tools/check_16kb.ps1` ve `docs/phase0/AUDIT_16KB.md` oluşturuldu (`zipalign -P 16 -c 4` OK, `8/8` `.so` `p_align=16384`).
- **G9 (`2842740`):** `SessionRecorder.formatDiagnosticsBlock`, `MainActivity` tam kablolama, `docs/SESSION_GUIDE.md` (`S3b`, `S9`–`S12` + üretici hazırlık listeleri) ve `README.md` + sihirbaz 1. perde Android-yalnızca notu eklendi.
- **Kapanış & 8/8 Mutasyon:** `F95_M1`–`F95_M8` mutasyonlarının tamamı yakalandı; temiz Gradle (`clean` + 84 görev, lint dahil), `/panel` (`8/8` Vitest, `axe=0`), yasak ifade/token taraması (`0`), PowerShell Parser (`0`), `tools/check_16kb.ps1` (16 KB uyumlu) ve `tools/test_inventory.py` (**259 toplam test**, `+22` vs `237`) geçti. `docs/FINAL_REPORT_12.md` yazıldı.

### Faz 9.6 — Saat Enjeksiyonu & Release 16 KB Doğrulaması (`2026-11-30`)
- **G1 (`36ac24d`):** `SosLifecycle` varsayılan `System.nanoTime()`/`currentTimeMillis()` parametreleri kaldırılıp zorunlu yapıldı; `docs/phase0/AUDIT_CLOCKS.md` sınıf sınıf tabloyla güncellendi; 6 sınıfı `SystemClockImpl` ile 3 saatlik Robolectric derin uykuda sınayan `DeepSleepClockResilienceTest` geçti; `F96_M1` (`nanoTime` mutasyonu) yakalandı.
- **G2 (`a002bfc`):** `assembleStandardRelease` (R8, imzasız) APK'sı `tools/check_16kb.ps1` ile doğrulandı (`zipalign -P 16 -c 4` OK, 8/8 `.so` `p_align=16384`); `docs/phase0/AUDIT_16KB.md` Debug+Release satırlarıyla güncellendi.
- **G3 (Kapanış):** Temiz Gradle (`clean` + 131 görev, debug+release APK + lint), `/panel` (`8/8` Vitest, `axe=0`), `nanoTime`/`uptimeMillis` (`0`), token (`0`) ve PowerShell Parser (`0`) geçti; toplam **259 test** (`0` hata). `docs/FINAL_REPORT_13.md` yazıldı.

### Faz 10 — "Çevremde" Sekmesi, "Ara" Ekranı & Apple Tarzı Tasarım Dili (`2026-12-03`)
- **G1 & G4 Domain (`2bdad3e`):** `CanBagiDesignSystem.kt` ve `docs/DESIGN_SYSTEM.md` Apple tarzı token'larla güncellendi (26 WCAG AA çifti geçti; açık yeşil `#248A3D` → `#1B7230` AA düzeltmesi belgelendi); `FollowSignalController` (`:core SearchEngine`, 8 sn zaman aşımı, maks 3/sn haptik, `NearbyCallSorter`, `NearbyBadgeTracker`) ve Faz 10 `strings.xml` eklendi.
- **G2–G7 (`0040aee`):** `NearbyAroundMeScreen` (`"Çevremde"`), `FollowSignalScreen` (`"Ara"`, yalnızca bu ekranda `FLAG_KEEP_SCREEN_ON`), 56dp segmentli kişi seçici, 36×5dp grabber, %94 opak alt çubuk + kırmızı rozet, `MainActivity` + hedefli BLE tarama, `SESSION_GUIDE.md` (`S13`–`S15`) + `FOLLOW_SESSION` olayı, `NearbyAndFollowUiTest` ve 22 yeni PNG ekran görüntüsü (`01_hazir.png`–`22_kucuk_ekran_ara.png`) eklendi.
- **G8 (Kapanış & 7/7 Mutasyon):** `F10_M1`–`F10_M7` mutasyonlarının tamamı yakalandı; temiz Gradle (`clean` + 131 görev: debug+release APK, lint, release kontrolleri), `/panel` (`8/8`, `axe=0`), Release APK 16 KB (`16 KB UYUMLU`), token (`0`), PowerShell Parser (`0`) ve `tools/test_inventory.py` (**268 toplam test**, `+9` vs `259`) geçti. `docs/FINAL_REPORT_15.md` yazıldı.

---

## 2026-12-03 — Faz 10.1 (Kısa, 5 Görev: Çevremde/Ara İyileştirmeleri, Kaynak Temizliği & 360x640 Doğrulaması)

- **G1–G5 (`ff3de7f`):** Güvenlik kartı (`nearby_safety_info_card`) Çevremde özet kartının hemen altına sabitlendi (kompakt turuncu, `maxLines = 2`, 360x640/%200 testli); Ara ekranına `NearbyCallItem.followSummaryLabel()` kimlik satırı (`"4 dk önce duyuldu · 2 kişi"`, `kisa_id`/mesafe YOK) eklendi; Çevremde özet sayısı `colors.textPrimary` yapıldı; `strings.xml` içinden kullanılmayan 69 anahtar temizlenip `lint { error += "UnusedResources" }` etkinleştirildi; alt sekme çubuğu `56.dp` yapılarak 360x640dp'de Hazır/Çevremde/Ara kaydırılan içerik alanının `>= 200dp` olduğu doğrulandı ve `20/21/22_kucuk_ekran_*.png` yenilendi.
- **Mutasyonlar (`2/2`):** `F101_M1` (güvenlik kartını listenin sonuna taşı → `PinnedActionBarLayoutTest.g1_nearby360x640Font200_safetyCardVisibleImmediatelyBelowSummaryWithoutScrolling` yakaladı) ve `F101_M2` (Ara kimlik satırını kaldır → `NearbyAndFollowUiTest.g2_followScreenShowsTargetSummaryMatchingListRowWithoutKisaIdOrDistance` yakaladı).
- **Kapanış:** Tam temiz Gradle + `/panel` derleme ve testleri **273/273** (+5 vs 268, 0 hata), `:app:lintStandardDebug` **0 hata**, release 16 KB `UYUMLU`, yasak ifade taraması **0 eşleşme**. `docs/FINAL_REPORT_16.md` yazıldı.

---

## 2026-12-08 — Faz 11: İlk Telefon Seansı Düzeltmeleri (G1–G11)

- **G1 & G2 (`30f153f`):** `ForegroundScanCoordinator` ile sürekli ön plan taraması (`LOW_LATENCY`, `ALL_MATCHES`, `MATCH_MODE_AGGRESSIVE`, `reportDelay=0`, sekme/Ara geçişinde sıfır dur-başlat), ekran kapalı/arka plan düşük güç profili geçişi, non-silent `ScanRestartGuard` yeniden denemesi + UI uyarısı + `SCAN_GUARD_RATE_LIMITED` sayacı ve `KisaIdIntervalTracker` (ortanca/P90/maks sessizlik) eklendi. `AdvertiseModePolicy` ile ilk 60 sn `LOW_LATENCY` (~100 ms), `<5 dk & >=%50` veya şarjda `BALANCED` (~250 ms) ve sonrasında `PowerStateMachine` kademesi eklendi (`ForegroundScanCoordinatorTest` 4/4, `AdvertiseModePolicyTest` 3/3).
- **G3 (`a9377e1`):** `:core SearchEngine` `MEASURING` durumu + en az 3 örnek/4 sn pencere kuralıyla güncellendi; `FollowSignalController` dinamik zaman aşımı (`max(15s, 3×ortanca)` ≤ 45 sn), 30 sn yenilenmiş çağrı bandı (otomatik hedef değişimi yok) ve ana thread teslimi ile tamamlandı (`FollowSignalResilienceTest` 5/5).
- **G4, G5 & G6 (`eb9cced`):** `MiniBeaconMetadataExtractor` doğrudan listede kişi sayısı/pil/doğruluk çözer; GATT ipuçları (`SERVICE_UUID`, `COMPANY_ID_MATCH`, `REPEATED_SAMPLES_3`, `kisa_id` başına 30 sn, maks 1 eşzamanlı) ve ADR-014 çözümsüz fallback korundu. `NetworkStateTracker` / `AndroidConnectivityMonitor` `activeNetwork`'e bakmadan `NetworkCallback` + `VALIDATED` + `1 sn` debounce ile `StateFlow<Boolean>` yayar. `NearbyCallsRepository` `StateFlow`, `sight:`/tombstone süzme ve `msg:`/`mini:` birleştirme sağlar (`MiniBeaconAndGattPolicyTest` 4/4, `NetworkStateTrackerTest` 2/2, `NearbyCallsRepositoryTest` 3/3).
- **G7, G8 & G9 (`279cd0f`):** `AndroidBatterySource` + nullable pil % (`?%`), `PowerStateMachine.chargingProfile`, `MainActivity.enableEdgeToEdge()` + ekranlarda `topInsets = WindowInsets.statusBars`, Ara koyu/açık tüm durumlarda WCAG AA ≥4.5:1 (`.alpha()` kaldırıldı, 6 yeni PNG `23..28`), `ServerReachability` + `src/debug/res/xml/network_security_config.xml` LAN HTTP izni (release `false`), `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` + `BatteryOptimizationHelper` tamamlandı (`BatteryAndPowerIntegrationTest` 2/2, `InsetsAndFollowContrastTest` 5/5, `ServerAndBatteryPolicyTest` 4/4).
- **G10 (`5df5a18`):** `SessionRecorder` özetine yayın/tarama modları, `ScanRestartGuard` reddi, `kisa_id` aralık medyan/P90/sessizlik, GATT ipucu sayıları, Ara geçiş/`Ölçülüyor` toplam ms, ağ geçişleri ve pil serisi eklendi; `docs/SESSION_GUIDE.md` içine İkinci Seans (`S16–S22`) eklendi (`SessionRecorderTest` 4/4).
- **G11 (Kapanış & 8/8 Mutasyon):** `F11_M1..F11_M8` mutasyonlarının tamamı yakalanıp temiz geri alındı; temiz Gradle (`:protocol` 37, `:core` 29, `:sim` 10, `:app` 183, debug+release APK, R8, `lintStandardDebug` 0 hata, release guard'lar), `:server` 37/38 (Docker daemon kapalı olduğu için `PostgresPostGisIntegrationTest.classMethod` başarısız), `/panel` (build + 8/8 Vitest), release 16 KB `UYUMLU`, yasaklı UI metin taraması (`0`), `tools/**/*.ps1` AST Parser (`0`) ve `test_inventory.py` (**305 toplam / 304 geçen**) geçti. `docs/FINAL_REPORT_17.md` yazıldı.

## 2026-12-09 — Faz 12: İkinci Seans Bulguları Düzeltmeleri (G1–G12)

- **G1 & G2 (`c3943b0`):** `RawRadioMetrics.kt` (süzme öncesi ham sayaç + `1 sn` `BEACON_CAPTURED(kisa_id, rssi, ham_sayisi)` + katman hunisi) ve `ScanExperimentRunner.kt` (debug A/B/C `3×60 sn` tarama deneyi; GATT kapalı; üretim varsayılanı değişmedi).
- **G3, G4 & G5 (`8b87e3a`):** `VolunteerCapturePipeline.kt` & `AndroidGattClientTransport` (`<= 6 sn` GATT, `(kisa_id, seq)` `10 dk` tekrar engeli, `60s->600s` geri çekilme), `ScanOrchestrator.kt` (tek karar noktası + 6 sebep kodu + 5 ayrı izin raporu + `15 sn` yeşil tazelik UI), `ForegroundScanCoordinator.kt` (`10 sn` arka plan histerezis + `2/30 sn` hız sınırı).
- **G6, G7 & G8 (`279cd0f`):** `PowerRuntimeController.kt` & `ProtectionModeService.kt` (`60 sn` hızlı keşif bitişi + kademe süresi + `30 sn` `BATTERY_PCT` throttle), `NearbyCallsRepository.kt` & `FollowSignalController.kt` (`device_id` Union-Find çökertme, `120 sn` duyulmuyor, oto `kisa_id` takibi), `VictimSosController.kt` (`30 dk` içinde iptal sonrası `message_id` koruma + `seq+1`).
- **G9, G10 & G11 (`de9b04f`):** `FollowSignalController.kt` (`Çok güçlü/Güçlü/Orta/Zayıf` bant + `5 dB` histerezis + `Ayrıntılar`), `AndroidManifest.xml` & `BatteryOptimizationHelper.kt` & `SessionRecorder.kt` (`Yukleme: sunucu ayarli degil`), `docs/SESSION_GUIDE.md` ("ÜÇÜNCÜ SEANS") ve `docs/phase0/rssi_distance_template.csv`.
- **G12 (Kapanış & 10/10 Mutasyon):** `F12_M1..F12_M10` mutasyonlarının tamamı yakalanıp temiz geri alındı; `VictimSosComposeUiTest` G8 `seq=3` güncellendi; temiz Gradle (`:protocol` 37, `:core` 29, `:sim` 10, `:app` 201, debug+release APK, R8, `lintStandardDebug` 0 hata, release guard'lar), `:server` 37/38 (Docker daemon kapalı olduğu için `PostgresPostGisIntegrationTest.classMethod` başarısız), `/panel` (`8/8` Vitest), 16 KB `UYUMLU`, yasaklı UI taraması (`0`), PS AST Parser (`0`), `test_inventory.py` (**323 toplam / JVM=315**) geçti. `docs/FINAL_REPORT_18.md` yazıldı; gerçek BLE/pil ölçümleri **CİHAZ TESTİ BEKLİYOR**.

## 2026-12-09 — Faz 12.1: Üçüncü Seans Bulguları Düzeltmeleri (G1–G9)

- **G1 & G8 (`c361bd8`):** `ScanPrerequisitesResolver` canlı adaptörden BT kararını alır (`capabilities.bluetoothEnabled` karara karışmaz); `SCAN_START_BLOCKED` ham `bt/loc/missing_perms/consent` loglar; `OnboardingFlowTracker` (`CONSENT_ACCEPTED -> PERMISSIONS_GRANTED -> BLUETOOTH_ENABLED -> FIRST_SCAN_STARTED`) eklendi (`ScanBluetoothSingleSourceTest`, `OnboardingFlowAndErrorPriorityTest` GEÇTİ).
- **G2 & G3 (`a6acd48`):** `VictimSosController.evaluateBroadcastLiveness` zaman tabanlı stall kaldırıldı (yalnız BT kapandı/`onStartFailure`/callback durması/FGS ölümü); `"Son yayın"` UI kaldırıldı -> `"Yayın sürüyor · X dk"`; `restartBroadcastWithoutTombstone` (`seq` sabit, tombstone yok, aktif GATT 8 sn erteleme); `PowerRuntimeController` tek `ADV_MODE_CHANGE` kaynağı (`BroadcastLivenessAndRestartTest`, `SingleAdvModeTimerTest` GEÇTİ).
- **G4 & G5 (`62490c6`):** `AndroidBleScanner` ayrı `captureExecutor` kullanır; `ThrottledBeaconSummaryLogger` ilk pakette anında `BEACON_CAPTURED` yazar (GATT beklenmez); `RawRadioMetricsTracker` diske 10 sn/kapanışta kaydeder + `MiniBeaconDropReason`/histogramlar/4-hex kısa kaynak hash/`tarama_ayari` + `SessionReportSection` `"Seansı sıfırla"` & ölçüm notu + `SUREC BLOKLARI` (`CaptureGattIsolationTest`, `SessionPersistenceAndDiagnosticsTest` GEÇTİ).
- **G6 & G7 (`22d23bf`):** `TimeAwareSignalEstimator` (`τ=6 sn`, 10 sn medyan, 12 sn/6 dB net değişim, 3 dB/2 ardışık onay), `FollowEstimatorRepository` (60 sn koruma), `"Ölçülüyor"` başlangıcı + bant görünür, 12 sn sessizlik + yeni `kisa_id` (`<=1` bant) dokunulabilir geçiş bandı ve `docs/SESSION_GUIDE.md` **DÖRDÜNCÜ SEANS** eklendi (`TimeAwareFollowEstimatorTest` GEÇTİ).
- **G9 (Kapanış & 10/10 Mutasyon):** `F121_M1..F121_M10` bire-bir mutasyonların tamamı yakalanıp temiz geri alındı; temiz Gradle (`:protocol` 37, `:core` 29, `:sim` 10, `:app` 213, debug+release APK, R8, `lintStandardDebug` 0 hata, release guard'lar), `:server` 37/38 (Docker daemon kapalı — `PostgresPostGisIntegrationTest.classMethod`), `/panel` (build + `8/8` Vitest), release 16 KB `UYUMLU`, PS AST (`0`), `test_inventory.py` (**335 toplam / JVM=327**) geçti. `docs/FINAL_REPORT_19.md` yazıldı; gerçek cihaz doğrulaması **CİHAZ TESTİ BEKLİYOR**.

### 4. Seans Öncesi Hata Denetimi ve Düzeltme Turu (5 Hata, +7 Birim Test)
- **#1 A/B/C Varyant B ortam kirliliği ve yaşam döngüsü çakışması:** `AndroidBleScanner`'da `onCompanyMatchedRawObserved` süzgeç sonrası `dispatchResult` içine (`if (mfg == null) return` sonrasına) bağlandı; `ScanExperimentRunner` artık yalnızca `0xFFFF` CanBağı paketlerini sayar. `ScanOrchestrator.isExperimentRunning` ve `MainActivity` `ON_STOP` koruması eklendi (deney sürerken `ON_RESUME`/`ON_START`/BT/konum/kilit tetikleri deneyi ezmez). Testler: `PreSession4ScannerFilterTest`, `ScanExperimentRunnerTest.bugfix1_lifecycleTriggersDoNotOverrideActiveExperiment`.
- **#2 8 sn ertelenmiş yayın başlatmada iptal yarışı:** `VictimSosController.restartBroadcastWithoutTombstone()` içindeki `performRestart()` ve `checkAndRestart()` başlarında `lifecycle.state` (`ACTIVE`/`PENDING_SEND`) yeniden doğrulandı; 8 sn GATT penceresinde `İptal`/`Güvendeyim` basılırsa yayın sessizce yeniden başlamaz. Testler: `BroadcastLivenessAndRestartTest` (`bugfix2_*`).
- **#3 `ScanOrchestrator` thread güvenliği:** `lastRawActivityOrStartConfirmMs`, `firstScanRecorded` ve `isExperimentRunning` `@Volatile` yapıldı. Test: `ScanExperimentRunnerTest.bugfix3_scanOrchestratorConcurrentRawActivityIsThreadSafe`.
- **#4 `Ara` kapalıyken tahmin edicinin güncellenmemesi:** `TimeAwareSignalEstimator` metotları `@Synchronized` yapıldı; `FollowEstimatorRepository.recordBackgroundSampleIfTracked` + `ForegroundScanCoordinator.isFollowSubscribedTo` eklendi ve `MainActivity` `onBeaconFrame`'e bağlandı. Test: `TimeAwareFollowEstimatorTest.bugfix4_backgroundSamplesUpdateTrackedEstimatorWhileFollowClosed`.
- **#5 Kalıcı metrik eksikleri:** `RawRadioMetricsTracker` `packetsPerSecBuckets` (son 300) ve `sourceHashIntervals` (kaynak başı son 100) alanlarını da kaydedip yükler. Test: `SessionPersistenceAndDiagnosticsTest.bugfix5_persistsPacketsPerSecBucketsAndSourceHashMedianAcrossRestart`.
- **Doğrulama:** `:protocol` 37/37, `:core` 29/29, `:app:testStandardDebugUnitTest` **220/220** (0 hata, 0 atlanan), `lintStandardDebug` (0 hata), `assembleStandardDebug` BAŞARILI (`android/app/build/outputs/apk/standard/debug/app-standard-debug.apk`). Gerçek telefon davranışı **CİHAZ TESTİ BEKLİYOR**.

### E2E Sunucu Yükleme ve Çevrimdışı→Çevrimiçi Senkron Düzeltmesi (5 Engel, +5 Test)
- **#1 Kalıcı debug `PacketSigner` & `k_cihaz` (`AppCryptoProvider`):** Debug `AppCryptoProvider` artık `SharedPreferences`'ta tekil P-256 anahtar çifti + sunucudan alınan `k_cihaz`'ı kalıcı tutar (`VictimSosController`, `VolunteerCapturePipeline` ve `DeviceRegistrationClient` aynı `device_id` ile çalışır). Release `AppCryptoProvider`'da `saveRegisteredDeviceKey` / `hasRegisteredDeviceKey` / önbellekli imzalayıcı API'si eklendi (test kriptosu ASLA yok).
- **#2 `TLV 0x05` + dinamik `k_cihaz` (`SosLifecycle`):** `SosLifecycle` artık isteğe bağlı `deviceKeyProvider` ve gerçek EC P-256 anahtarlarda `TLV 0x05` (`TLV_TYPE_UNREGISTERED_PUBKEY`, 33 B) ekler; çevrimdışı veya sunucu yeniden başladığında kayıtsız gönderici paketleri `ERR_DEVICE_UNREGISTERED` yemeden kabul edilir.
- **#3 Göndericinin kendi SOS'u outbox'ta (`VictimSosController` + `NearbyCallsRepository`):** `onFullPacketEmitted` ile gönderici kendi `self:<msgIdHex>:<seq>` paketini `LocalStore`'a yazar ve yükler; `NearbyCallsRepository` `self:` kayıtlarını "Çevremde" listesinden gizlerken bekleyen yükleme sayacına ekler.
- **#4 Çevrimdışı→Çevrimiçi otomatik senkron & `OutboxSyncWorker`:** `OutboxSyncWorker`'daki dinlenmeyen `AndroidConnectivityMonitor` (hep `false`) yerine WorkManager `CONNECTED` kısıtıyla uyumlu bağlantı kontrolü bağlandı; `OfflineReconnectSyncCoordinator` + `MainActivity` `observeConnectivity` / `LaunchedEffect(isInternetAvailable, serverUrl)` / `triggerHealthCheck` (`confirmedServerReachable`) ve USB `adb reverse` (`127.0.0.1:8080`) akışı bağlandı (`self:` önce `TLV 0x05` ile yüklenir, ardından kayıt olur; alıcı önce kayıt olup sonra `sight:` yükler).
- **Doğrulama:** `:protocol:test` **37/37**, `:core:test` **29/29**, `:sim:test` **10/10**, `:server:test` (**39/39** Docker-dışı tüm paketler + `RealSosUploadEndToEndTest` **2/2**), `:app:testStandardDebugUnitTest` **223/223**, `lintStandardDebug` (0 hata), `verifyNoTestCryptoInRelease`, `verifyNoCleartextInRelease`, `compileStandardReleaseKotlin`, `assembleStandardDebug` (`android/app/build/outputs/apk/standard/debug/app-standard-debug.apk`). Gerçek telefon+PC testi **CİHAZ TESTİ BEKLİYOR**.


---

## 2026-12-09 — Faz 13: Dördüncü Seans Bulguları Düzeltmeleri (G1–G8)

- **G1, G2 & G3 (`5c647fb` + `SecureRandom` düzeltmesi):** `AdvertiserStrategy.kt` (`LEGACY_START_ADVERTISING` / `ADVERTISING_SET_API26`, `DelegatingBleAdvertiser` tek set kuralı, `AdvertisingSetCallbackStateTracker` 6 callback), `AdvertiseExperimentRunner.kt` (Ayarlar → "Yayın deneyi" `M1..M5` + `ADV_EXPERIMENT` tablo; M4/M5 kendi taramayı durdurup geri başlatır) ve `ForegroundScanCoordinator.kt` `SosActiveScanPolicy` (`P0` varsayılan vs `P1` `LOW_POWER`/ekran kapalı durdur) eklendi (`AdvertiseExperimentRunnerTest`, `SosActiveScanPolicyTest`, `AdvertiserStrategyTest` GEÇTİ).
- **G4 & G5 (`b0f9554`):** `RawRadioMetrics.onListedCount` monotonik maks (G4a), `FollowSignalController` `MEASURING→NO_SIGNAL` ilk `timeoutCount++` (G4b), `OnboardingFlowTracker` kalıcı dosya + `reset()` (G4c), `ProcessDeathHintStore` (G4d), Seans Raporu Rol + Aralık (m) alanları (G4e), `OnboardingWizardScreen` ayrı izin satırları + `<120 krk` konum açıklaması + `WarningBannerSelector` konum engelleyici bandı + `nflTest` raporlaması (G5) eklendi (`Session4GlitchFixesTest`, `LocationPermissionFlowUiTest` GEÇTİ; `18_sihirbaz_3.png` yenilendi).
- **G6 & G7 (`ce1a197`):** `UploadDiagnostics.kt` & `HttpUploadApi.kt` & Ayarlar `"Sunucu Testi"` (sınıflı hata nedenleri, outbox yaşı/sayısı, `>15 sn` ağ dönüş gecikmesi, `SERVER_HEALTH_CHECK`/`UPLOAD_ATTEMPT`/`UPLOAD_RESULT`), `docs/SESSION_GUIDE.md` **BEŞİNCİ SEANS** ve `tools/session/baslat_yerel.ps1` port 8080 PID + salt-okunur Firewall kural kontrolü eklendi (`UploadSelfDiagnosticsTest` GEÇTİ; `.ps1` AST `0` hata).
- **G8 (Kapanış & 8/8 Mutasyon):** `F13_M1..F13_M8` bire-bir mutasyonların tamamı yakalanıp temiz geri alındı; temiz Gradle (`:protocol` 37, `:core` 29, `:sim` 10, `:app` 235, `lintStandardDebug` 0 hata, `standardDebug`/`nflTestDebug`/`standardRelease`, `verifyNoTestCryptoInRelease`, `verifyNoCleartextInRelease`), `:server` 39/40 (Docker daemon kapalı olduğu için `PostgresPostGisIntegrationTest.classMethod` başarısız), `/panel` (`build` + `8/8` Vitest), debug+release 16 KB `UYUMLU`, yasaklı ifade taraması (`0` ihlal) ve `test_inventory.py` (**359 toplam / JVM=351**) geçti; `docs/FINAL_REPORT_20.md` yazıldı. Gerçek BLE/pil/Wi-Fi saha ölçümleri **CİHAZ TESTİ BEKLİYOR**.

---

## 2026-12-12 — Faz 14: A→B→C Aktarımı (`SYNC_V1`) + Faz 13.1 + 6. Seans Planı (G0–G10)

- **G0 (`2854e0a`):** Faz 13.1 kapanışı — `FINAL_REPORT_20.md` Bölüm 5'teki `F13_M1..F13_M8` mutasyonları yeniden koşularak gerçek JUnit başarısızlık çıktıları işlendi.
- **G1 (`f59b325`):** `docs/RELAY_ANDROID.md`, `SpikeConfig.kt` (`SYNC_SERVICE_UUID` / `SUMMARY` / `TRANSFER` / `ACK`), `RelayTransportChunker`, `docs/golden/relay_transport_vectors.json` (25 vektör: 14 geçerli, 11 geçersiz) ve `tools/verify_py/verify_relay_transport.py` (`25/25` GEÇTİ).
- **G2 & G3 (`e6c4cf1`):** `RelayGattServer` (tek eş kilidi, bütçe, 4-hex eş hash) + tek `BluetoothGattServer` üzerinde `SYNC_SERVICE_UUID`; `CarrierBeaconController` (K2/K3 kuralları, `CARRIER_BEACON_START`/`STOP`) eklendi (`RelayGattServerTest`, `CarrierBeaconControllerTest`, `SessionRecorderTest` GEÇTİ).
- **G4 & G5 (`f84521f`):** `AndroidBleScanner` `SYNC_SERVICE_UUID` filtresi, `RawRadioMetrics` `"SYNC servisi"` huni satırı, `RelayScheduler`, `SyncEngine` (`maxHop=1`, `ingestDirectFullPacketUnverified`, `exportServerAcks`), `CanBagiDatabase` (`v2` + `MIGRATION_1_2`) ve `NearbyCallsRepository` (doğrudan > aktarılan birleştirme, `source_age` TTL) eklendi (`:core:test`, `FakeBleAirwayRelayTest`, `RelayStoreMergeAndOutboxTest` GEÇTİ).
- **G6–G9 (`bc0e39a`):** `NearbyAndFollowScreens.kt` aktarılan satır/özet/bilgi sayfası/Ayarlar relay anahtarı + `29..33` ekran görüntüleri (`RelayNearbyUiTest` GEÇTİ); `RelayEndToEndServerTest` + `verify_server_contract.py` 10-adımlı A→B→C→sunucu akışı (`B4_SERVER` GEÇTİ); `SessionRecorder.kt` relay metrikleri (`RelaySessionReportTest` GEÇTİ) ve `docs/SESSION_GUIDE.md` **ALTINCI SEANS** eklendi.
- **G10 (Kapanış, `FINAL_REPORT_21`):** `F14_M1..F14_M10` mutasyonlarının tamamı gerçek JUnit başarısızlık çıktılarıyla doğrulandı ve geri alındı. Temiz doğrulama: `:protocol:test` **37/37**, `:core:test` **29/29**, `:sim:test` **10/10**, `:app:testStandardDebugUnitTest` **254/254**, `:server:test` non-Docker 8 sınıf **40/40** (`PostgresPostGisIntegrationTest` Docker daemon kapalı olduğu için **ORTAM**), `/panel` build + **8/8** Vitest (`test_inventory.py`: **370 JVM + 8 Panel = 378 PASS**, baz `359`'a göre `+19`), `lintStandardDebug` 0 hata, debug+release 16 KB `UYUMLU`, `verifyNoTestCryptoInRelease`, `verifyNoCleartextInRelease`, `verify_relay_transport.py` **25/25**, PS AST **0** hata ve `git diff --stat 2854e0a~1..HEAD -- android/protocol` boş (protokol baytları değişmedi). `docs/FINAL_REPORT_21.md` yazıldı; gerçek BLE/cihaz testleri **CİHAZ TESTİ BEKLİYOR**.

---

## 2026-12-12 — Faz 14.1: Debug Yayın Gücü Seçicisi + 6. Seans Düzeltmesi (G1–G3)

- **G1 (`6cf7db7`):** `AdvertiserStrategy.kt` (`AdvertiseTxPowerLevel`: `ULTRA_LOW/LOW/MEDIUM/HIGH`, `TxPowerOverridePolicy`), `CarrierBeaconController.kt`, `AndroidBleTransports.kt` (`buildLegacyAdvertiseSettings`, `buildCarrierAdvertiseSettings`, `AndroidAdvertisingSetStrategy`), `TxPowerSettingsSection` (yalnızca debug; release'te gizli ve `SOS=HIGH`/`Taşıyıcı=MEDIUM` kilitli), `MainActivity.kt` ve `SessionRecorder.kt` (`Yayin gucu (tx_power): sos=..., tasiyici=...`) eklendi (`TxPowerOverrideTest`: **4/4** GEÇTİ). Bu sırada `SessionRecorder.kt` (`F14_M10`) ve `UploadValidationPipeline.kt` (`F14_M9`)'deki eski mutasyon artıkları da temizlendi.
- **G2 (`dcaccea`):** `docs/SESSION_GUIDE.md` **ALTINCI SEANS** bölümünden `≥20 m` kaldırıldı; `A = Çok düşük + ≥1 duvar`, 2 dk / C raporunda `A` `kisa_id = 0` ön doğrulaması, `≤15 sn` aktarım kronometresi, Realme üstüne / Xiaomi+Samsung temiz kur Room `v1→v2` kontrolü ve Çevremde sekmesi açık tutulmadan arka plan kontrolü eklendi.
- **G3 (Kapanış, `FINAL_REPORT_22`):** `F141_M1` ve `F141_M2` mutasyonları gerçek JUnit çıktılarıyla yakalanıp geri alındı. Tam `--rerun-tasks` doğrulama (`158` görev): `:protocol` **37**, `:core` **29**, `:sim` **10**, `:app` **258**, `:server` Docker **KAPALI** iken non-Docker 8 sınıf **40/40** (`PostgresPostGisIntegrationTest` **ORTAM**), `/panel` **8/8** Vitest (`test_inventory.py`: **374 JVM + 8 Panel = 382 PASS**, baz `378`'e göre `+4`), `lintStandardDebug` **0** hata, `verifyNoTestCryptoInRelease`, `verifyNoCleartextInRelease`, release 16 KB `UYUMLU`, PS AST **0**, UI kelime taraması **0** ve `git diff --stat 2854e0a~1..HEAD -- android/protocol` boş geçti. Gerçek BLE TX menzil/duvar ölçümleri **CİHAZ TESTİ BEKLİYOR**.

---

## 2026-12-13 — Faz 14.2: Mutasyon Kalıntısı Geçmiş Denetimi ve Koruma Kapıları (G1–G3)

- **G1 (Geçmiş Denetimi):** `git log -S"// MUTATION"`, `git log -S"verifier = { true }"` ve son 30 commit üzerinde `git grep -n "MUTATION"` taramalarının tamamı `0` eşleşme döndü; mutasyon kalıntısı git geçmişine **commit'lenmedi**.
- **G2 (`e21dc4d`):** `android/build.gradle.kts` (`verifyNoMutationResidue` + `assemble*`/`test`/`check` bağlantısı), `tools/run_mutation.ps1` (`git status --porcelain` + `try/finally` + `git diff --exit-code`), `tools/hooks/pre-commit` + `tools/install_hooks.ps1` (`.git/hooks/pre-commit` kuruldu) ve `MutationResidueGuardTest` (**3/3** GEÇTİ) eklendi; canlı negatif Gradle, çökme-kurtarma ve hook ret testleri doğrulandı.
- **G3 (Kapanış, `FINAL_REPORT_23`):** `F142_M1` `run_mutation.ps1` üzerinden gerçek JUnit çıktısıyla doğrulandı; temiz doğrulama **377 JVM + 8 Panel = 385 PASS** (`:protocol` **37**, `:core` **29**, `:sim` **10**, `:app` **261**, `:server` Docker `KAPALI` iken non-Docker **40/40** + `PostgresPostGisIntegrationTest` **ORTAM**, `/panel` **8/8**), `lintStandardDebug` **0** hata, release `16 KB UYUMLU`, PS AST **0**, `UI_KT=0` ve `git diff android/protocol` boş geçti.

---

## 2026-12-14 — Faz 14.3: 3 Telefon Saha Testi Kök Neden Düzeltmeleri (B1–B6)

- **B1 & B2 (`3bb9930`):** `VolunteerCapturePipeline.kt` içinde GATT sonrası decode/store `dispatchGatt` thread'ine taşındı ve `.getOrNull()` yerine gerçek `decode_err:<Sınıf>:<Mesaj> (bytes=N)` loglaması eklendi; `AndroidBleTransports.kt` içinde `requestMtu(247)` `false` yedeği, sunucu Read Blob `peerMtu - 1` dilimleme ve `RelayGattServer.kt` `GattServerServiceQueue` (asenkron `onServiceAdded` kuyruğu) eklendi.
- **B3–B6 (`3bb9930` + `2755f34`):** `CanBagiDatabase.kt` `.allowMainThreadQueries()` + tek-thread `writeExecutor`, `AppLocalStoreProvider.activeStoreBackendLabel` + `Depo:` rapor satırı, `TimeAwareSignalEstimator.kt` histerezis (`3.5/6.0 dB`) + `2 sn` dwell, `AndroidManifest.xml` `configChanges` + `ProcessSessionFlag`, `OnboardingFlowTracker.markFirstScanStarted()`, `ForegroundScanCoordinator` `P0` tarama yenilememe ve `SessionRecorder` `slow_reason` sıfırlaması uygulandı (`Session6RootCauseFixesTest`: **6/6** GEÇTİ).
- **Kapanış (`FINAL_REPORT_24`):** `F143_M1..F143_M3` `tools/run_mutation.ps1` üzerinden gerçek JUnit çıktılarıyla doğrulandı; `--rerun-tasks --max-workers=2` temiz doğrulama **383 JVM + 8 Panel = 391 PASS** (`:protocol` **37**, `:core` **29**, `:sim` **10**, `:app` **267**, `:server` Docker `KAPALI` iken non-Docker **40/40** + `PostgresPostGisIntegrationTest` **ORTAM**, `/panel` **8/8**), `lintStandardDebug` **0** hata, release `16 KB UYUMLU`, PS AST **0**, `UI_KT=0` ve `git diff android/protocol` boş geçti. Canlı 3-cihaz doğrulaması **CİHAZ TESTİ BEKLİYOR**.

---

## 2026-12-14 — Faz 14.4: 10 Maddelik Saha İnceleme Sertleştirmesi (`M1–M10`)

- **M1–M4 (`57680db`):** `UploadDiagnostics.kt` & `HttpUploadApi.kt` içinde `DNS_ERROR` / `CONNECT_REFUSED` ayrıldı; `DirectUploadOutcomeRecorder` + `MainActivity` ile kuyruk ekleme (`reason="on_enqueue"`) `UPLOAD_ATTEMPT`/`UPLOAD_RESULT` ve çevrimiçi hata sonrası `OutboxSyncWorker.enqueueWhenConnected` bağlandı; `ProtectionModeService` (`VOLUNTEER_LISTENING`) gönüllü dinleme FGS'si eklendi; `ProcessExitDiagnostics.kt` & `AndroidExitDiagnostics.kt` (`ApplicationExitInfo` + koordinat maskeli `CrashEvidenceStore`) `SessionRecorder`'a bağlandı.
- **M5–M10 (`57680db`):** `VolunteerCapturePipeline` içinde `+15 dB` / `>= 10 sn` erken GATT retry ve `AndroidGattServerTransport` içinde `GATT_SERVER_EVENT` eklendi; `ScanRestartGuard` kalıcı disk dosyası (`scan_starts.txt`), genişletilmiş `configChanges` + `ActivityDisposePolicy`, `BuildConfig.GIT_SHA` + `Zaman cipasi:` (epoch + monotonic) ve `Faz144ReviewHardeningTest` (**9/9**, Samsung `5ef524` tekrar izi dahil) eklendi.
- **Kapanış (`FINAL_REPORT_25`):** `F144_M1..F144_M4` `tools/run_mutation.ps1` üzerinden gerçek JUnit çıktılarıyla yakalanıp geri alındı; tam temiz doğrulama (`--max-workers=2`) **392 JVM + 8 Panel = 400 PASS** (`:protocol` **37**, `:core` **29**, `:sim` **10**, `:app` **276**, `:server` Docker `KAPALI` iken non-Docker **40/40** + `PostgresPostGisIntegrationTest` **ORTAM**, `/panel` **8/8**), `lintStandardDebug` **0** hata / 51 uyarı, release `16 KB UYUMLU`, PS AST **0**, `UI_KT=0` ve `git diff android/protocol` boş geçti. Canlı 3-telefon doğrulaması **CİHAZ TESTİ BEKLİYOR**.

---

## 2026-12-14 — Faz 14.5: 3 Telefon Canlı Rapor İncelemesi + Claude Çapraz Doğrulama Düzeltmeleri (`F1–F10`)

- **Kritik BLE / Çökme (`1613592`):** `ForegroundScanCoordinator.stopScanningWithReason()` içine `bgGraceGeneration++` + `isBluetoothEnabled` kontrolü, `ProcessExitDiagnostics.kt` içine `safeDispatchToExecutor` ve süreç ömürlü `ProcessBleExecutors`, `AndroidBleScanner` içine canlı `adapter.isEnabled`/kapalı callback/boş batch koruması, `RelaySchedulerConfig` + `AndroidRelayGattClientTransport` `15_000L` relay tavanı + `buildCarrierAdvertiseSettings` `ADVERTISE_MODE_BALANCED` + aşama süreleri (`connect_ms`/`mtu_ms`/`discover_ms`/`transfer_ms`), `GattClientOperationGuard` (`status=-3` önleme), `GATT_ATTEMPT` `peer`/`connectable` ve `50–350 ms` çoklu kurtarıcı jitter eklendi.
- **Rapor / Telemetri / Upload (`1613592`):** `AndroidGattServerTransport` + `SessionRecorder` `disconnected`/`sync_read`/`sync_write` sayaçları, `RawRadioMetrics` SYNC çift hash sayım düzeltmesi, `SessionEventType.SESSION_START` (`Seans ID:` + APK değişimi izolasyonu), açık `CARRIER_BEACON_START`/`ADV_START` süresi, `ProcessDeathHintResolver`, `BleCapabilityCache`, `NearbyCallsRepository` çift yönlü `RELAY_DIRECT_MERGE`, `PowerRuntimeController` `sosRunning` kilidi, `DirectUploadBackoff` (`10s->300s`) + ayrı `attemptMs` / `nowMs` ve `Faz145FullAuditFixesTest` (**10/10** GEÇTİ) eklendi.
- **Kapanış (`FINAL_REPORT_26`):** `F145_M1..F145_M4` `tools/run_mutation.ps1` üzerinden gerçek JUnit çıktılarıyla doğrulandı; `--max-workers=2` temiz doğrulama **402 JVM + 8 Panel = 410 PASS** (`:protocol` **37**, `:core` **29**, `:sim` **10**, `:app` **286**, `:server` Docker `KAPALI` iken non-Docker **40/40** + `PostgresPostGisIntegrationTest` **ORTAM**, `/panel` **8/8**), `lintStandardDebug` **0** hata / 52 uyarı, release `16 KB UYUMLU`, PS AST **0**, UI ihlali **0** ve `git diff android/protocol` boş geçti. Canlı 3-telefon saha doğrulaması **CİHAZ TESTİ BEKLİYOR**.

---

## 2026-12-20 — İŞ 1: İlk Açılışta Sihirbazı Tek Tuşla Atlama (`"Acil Durumdayım"`)

- **Değişiklikler:** `OnboardingAndConsentStore.kt` (`ConsentRecord.emergencySetupSkipped`, `WizardEmergencyFlowState`), `OnboardingWizardScreen.kt` (tüm 4 adımda ≥56dp `actionRounded` `btn_wizard_emergency_skip`), `Phase2Screens.kt` (`ReadySosScreen` engellemeyen `"Kurulumu Tamamla"` hatırlatması), `MainActivity.kt` (mevcut `EmergencyConsentSheetOverlay` + `"Vazgeç"` → sihirbaza geri dönüş + `"Onayla"` → `kvkk-acil-v1` + `ScanTrigger.CONSENT_GRANTED` + `launchSos()`), `strings.xml` ve `WizardEmergencySkipComposeTest.kt` (**4/4** GEÇTİ).
- **Doğrulama:** `:protocol` **37/37**, `:core` **29/29**, `:sim` **10/10**, `:app` **298/298** (`+4`), `lintStandardDebug` **0** hata, `verifyNoTestCryptoInRelease` / `verifyNoCleartextInRelease` / `verifyNoMutationResidue` GEÇTİ, debug & release **16 KB UYUMLU** (`zipalign -P 16 -c 4 exit=0`), `git diff docs/golden android/protocol` boş. Docker `KAPALI` olduğu için `:server:test` `PostgresPostGisIntegrationTest` **ORTAM** olarak atlandı (8 non-Docker sınıf **40/40**).

---

## 2026-12-20 — İŞ 2: Çoklu Atlama (`A→B→C→D`) — Özellik Bayrağı & `demoMultiHop` Varyantı

- **Kapsam:** `server/`, `panel/`, `android/protocol/` ve `docs/golden/` dosyalarına **hiç dokunulmadı** (panel işi kullanıcı talimatıyla iptal edildi, önceki `ec40879` commit'i geri alındı; `git diff c162b35 -- server/ panel/ docs/golden android/protocol` boş).
- **Değişiklikler:** `SyncEngine.kt` (döngü/yansıma koruması, TTL'li `(message_id, seq, isTombstone)` görüldü kümesi, en kısa `hop` koruma, `rehydrateFromStore()`, `canForwardMultiHop` pil kapısı, `onHopForward`/`onHopDrop` kancaları, `isMultiHopEnabled()`), `android/app/build.gradle.kts` (`MULTI_HOP_ENABLED=false` varsayılan ve `release`'de kilitli; ayrı `demoMultiHop` build type'ında `true`, `applicationIdSuffix=".demomultihop"`), `SessionRecorder.kt` (`RELAY_HOP_FORWARD`, `RELAY_HOP_DROP` — koordinat/tam MAC yok), `VolunteerCapturePipeline.kt` (`isGattInFlight()`), `RelayGattServer.kt` (`sessionTimeoutMs=15_000L`, `onSummaryWrittenComputeTransferForPeer`), `RelayClientAndScheduler.kt` (`syncEngine.isMultiHopEnabled()`), `MainActivity.kt` (`BuildConfig.DEBUG && BuildConfig.MULTI_HOP_ENABLED`, pil kapısı `isCharging || battery > 20`, `capturePipelineHolder` + `hasActiveSession()` GATT meşguliyet kilidi; UI'da yeni metin/anahtar yok).
- **Eklenen Testler:** `MultiHopSyncChainTest.kt` (`:core`, **7/7**), `MultiHopSimTest.kt` (`:sim`, **2/2**), `MultiHopRelayFlagAndTelemetryTest.kt` (`:app`, **4/4**, bayrak kapalı regresyon, pil kapısı + telemetri, idempotent yükleme + `DirectUploadBackoff`, `NearbyCallsRepository` `hop=3` + mini-beacon `F8` birleşme).
- **Doğrulama:** `:protocol` **37/37**, `:core` **36/36**, `:sim` **12/12**, `:app` **302/302**, `lintStandardDebug` **0** hata, `assembleStandardDebug`, `assembleStandardDemoMultiHop`, `assembleStandardRelease` (R8 + `lintVitalStandardRelease`), `verifyNoTestCryptoInRelease`, `verifyNoCleartextInRelease`, `verifyNoMutationResidue` GEÇTİ. 3 APK **16 KB UYUMLU** (`zipalign -P 16 -c 4 exit=0`). `BuildConfig` doğrulaması: `standardDebug=false`, `standardRelease=false`, `standardDemoMultiHop=true`. Not: `:core:test` çalışırken `generateSyncGoldenVectorsJson` tarafından yeniden yazılan `docs/golden/sync_vectors.json` commit öncesi `git checkout --` ile birebir orijinaline döndürüldü.

---

## 2026-12-20 — Acil Düzeltme: Android 14/15 İzinsiz `ProtectionModeService` Çökmesi + Sihirbaz Atlama İzin Akışı

- **Kök neden (Realme RMX3710, Android 15 / API 35 saha logu):** `e56d034` üzerinde sihirbaz `"Acil Durumdayım"` ile atlanıp rıza onaylandığında 5 çalışma zamanı izni henüz verilmemişken `launchSos()` doğrudan `ProtectionModeService.start()` çağırdı; Android 14+ `FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE` için Bluetooth izni şart koştuğundan `SecurityException` → `RuntimeException: Unable to start service ProtectionModeService` çökmesi oluştu.
- **Düzeltmeler:** `ProtectionModeService.kt` (`hasConnectedDeviceFgsPermissions(context)` API 34+ kontrolü, `start()`/`startVolunteerListening()` güvenli atlama + `runCatching`, `startForegroundSafe(): Boolean` + `START_NOT_STICKY`), `MainActivity.kt` (`onAcceptEmergencyConsent` sonrası eksik izinler varsa `permissionLauncher` otomatik açılır; `permissionLauncher` dönüşünde aktif/bekleyen SOS için izinler verildiyse FGS ve yayın kendiliğinden başlar) ve `ProtectionModeServicePermissionGuardTest.kt` (**2/2** Robolectric SDK 34).
- **Doğrulama:** `:protocol` **37/37**, `:core` **36/36**, `:sim` **12/12**, `:app` **304/304** (`0` hata), `lintStandardDebug` **0** hata, `standardDebug`/`standardDemoMultiHop`/`standardRelease` yeniden derlendi ve **3/3 16 KB UYUMLU**, `verifyNoTestCryptoInRelease` / `verifyNoCleartextInRelease` / `verifyNoMutationResidue` GEÇTİ, `git diff c162b35 -- server/ panel/ docs/golden android/protocol` boş.

---

## 2026-12-20 — Sade CanBağı Vektör Logosu, Başlatıcı İkonu ve Android 12+ Açılış Ekranı

- **Değişiklikler:** `ic_launcher_background.xml` (`#D92D20 → #991B1B` gradyan + ince odak halkası), `ic_launcher_foreground.xml` ("Yaşam Bağı" beyaz merkez yaşam noktası + simetrik iç/dış sinyal yayları, 66×66 güvenli alan), `ic_launcher_monochrome.xml` (Android 13+ temalı ikon), `ic_canbagi_logo.xml`, `mipmap-anydpi-v26/ic_launcher.xml` & `ic_launcher_round.xml`, `AndroidManifest.xml` (`android:icon`/`android:roundIcon`), `values-v31/themes.xml` & `values-night-v31/themes.xml` (Android 12+ native açılış ekranı, yapay gecikme yok) ve `CanBagiInstruments.kt` (`CanBagiBrandMark` doğrudan `R.drawable.ic_canbagi_logo` kullanır).
- **Doğrulama:** `:app:testStandardDebugUnitTest` **304/304**, `lintStandardDebug` **0** hata (`UnusedResources=error`), `standardDebug`/`standardDemoMultiHop`/`standardRelease` yeniden derlendi ve **3/3 16 KB UYUMLU**, `verifyNoTestCryptoInRelease` / `verifyNoCleartextInRelease` / `verifyNoMutationResidue` GEÇTİ, `git diff c162b35 -- server/ panel/ docs/golden android/protocol` boş.
