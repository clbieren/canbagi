# Teknik ve Cihaz/OEM Risk Kaydı — CanBağı

Bu belge, özellikle Android BLE ve OEM kaynaklı sahada gözlenen veya beklenen riskleri, doğrulama durumlarını ve azaltma stratejilerini izler.

| ID | Risk | Etki | Durum | Azaltma / Test Planı |
|----|------|------|-------|----------------------|
| R-01 | **BLE GATT Hata 133 / Status 8** | Kısa karşılaşma penceresinde tam paket çekilemez | `[DOĞRULANMADI]` (Faz 0 Modül 6'da ölçülecek) | `autoConnect=false`, üstel geri çekilme, yeniden deneme, gerekirse Faz 2'de Nordic BLE Library |
| R-02 | **OEM Arka Plan / FGS Öldürme** (Xiaomi, Huawei, Samsung, Oppo) | Ekran kapalıyken BLE yayın veya tarama durur | `[DOĞRULANMADI]` (Faz 0 Modül 4 & 5'te ölçülecek) | `foregroundServiceType="connectedDevice"`, pil optimizasyonu muafiyeti, cihaz matrisiyle sınırların belgelenmesi |
| R-03 | **Legacy Advertising 31 Bayt Sınırı ve Otomatik `Flags` (3B)** | Android bazı cihazlarda 3B `Flags` eklerse 28 B üzeri yük `ADVERTISE_FAILED_DATA_TOO_LARGE` verir | `[DOĞRULANMADI]` (Faz 0 Modül 2'de ölçülecek) | Ham `ScanRecord.bytes` ile doğrulama; mini-beacon toplamı Flags dahil ≤26 B tutulur |
| R-04 | **`neverForLocation` Bayrağının Beacon Süzmesi** | Manufacturer-data tabanlı mini-beacon'lar Android 12+ taramada görünmeyebilir | `[DOĞRULANMADI]` (Faz 0 Modül 2'de `standard` vs `nflTest` ile ölçülecek) | Varsayılan manifestte `neverForLocation` kullanmama (ADR-006) |
| R-05 | **Extended Advertising / Coded PHY Cihaz Desteği Eksikliği** | Eski veya giriş seviyesi cihazlar Extended Adv / Coded PHY desteklemez | `[DOĞRULANMADI]` (Faz 0 Modül 1 & 3'te ölçülecek) | Legacy 1M mini-beacon temel katman; Extended/Coded PHY opsiyonel ek katman |
| R-06 | **`PendingIntent` Taramasının OEM Kısıtları** | Uygulama kapatıldıktan sonra donanım filtreli tarama sonucu gelmeyebilir | `[DOĞRULANMADI]` (Faz 0 Modül 5'te ölçülecek) | Son uygulamalardan kaydırma vs `adb shell am kill` ayrı test edilir (Force stop Android tasarım gereği alıcıları durdurur, hata sayılmaz) |
| R-07 | **Ekran Kapalı Yayın Sırasında Yüksek Pil Tüketimi** | CPU uyanık kalması, baz istasyonu arama veya agresif tarama pili hızla tüketir | `[DOĞRULANMADI]` (Modül 7 kodlandı, cihazda ölçülecek) | Uçak modu + BT açık kıyaslaması; Faz 5'te kademeli güç durum makinesi kalibrasyonu |
| R-08 | **Android 14+ FGS Başlatma Kısıtları** | Arka plandan `connectedDevice` FGS başlatılamayabilir | `[DOĞRULANMADI]` (Modül 4 kodlandı, cihazda ölçülecek) | Koruma modunun kullanıcı etkileşimiyle ön plandan başlatılması |
| R-09 | **Tam Pakette Asimetrik Konum Mühür Bütçesi** | Üretimde `COARSE_PLAIN_PRECISE_SEALED` için asimetrik mühür (~56 B) seçildiğinde değişken alan bütçesi daralır | `[AZALTILDI — v1.1]` (Protokol v1.1'de Tam Paket tavanı 200 B'a çıkarıldı: 129 B sabit + 71 B değişken alan) | 56 B asimetrik mühür + 15 B not/TLV 200 B içine sığar; üretim şeması ADR-005 ile kesinleşecek |
| R-10 | **`k_cihaz` Sağlama ve Çevrimdışı İlk Kurulum** | Keystore simetrik anahtar dışa aktarılamaz; internetsiz ilk kurulumda sunucuyla paylaşılan HMAC etiketi üretilemez | `[AÇIK — FAZ 3 KARARI]` (ADR-010) | Faz 3'te ön-kayıt + çevrimdışı fallback politikası belirlenecek |
