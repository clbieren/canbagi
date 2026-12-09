# CanBağı — 4. Saha Seansı Teknik Raporu (3 Telefonlu Açık Alan + Yol Haritası)

- **Tarih:** 2026-12-09
- **Saha Ortamı:** Açık alan (**32,5 metreye** kadar menzil denemesi + 3 telefonlu çapraz alım/yayın)
- **Kod Tabanı:** Faz 12.1 (`6da6ddf`) ve 4. Seans öncesi hata/sunucu düzeltmeleri (`ddae4b2`, `a00b388` debug APK)
- **Katılan Cihazlar:**
  - **Telefon 1 (Xiaomi `2303CRA44A`):** Android 13 (API 33), `max_adv_len=304`, `multi_adv=true`, `ext_adv=true`, `coded_phy=true`, `offload_filter=true`, `offload_batch=true`
  - **Telefon 2 (Samsung `SM-S731B`):** Android 16 (API 36), `max_adv_len=1650`, `multi_adv=true`, `ext_adv=true`, `coded_phy=true`, `offload_filter=true`, `offload_batch=true`
  - **Telefon 3 (Realme `RMX3710`):** Android 15 (API 35), `max_adv_len=192`, `multi_adv=true`, `ext_adv=true`, `coded_phy=true`, `offload_filter=true`, `offload_batch=true`

---

## 1. Başarılarımız (Gerçek Cihazlarda Kanıtlananlar)

| Alan | Kanıtlanan Davranış & Ölçülen Sayılar |
|---|---|
| **Açık Alan Menzili (32,5 m)** | Realme yayın → Xiaomi alıcıda **-93..-97 dBm** seviyesine kadar sinyal kopmadan okundu; bu zayıf seviyede bile saniyede **2–3 ham paket** (`ham_sayisi=2..3`) akmaya devam etti. |
| **Ham Radyo Hızı (Realme → Xiaomi)** | Xiaomi alıcıda **341 ham geri çağrı**, ortanca aralık **150 ms**, P90 **475 ms**, saniyede **4,0 paket** (P90 **7,0 pkt/sn**), en uzun sessizlik yalnızca **2,22 sn** (`2220 ms`). Histogram: `<200ms=180`, `200-500ms=126`, `500-1000ms=28`, `1-2s=5`, `2-3s=1`. |
| **GATT Çekimi ve İzolasyon (Realme → Xiaomi)** | GATT **1/1 (%100 başarı)**, toplam süre **1455 ms (1,45 sn)**. 10 dk tekrar engeli çalıştı (gereksiz ikinci GATT açılmadı). `BEACON_CAPTURED` logları GATT tamamlanmasını beklemedi; damga sırası dosya sırasıyla birebir uyumlu çıktı (`tMs: 599021303` hemen sonra `GATT_ATTEMPT@599021304` ve `GATT_SUCCESS@599022759`). |
| **Ara Ekranı Canlı Eğilim & 60 sn Bellek** | Xiaomi'de 1. `Ara` girişi **`measuring_ms=785 ms`** (1 sn altında karara geçti). Yürüyerek uzaklaşmada `-66 → -87 dBm` ve `-35 → -97 dBm` boyunca `COOLING`, yaklaşmada `-84 → -53 dBm` boyunca `WARMING` doğru üretildi (**0 timeout**). İkinci `Ara` girişinde **`measuring_ms=0 ms`** (`FollowEstimatorRepository` 60 sn boyunca durumu korudu). |
| **Güç Kademesi & Yayın Hızı Geçişleri (İlk Kez Canlı Cihazda Doğrulandı)** | **Realme (`320,8 sn` yayın):** `LOW_LATENCY (100 ms)` → tam **60,3 sn**'de `BALANCED (250 ms, high_window)` → tam **300,5 sn (5,0 dk)**'de `BALANCED (1000 ms, tier_steady)` geçti. Xiaomi havadaki kaynak değişimini **`82df (med=130 ms)` → `c807 (med=290 ms)`** olarak birebir ölçtü.<br>**Xiaomi (`2 ayrı SOS`, `121,5 sn`):** İki SOS'ta da tam **60,1–60,2 sn**'de `fast_discovery → BALANCED (250 ms)` geçti; tek `ADV_MODE_CHANGE` loglandı, **0** sahte `"yayın durdu"` uyarısı, `"Güvendeyim"` sonrası `restart_new_id` ile temiz yeni `msg_id` açıldı. |
| **Tarama Başlatma Hızı & Teşhis** | İzinler tamamlandıktan sonra `FIRST_SCAN_STARTED`: Xiaomi **6 ms**, Samsung Android 16 **320 ms**, Realme **1,6 sn**. Samsung'da eksik kalan `ACCESS_FINE_LOCATION` izni `EKSIK_IZIN:android.permission.ACCESS_FINE_LOCATION` olarak nokta atışı yakalandı. |
| **Yabancı `0xFFFF` Süzgeci** | Ortamdaki ilgisiz bir `0xFFFF` cihazı (`e10c`, 24 B, ilk 2 bayt `1601`) Xiaomi'de 3, Realme'de 9 kez yakalanıp mini-beacon katmanında `WRONG_LENGTH` ile temizce elendi; listeyi kirletmedi. |

---

## 2. Neler Yenilendi / Değişti? (3. Seans → 4. Seans Karşılaştırması)

| Ölçüt | 3. Seans (Eski) | 4. Seans (Yeni) | Durum |
|---|---|---|---|
| **Ham BLE paket hızı (Realme → Xiaomi)** | ~1 pkt/sn, geçerli katlar `2,02 sn` | **4,0 pkt/sn** (`med=150 ms`), maks sessizlik `2,22 sn` | **Büyük iyileşme (doğrulandı)** |
| **GATT başarısı ve süresi** | 12,5–12,9 sn takılma, yakalama gecikmesi | Realme→Xiaomi **1,45 sn (%100)**; Xiaomi TX → **0/3 (%0, 6 sn timeout)** | **Realme çözüldü, Xiaomi TX kaldı** |
| **Yayın fazı (60 sn hızlı keşif + 5 dk düşüş)** | 167 sn takılı, 0 geçiş, çift `ADV_MODE_CHANGE` | **60,1–60,3 sn** + **300,5 sn (5 dk)** tekil geçişler | **Tam çözüldü (doğrulandı)** |
| **Sahte "yayın durdu" uyarısı** | Her 15 sn'de bir sahte uyarı + `seq` 2 artıyordu | **0** sahte uyarı (`evaluateBroadcastLiveness` yalnız gerçek işaretlere bağlı) | **Tam çözüldü (doğrulandı)** |
| **Ara ekranı tepkisi & çık-gir** | Hız çok yavaştı, çıkıp girmek gerekiyordu | `785 ms`'de karar, uzaklaşma/yaklaşma canlı, çıkışta 60 sn koruma | **Doğrulandı (Xiaomi alıcıda)** |
| **Bluetooth kapalı başlama kilidi** | BT sonradan açılınca tarama başlamıyordu | Canlı adaptörden tetikleme çalışıyor (0 BT kilidi) | **Tam çözüldü** |
| **Süreç yeniden başlatma sonrası sayaçlar** | Tüm ham sayaçlar sıfırlanıyordu | `RawRadioMetricsTracker` 10 sn/kapanışta diske yazıyor | **Büyük oranda çözüldü (1 küçük sıfırlanma pürüzü var)** |
| **`A → B → C` (BLE Sekme / Aktarım)** | Yok | **Hâlâ bağlı değil** (yalnız `:core` ve `:sim` içinde var) | **AÇIK KRİTİK EKSİK** |
| **Sunucu + Panel E2E (Wi-Fi/Çevrimdışı)** | Kodda 5 engel vardı (kayıt/TLV/key/self outbox/worker) | Kod ve JVM E2E (`a00b388`) düzeltildi | **CİHAZ TESTİ BEKLİYOR** |

---

## 3. Düşenler, Eksikler ve Çıkan Sorunlar (Kök Nedenleriyle)

### KRİTİK #1 — `A → B → C` (BLE Taşıyıcı Aktarımı / Sekme) Uygulamada HİÇ BAĞLI DEĞİL
- **Sahada yaşanan:** A (Realme) sinyal yayınladı, B (Xiaomi) bunu tam paket dahil yakaladı (`GATT 1/1`, `-72 dBm`). Ancak C (Samsung) A'nın menzili dışındayken B'den **hiçbir şekilde duyamadı**; C ancak A'ya fiziken yaklaşınca doğrudan A'nın sinyalini alabildi.
- **Kod doğrulaması (kesin kök neden):**
  - Çekirdekte (`android/core/src/main/kotlin/com/canbagi/core/sync/SyncCodec.kt` ve `SyncEngine.kt`) ve `docs/SYNC_V1.md` içinde store-and-forward özet vektörü ve transfer çerçevesi yazılmış ve simülatörde (`:sim`) test edilmiştir.
  - Ancak **Android uygulamasında (`android/app`) `SyncEngine`'i çağıran veya B'nin yakaladığı `msg:` / `sight:` kayıtlarını BLE üzerinden C'ye ileten tek satır kod yoktur.**
  - `VolunteerCapturePipeline.kt` → `VolunteerRelayCoordinator.onFullPacketCaptured()` (`carrierHopCount = 0`) kaydı yalnızca yerel `LocalStore`'a (`msg:` + `sight:`) yazar ve internet varsa **doğrudan sunucuya** (`A → B → Sunucu`) göndermeye çalışır. `B → C` arası BLE aktarımı yapılmamaktadır.

### KRİTİK #2 — Xiaomi `2303CRA44A` Yayın (TX) ve GATT Sunucusu Boğulması ("2,02 sn Katları" Gizemi Çözüldü)
3 telefonun çapraz analizi, daha önceki seanslarda belirsiz olan **"2,02 sn katları ve GATT timeout"** sorununun **kesin olarak alıcıda değil, Xiaomi'nin yayın (TX) / GATT sunucusunda** olduğunu kanıtladı:

| Yayıncı → Alıcı | Ham Paket | Ortanca Aralık | Gözlenen Aralıklar | GATT Sonucu |
|---|---:|---:|---|---|
| **Realme (Android 15) → Xiaomi (Android 13)** | **337** | **150 ms** | `<500 ms` (%90) | **1/1 (%100, 1455 ms)** |
| **Xiaomi (Android 13) → Samsung (Android 16)** | **10** | **8092 ms** | `4048 / 9098 / 10105 / 12103 / 24236 ms` (**~2,02 sn katları**) | **0/2 (%0, `GATT status=8` 6 sn timeout)** |
| **Xiaomi (Android 13) → Realme (Android 15)** | **1** | tek paket | `NA` | **0/1 (%0, `GATT status=8` 6 sn timeout)** |

*(Not: Samsung hem Realme/Xiaomi karışık yayınını aynı seansta `8fb1b0` + `4cca9e` olarak yakaladı; Xiaomi'nin iki farklı SOS'undan `4cca9e` ile `9098/10105/12103/24236 ms` aralıklarıyla düştü ve 6 sn GATT sınırını aşarak `status=8` verdi.)*

- **Neden kaynaklanabileceğine dair 2 güçlü teknik hipotez (cihaz testi gerektirir):**
  1. **Eşzamanlı `LOW_LATENCY` tarama çakışması:** Xiaomi SOS yayını başlatırken ön plandaki sürekli **`SCAN_MODE_LOW_LATENCY` (`duty_cycle=80`)** taraması da açık kalıyor (`600009318` → `600054917`). Realme ve Samsung çift-rol BT radyosunu taşırken, Xiaomi'nin tek-anten BT/Wi-Fi yongası sürekli yüksek görev döngülü tarama yaparken kendi yayın pencerelerini ve gelen GATT `connectGatt` isteklerini kaçırıyor olabilir.
  2. **Eski `startAdvertising()` API kısıtı (MIUI Android 13):** `AndroidBleAdvertiser` (`android/app/src/main/java/com/canbagi/app/platform/AndroidBleTransports.kt:80-118`) API 21 `startAdvertising()` kullanıyor (`startAdvertisingSet` değil). Bazı MIUI/HyperOS BT sürücüleri eski API reklamlarını arka planda ~2 sn dilimine düşürebilir.

### ORTA #3 — Pil Muafiyeti Kapalı ve Çoklu Süreç Yeniden Başlatmaları
- 3 telefonda da **`Pil ayari intent: basilmadi`** ve **`ignoringBatteryOpt = false`**.
- Samsung (`6` süreç, `10` dk kısa testte bile), Realme (`6` süreç), Xiaomi (`2` süreç) yeniden başlatıldı. Pil muafiyeti verilmeden Android arka plan süreç öldürmeleri engellenemez (ancak Realme'de SOS aktifken 5,3 dk kesintisiz sürdü).

### ORTA #4 — Sunucu (`:8080`) + AFAD Panel (`localhost:5173`) Canlı Ağ Doğrulaması Bekliyor
- Kod tarafındaki 5 engel (kalıcı debug signer, `TLV 0x05`, `k_cihaz` eşleşmesi, göndericinin kendi `self:` SOS'unu outbox'a koyması, `OutboxSyncWorker` + sonradan Wi-Fi bağlanınca otomatik senkron) `a00b388` commit'inde düzeltildi ve JVM E2E testi (`RealSosUploadEndToEndTest` 2/2) geçti.
- Ancak sahada sunucu tarafı çalıştırılmadığı için (`Yukleme: basarili=0, hatali=0`) **Hotspot + Windows Güvenlik Duvarı 8080** ile canlı doğrulama henüz **CİHAZ TESTİ BEKLİYOR**.

### DÜŞÜK #5 — Loglarda Yakalanan 4 Küçük Kod/Rapor Pürüzü
1. **`RawRadioMetricsTracker` `liste=0` ezilmesi:** Xiaomi Süreç #1'de 73 yakalama yaptığı halde Süreç #2 açılıp liste boş başlayınca `onListedCount(0)` son değeri `0` ile ezdi (`yakalama=73` ama `liste=0`). Süreç içi son liste sayısı yerine benzersiz/maksimum liste veya kalıcı saklama gerekiyor.
2. **`FollowSignalController` ilk zaman aşımında `timeouts=0` kalması:** `FollowSignalController.kt:400-407` içinde `MEASURING → NO_SIGNAL` ilk geçiş kolunda `timeoutCount++` çağrılmadığı için Samsung raporda `8fb1b0` `NO_SIGNAL`'e düştüğü halde `timeouts="0"` yazdı.
3. **`Ilk acilis akisi` tekrarları:** `OnboardingFlowTracker` kalıcı olmadığı için Samsung ve Realme'de her süreç başlangıcında aynı `CONSENT_ACCEPTED → PERMISSIONS_GRANTED → ...` adımları raporda 6 kez tekrar basıldı.
4. **Samsung Android 16'da `ACCESS_FINE_LOCATION` engeli:** Kullanıcı sihirbazda Bluetooth/tarama izinlerini verip konum iznini atladığında Samsung (`SCAN_START_BLOCKED: EKSIK_IZIN:ACCESS_FINE_LOCATION`) taramayı haklı olarak bekletiyor; ancak izin akışı ilk kurulumda bunun zorunluluğunu daha görünür kılmalı (`standard` varyant). *(Not: `AndroidManifest.xml` / varyant politikası gereği `standard` sürümde konum izni bekleniyor.)*

---

## 4. Beklentilerimiz (Bir Sonraki Aşama İçin Ölçülebilir Başarı Kriterleri)

1. **`A → B → C` BLE Aktarımı (`SYNC_V1`):**
   - A telefonu SOS açtığında, A'nın menzili **dışındaki** C telefonu B'nin yanına (ör. 2–5 m) yaklaştığında **≤ 15 sn** içinde A'nın çağrısını kendi **"Çevremde"** listesinde **"Aktarılan · 1 aktarım"** bilgisiyle göstermeli.
   - B'nin veya C'nin interneti açıldığında bu aktarılan çağrı ve imzalı gözlemi **AFAD Panelinde (`localhost:5173`)** görünmeli (protokol v1.1 ve `SYNC_V1` baytları bozulmadan).
2. **Xiaomi TX/GATT Düzeltmesi:**
   - Xiaomi `2303CRA44A` yayın yaparken alıcı telefonlarda (Samsung / Realme) ortanca ham paket aralığı **`≤ 500 ms`** olmalı (2,02 sn katlarına çakılmamalı) ve GATT tam paket çekimi **`≥ %80` (`≤ 3 sn`)** olmalı.
3. **Sunucu & Çevrimdışı→Çevrimiçi Senkron:**
   - Hotspot üzerinden **ilk önce Wi-Fi kapalı** üretilen SOS ve yakalamalar, Wi-Fi açıldıktan sonra **≤ 15 sn** içinde otomatik olarak `http://localhost:5173` paneline düşmeli.
4. **Pil Muafiyeti + Ekran Kapalı:**
   - `Pil Ayarını Aç` ile muafiyet açıldıktan sonra 10 dk ekran kapalı testte süreç yeniden başlaması **0** olmalı.

---

## 5. Ne Yapacağız? (Önerilen Faz 13 Yol Haritası)

1. **Görev 1 — Xiaomi TX & GATT İyileştirmesi (Hızlı Kazanım + Teşhis):**
   - **Deney/Düzeltme:** SOS yayını aktifken gönderici cihazda ön plan `LOW_LATENCY` taramayı geçici olarak duraklatma (veya yalnız SOS kapalıyken tam hız tarama; kullanıcı başka sekmedeyse bile aktif SOS sırasında TX önceliği) + API 26+ cihazlarda `BluetoothLeAdvertiser.startAdvertisingSet` desteği seçenek/strateji olarak ekleme (gerçek etki nRF Connect + 2. telefonla ölçülür).
2. **Görev 2 — `A → B → C` (`SYNC_V1`) BLE Taşıyıcı Aktarımının Android'e Bağlanması (Ana Mimari Adım):**
   - **Aktarıcı (B) tarafı:** Elinde doğrulanmış `FullPacket` + kendi `SightingRecord`'ı bulunan cihaz, aynı GATT sunucusu içinde **`SYNC_V1` karakteristiklerini** (`SUMMARY_VECTOR` / `TRANSFER_FRAME`) sunar VE kendi taşıdığı çağrılar için kısa özet/aktarım işareti yayınlar (veya bağlı eşlerle `SyncEngine` özet alışverişi yapar).
   - **Alıcı (C) tarafı:** Tarama sırasında komşu gönüllü/aktarıcı gördüğünde (ör. 30–60 sn hız sınırlı) GATT üzerinden `SyncEngine` özet vektörü + transfer çerçevesi çeker, `LocalStore`'a **`msg:` (`hop >= 1`)** olarak kaydeder ve `NearbyCallsRepository` listesinde *"Aktarılan çağrı"* etiketiyle gösterir.
   - **Tasarım kararı gereken nokta (Claude onayı için):** Cihaz B doğrudan A'nın çağrısını Mini-Beacon ile mi yeniden reklam etsin (27 B kısıtı — yeni tasarım gerekir, protokol değişikliği riski) **YOKSA** `docs/SYNC_V1.md`'deki hazır GATT `SYNC_V1` karakteristiği + Gönüllü Sync Beacon UUID'si üzerinden mi aktarsın (**protokol baytları 0 değişir** — önerilen yol)?
3. **Görev 3 — Rapor & UI Pürüzlerinin Kapatılması:**
   - `RawRadioMetricsTracker`: `liste` sayacını sıfırla ezme koruması (`maxListedCount` veya kalıcı koruma).
   - `FollowSignalController`: `MEASURING → NO_SIGNAL` ilk zaman aşımında `timeoutCount++`.
   - `OnboardingFlowTracker`: seans kalıcılığı (her süreçte baştan yazmaması).
4. **Görev 4 — 5. Saha Seansı (3 Telefon + Hotspot/Panel + `A → B → C`):**
   - Xiaomi TX/GATT doğrulaması → 3 telefonlu menzil dışı **`A → B → C`** sekme testi → Hotspot üzerinden `localhost:5173` canlı/gecikmeli yükleme testi.
