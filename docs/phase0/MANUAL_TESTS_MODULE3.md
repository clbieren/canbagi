# Elle Cihaz Test Adımları — Modül 3 (Extended Advertising ve Coded PHY)

- **Amaç:** Cihazların BLE 5.0 Extended Advertising (LE 1M ve LE Coded PHY) ile <=160 B Tam Paket yayınlama ve `setLegacy(false)` + `PHY_LE_ALL_SUPPORTED` ile alma davranışını ölçmek (R-05).
- **Gereksinim:** 2 Android cihaz (Modül 1 çıktısında `ext_adv` ve `coded_phy` değerleri kaydedilmiş olmalı).

## Adımlar
1. Cihaz A'da **Modül 3 -> Extended LE 1M Yayın Başlat** düğmesine basın.
   - Cihaz Extended desteklemiyorsa uyarı mesajı beklenir (çökmemeli).
2. Cihaz B'de **Modül 3 -> Extended Tarama Başlat** düğmesine basın.
   - 30 saniye içinde `MODULE3_EXT_RX` ve `PHY=LE_1M/LE_1M` alınıp alınmadığını kaydedin.
3. Cihaz A'da yayını durdurup **Extended Coded PHY Yayın Başlat** düğmesine basın.
   - Cihaz B'de `PHY=LE_CODED/LE_CODED` alınıp alınmadığını kaydedin.
4. Sonuçları `docs/phase0/device_matrix.csv` (`ext_adv_rx_ok`, `coded_phy_rx_ok`) sütunlarına ve ham Logcat çıktısını `docs/phase0/logs/` altına yazın.
