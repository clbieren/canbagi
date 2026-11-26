# Faz 0 Raporu — CanBağı Cihaz ve Fizibilite Spike'ı

- **Durum:** DEVAM EDİYOR (Henüz gerçek cihaz ölçümü girilmedi)
- **Cihaz Matrisi CSV:** [device_matrix.csv](device_matrix.csv)
- **Ham Loglar:** `docs/phase0/logs/`

## 1. Test Edilen Cihazlar
*(Gerçek cihaz testleri tamamlandıkça doldurulacak.)*

## 2. Modül Bazlı Bulgular

### Modül 1 — Donanım ve BLE Yetenek Tarayıcısı
- **Durum:** DERLENDİ+TEST GEÇTİ (`standard` + `nflTest`, 3 birim test geçti, lint 0 hata), CİHAZDA TEST EDİLMEDİ.

### Modül 2 — Legacy Advertising (≤31 B), Scan Response ve `neverForLocation` Karşılaştırması
- **Durum:** KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, CİHAZDA TEST EDİLMEDİ. Test kılavuzu: [MANUAL_TESTS_MODULE2.md](MANUAL_TESTS_MODULE2.md).

### Modül 3 — Extended Advertising ve Coded PHY (LE Long Range)
- **Durum:** KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, CİHAZDA TEST EDİLMEDİ. Test kılavuzu: [MANUAL_TESTS_MODULE3.md](MANUAL_TESTS_MODULE3.md).

### Modül 4 — Foreground Service (`connectedDevice`) ve Ekran Kapalı Süreklilik
- **Durum:** KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, CİHAZDA TEST EDİLMEDİ. Test kılavuzu: [MANUAL_TESTS_MODULE4.md](MANUAL_TESTS_MODULE4.md).

### Modül 5 — `PendingIntent` Tabanlı Filtreli Arka Plan Taraması
- **Durum:** KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, CİHAZDA TEST EDİLMEDİ. Test kılavuzu: [MANUAL_TESTS_MODULE5.md](MANUAL_TESTS_MODULE5.md).
- **Not:** Süreç sonlandırma iki ayrı senaryoda ölçülür: (a) Son uygulamalardan kaydırma, (b) `adb shell am kill com.canbagi.app`. "Force stop" (Zorla durdur) Android tasarım gereği tüm alıcıları ve `PendingIntent` teslimatını kestiği için ayrı senaryo olarak notlanır ve hata sayılmaz.

### Modül 6 — GATT Bağlantı Başarısı ve Hata 133 / Status 8 Oranı
- **Durum:** KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, CİHAZDA TEST EDİLMEDİ. Test kılavuzu: [MANUAL_TESTS_MODULE6.md](MANUAL_TESTS_MODULE6.md).

### Modül 7 — Pil Ölçümü (1 Saat, Ekran Kapalı Yayın)
- **Durum:** KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, CİHAZDA TEST EDİLMEDİ. Test kılavuzu: [MANUAL_TESTS_MODULE7.md](MANUAL_TESTS_MODULE7.md).
- **Ölçüm Protokolü:** En az 2 cihazda, ekran kapalı, yayın modunda 1 saat; başlangıç/bitiş pil yüzdesi, pil sıcaklığı (°C), hücresel/Wi-Fi ağ durumu ve uçak modu açık/kapalı bilgisi kaydedilir.

## 3. Neyi Garanti Edebiliriz / Edemeyiz Listesi
*(Faz 0 gerçek cihaz ölçümleri tamamlandıktan sonra kanıtlara dayalı olarak doldurulacaktır.)*
