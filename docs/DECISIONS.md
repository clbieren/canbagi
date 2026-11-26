# Mimari Karar Kaydı (ADR) — CanBağı

Her önemli teknik karar burada kısa ADR formatında belgelenir.

---

## ADR-001: Proje Adı, Uygulama Kimliği ve Monorepo Yapısı
- **Durum:** Kabul edildi (Faz 0)
- **Karar:** Kullanıcıya görünen ad **CanBağı**, Android `applicationId` **`com.canbagi.app`**, klasör/kod/paket adları ASCII **`canbagi`** olacak. Faz 0 test uygulaması **"CanBağı Spike"** adını taşır. Tek depo (`/android`, `/server`, `/panel`, `/docs`, `/tools`) kullanılır.
- **Gerekçe:** Türkçe karakter kaynaklı derleme/araç sorunlarını önlemek ve istemci–sunucu–panel sözleşmelerini tek sürüm altında yönetmek.

## ADR-002: 112 Acil Arama Davranışı
- **Durum:** Kabul edildi (Faz 0)
- **Karar:** 112 kestirmesi yalnızca `Intent.ACTION_DIAL` ile telefon arayüzünü açar. `CALL_PHONE` izni ve `ACTION_CALL` kapsam dışıdır; uygulama hiçbir zaman otomatik arama başlatmaz. SOS anında BLE yayını 112 kestirmesinden bağımsız ve paralel başlar.
- **Gerekçe:** Yanlışlıkla otomatik 112 aramasını ve testlerde gerçek acil hat meşguliyetini önlemek; Android kısıtları ve paralel B planı ilkesiyle uyum.

## ADR-003: Faz 0 BLE Kütüphanesi Seçimi
- **Durum:** Kabul edildi (Faz 0) — Faz 2'de yeniden değerlendirilecek
- **Karar:** Faz 0 spike'ında doğrudan **yerel Android BLE API** (`android.bluetooth.le`, `BluetoothGatt`, `BluetoothGattServer`) kullanılır. Nordic Android-BLE-Library kullanımı Faz 2'de, Faz 0 cihaz matrisi ve GATT hata (133/status 8) ölçüm sonuçlarına göre karara bağlanır.
- **Gerekçe:** Cihaz/OEM ham davranışlarını, `onStartFailure` kodlarını, `Flags` ekleme davranışını ve GATT hata oranlarını araya soyutlama katmanı girmeden doğrudan gözlemlemek.

## ADR-004: Mini-Beacon Kısa Kimliği ve Sighting Eşleme Yaklaşımı (Faz 1 Taslak Notu)
- **Durum:** Taslak / Faz 1'de sözleşme ve birim testle kesinleşecek
- **Karar:** Mini-beacon içindeki 4 baytlık dönen kimlik `kisa_id = HMAC-SHA256(k_cihaz, message_id)[0..3]` olarak üretilir; dolayısıyla her SOS oturumunda değişir. Tam paket (Extended Adv veya GATT) çekilemeyen sighting kayıtları geçici olarak `(kisa_id, seq)` çiftiyle anahtarlanır. Sunucu tam paketteki `message_id`'yi aldığında aynı HMAC hesabıyla eşleştirme yapar. `seq` 1 bayt (mod-256) olduğu için başa dönme (wrap-around) durumu `age` alanıyla birlikte ele alınır.
- **Gerekçe:** Mini-beacon'ın 31 baytlık legacy sınırını aşmadan takip edilmeyi zorlaştırmak ve tam paketin alınamadığı kısa karşılaşmalarda sighting verisini kaybetmemek.

## ADR-005: Konum Hassasiyeti Politikası (`LOCATION_PRIVACY_MODE`)
- **Durum:** **KARAR BEKLİYOR** (Üretim varsayılanı KVKK değerlendirmesi sonrası kesinleşecek)
- **Karar:** Faz 1'de `LOCATION_PRIVACY_MODE` yapılandırma arayüzü iki modla hazırlanır: `PRECISE_PLAIN` ve `COARSE_PLAIN_PRECISE_SEALED`. Test/geliştirme sürümü varsayılanı `PRECISE_PLAIN` olur; üretim varsayılanı KVKK hukuk değerlendirmesinden sonra karara bağlanır.
- **Gerekçe:** Gönüllülerin açık koordinat görmesiyle doğabilecek gizlilik riski ile operasyonel fayda arasında politika değişikliğine açık bir mimari sağlamak.

## ADR-006: `BLUETOOTH_SCAN` ve `neverForLocation` Bayrağı
- **Durum:** Kabul edildi (Faz 0)
- **Karar:** Ana uygulamada `BLUETOOTH_SCAN` için `neverForLocation` bayrağı **kullanılmaz**. Faz 0 spike'ında iki derleme varyantı (`standard`: bayraksız, `nflTest`: `neverForLocation` bayraklı) ile gerçek cihazlarda manufacturer-data beacon'larının işletim sistemi tarafından süzülüp süzülmediği ölçülüp raporlanır.
- **Gerekçe:** Android 12+ cihazlarda `neverForLocation` bayrağının belirli beacon / manufacturer-data reklamlarını filtreleyebilmesi riskini doğrulamak ve konum temelli sighting akışıyla çelişmemek.

## ADR-007: Geçici Test Company ID Yapılandırması
- **Durum:** Kabul edildi (Faz 0)
- **Karar:** Bluetooth SIG resmi Company ID kaydı yapılana kadar geçici test Company ID değeri (`0xFFFF`) iş mantığına gömülmez; `BuildConfig` / `SpikeConfig` üzerinden yapılandırma sabiti olarak okunur.
- **Gerekçe:** Üretim öncesi tek noktadan değiştirilebilirlik ve test/üretim ayrımı.
