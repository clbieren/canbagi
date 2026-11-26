# Elle Cihaz Test Adımları — Modül 7 (1 Saat Ekran Kapalı Yayın Pil Ölçümü)

- **Amaç:** En az 2 gerçek cihazda ekran kapalı BLE yayın modunda 1 saatlik pil tüketimini (`%/saat`), pil sıcaklığı değişimini (°C) ve uçak modu açık vs kapalı farkını ölçmek (R-07).
- **Gereksinim:** En az 2 Android cihaz (şarj kablosu takılı OLMAMALI, başlangıç pili %30–%90 arası önerilir).

## Adımlar
1. Cihazın şarj kablosunu çıkarın; gereksiz arka plan uygulamalarını kapatın.
2. **Modül 4 -> FGS Başlat** düğmesiyle ekran kapalı yayını başlatın (veya yalnızca yayın için FGS `ADV_ONLY`).
3. **Modül 7 -> Ölçümü Başlat** düğmesine basın; başlangıç pil yüzdesi, sıcaklık ve uçak modu durumunu onaylayın.
4. Ekranı kapatın ve telefonu 60 dakika boyunca açmadan bırakın.
5. 60 dakika sonunda ekranı açın, **Modül 7 -> Bitir ve Hesapla** düğmesine basın, ardından **Modül 4 -> FGS Durdur** ile yayını kapatın.
6. Aynı testi ikinci turda **Uçak Modu AÇIK + Bluetooth AÇIK** koşulunda tekrarlayın (baz istasyonu arama tüketimini BLE tüketiminden ayırmak için).
7. Çıktıyı (`MODULE7_BAT_END`) `docs/phase0/device_matrix.csv` içindeki `battery_pct_per_hr` ve `battery_test_notes` sütunlarına işleyin.
