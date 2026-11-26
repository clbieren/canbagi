# Elle Cihaz Test Adımları — Modül 4 (Foreground Service `connectedDevice` ve Ekran Kapalı Süreklilik)

- **Amaç:** `foregroundServiceType="connectedDevice"` FGS ile ekran kapalıyken BLE yayın ve taramanın OEM (Samsung, Xiaomi, Huawei, Oppo vb.) tarafından ne kadar süre kesintisiz sürdürüldüğünü ölçmek (R-02, R-08).
- **Gereksinim:** 2 Android cihaz (Cihaz A: FGS Yayın+Tarama, Cihaz B: İkinci cihazda gözlem/Logcat).

## Adımlar
1. Cihaz A'da tüm BLE ve bildirim (`POST_NOTIFICATIONS`) izinlerini verin.
2. **Modül 4 -> FGS Başlat (Yayın + Tarama)** düğmesine ön plandan basın (Android 14+ kısıtı gereği arka plandan değil).
   - Bildirim çubuğunda kalıcı test bildirimi görünmeli.
3. Ekranı kapatın ve telefonu 30–60 dakika hareketsiz bırakın (Doze girişini gözlemlemek için şarjda olmadan).
4. Cihaz B'de Modül 2 taramasıyla Cihaz A'nın yayınının 10., 20., 30., 60. dakikalarda hâlâ gelip gelmediğini kontrol edin.
5. Test sonunda `adb logcat -d -s CANBAGI_SPIKE | findstr MODULE4` çıktısını kaydedin.
6. `fgs_screen_off_min` sütununa kesintisiz çalışma dakikasını ve OEM pil optimizasyonu durumunu `docs/phase0/device_matrix.csv` içine yazın.
