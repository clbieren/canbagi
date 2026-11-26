# Denetim Notu — Faz 0 Modül 6 (GATT Bağlantı Testi & Hata 133/Status 8)

- **Durum:** KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, **CİHAZDA TEST EDİLMEDİ**.
- **Dosyalar:** `SpikeConfig.kt`, `GattStatsTracker.kt`, `GattSpikeTester.kt`, `GattStatsTrackerTest.kt`, `MANUAL_TESTS_MODULE6.md`.

## 1. Neyi Doğruladım
- `connectGatt(..., autoConnect = false, ..., TRANSPORT_LE)`, `requestMtu(247)`, `discoverServices()`, `readCharacteristic()`, `FullPacketCodec.decode()` ve `close()` yaşam döngüsü yerel Android BLE API ile kuruldu (ADR-003).
- Android 13+ (API 33+) yeni `onCharacteristicRead(gatt, ch, value, status)` geri çağrısı ile eski API 26–32 geri çağrısı birlikte desteklendi.
- **Düzeltme Turu 1:** Tüm durum geçişleri Android'den bağımsız tek seri yürütücülü `GattBenchmarkCoordinator` sınıfına taşındı; `attemptToken` + `attemptActive` koruması ile 50 tekrarlı çok-threadli timeout+callback yarışı, çift callback, Hata 133 kopması ve orta-deneme `stop()` senaryoları `GattBenchmarkCoordinatorTest` (4 test) ile kanıtlandı.
- `GattStatsTracker` başarı yüzdesi, 133/8 hata sayıları, ortalama süre ve üstel geri çekilme (300ms..5000ms) birim testle doğrulandı.

## 2. Neyi Doğrulayamadım
- Gerçek cihaz çiftlerinde (özellikle Samsung/Xiaomi/MediaTek/Qualcomm çapraz eşleşmelerde) Hata 133 / Status 8 oranı (R-01) henüz ölçülmedi.

## 3. Kalan Riskler
- `BluetoothGatt.close()` sonrası bazı eski Android cihazlarında kısa süre içinde yeniden bağlanırken 133 hatası görülebilir; bu yüzden her deneme arasında en az 300ms (hata sonrası üstel 400..5000ms) bekleme konuldu.
