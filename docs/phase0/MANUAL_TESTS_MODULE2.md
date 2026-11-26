# Elle Cihaz Test Adımları — Modül 2 (Legacy Advertising, Scan Response ve `neverForLocation`)

- **Amaç:** (1) 19 baytlık Mini-Beacon + Scan Response yayınının 31 bayt sınırında hata (`ADVERTISE_FAILED_DATA_TOO_LARGE`) vermeden çalıştığını, (2) Android'in ham `ScanRecord.bytes` içine otomatik 3B `Flags` ekleyip eklemediğini (R-03), (3) `standard` ve `nflTest` (`neverForLocation`) varyantlarının aynı yayını yakalayıp yakalamadığını (R-04) gerçek cihazlarda ölçmek.
- **Gereksinim:** 2 Android cihaz (Cihaz A: Yayınlayıcı, Cihaz B: Tarayıcı).

## Adımlar
1. Cihaz A'ya `standard` APK'sını kurun (`assembleStandardDebug`).
2. Cihaz B'ye hem `standard` (`com.canbagi.app`) hem `nflTest` (`com.canbagi.app.nfltest`) APK'larını yan yana kurun.
3. Her iki cihazda Bluetooth'u açın ve gerekli izinleri verin.
4. Cihaz A'da **Modül 2 -> Legacy Yayın Başlat** düğmesine basın.
   - Beklenen: `Yayın aktif (19B yük, seq=0, scanResp=true)`. `DATA_TOO_LARGE` alınmamalı.
5. Cihaz B'de önce **CanBağı Spike (standard)** uygulamasını açın -> **Modül 2 -> Legacy Tarama Başlat**.
   - 15–30 saniye bekleyin. Logcat'te `CANBAGI_SPIKE` / `MODULE2_SCAN_RX` satırını kaydedin.
   - Kaydedilecek alanlar: `activeBytes`, `flags3B`, `payloadBytes`, `rssi`, `seq`.
6. Cihaz B'de `standard` taramasını durdurun, **CanBağı Spike (NFL)** (`nflTest`) uygulamasını açın -> **Modül 2 -> Legacy Tarama Başlat**.
   - 30 saniye bekleyin. Aynı yayının yakalanıp yakalanmadığını gözlemleyin.
7. Sonuçları `docs/phase0/device_matrix.csv` içindeki `legacy_adv_ok`, `flags_auto_3b`, `nfl_filtered_beacon` sütunlarına ve ham logu `docs/phase0/logs/` altına yazın.
