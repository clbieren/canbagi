# Elle Cihaz Test Adımları — Modül 6 (GATT Bağlantı Başarısı ve Hata 133 / Status 8 Oranı)

- **Amaç:** İki cihaz arasında 10 ardışık GATT bağlantısı kurarak `<=160 B` Tam Paket okuma başarı oranını, `status=133` ve `status=8` hata sıklığını ve ortalama süreyi ölçmek (R-01; Faz 2'de Nordic BLE Library kararının kanıtı).
- **Gereksinim:** 2 Android cihaz (Cihaz A: GATT Sunucu + Legacy Scan Response yayını, Cihaz B: GATT İstemci).

## Adımlar
1. Cihaz A'da önce **Modül 6 -> GATT Sunucu Başlat**, ardından **Modül 2 -> Legacy Yayın Başlat** düğmelerine basın (Scan Response içinde `TEST_SERVICE_UUID` yayınlanır).
2. Cihaz B'de **Modül 6 -> 10 Denemelik GATT Testi Başlat** düğmesine basın.
3. 10 deneme tamamlanana kadar cihazları ~1–2 metre mesafede sabit tutun (ayrıca ikinci turda ~10 metre mesafede tekrarlayın).
4. `adb logcat -d -s CANBAGI_SPIKE | findstr MODULE6` çıktısını `docs/phase0/logs/` altına kaydedin.
5. `gatt_success_pct`, `gatt_err133_count`, `gatt_avg_ms` değerlerini `docs/phase0/device_matrix.csv` dosyasına işleyin.
