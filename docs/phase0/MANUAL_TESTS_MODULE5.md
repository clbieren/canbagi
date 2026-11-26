# Elle Cihaz Test Adımları — Modül 5 (`PendingIntent` Tabanlı Filtreli Arka Plan Taraması)

- **Amaç:** Uygulama süreçten düştükten sonra donanım filtreli BLE `PendingIntent` taramasının cihazı uyandırıp sonuç teslim edip etmediğini 2 ayrı süreç sonlandırma senaryosunda ölçmek (R-06).
- **Önemli Not:** "Force stop" (Zorla durdur) Android tasarım gereği tüm alıcıları ve `PendingIntent` teslimatını keser; bu nedenle hata sayılmaz, yalnızca ayrı gözlem olarak notlanır.

## Senaryo A — Son Uygulamalardan Kaydırma (`pending_swipe_ok`)
1. Cihaz A'da Modül 2 Legacy Yayını başlatın.
2. Cihaz B'de **Modül 5 -> Sayacı Sıfırla -> PendingIntent Tarama Başlat** düğmesine basın.
3. Cihaz B'de uygulamayı Son Uygulamalar (Recents) ekranından yukarı kaydırarak kapatın.
4. 2 dakika bekleyin. `adb logcat -d -s CANBAGI_SPIKE | findstr MODULE5_PENDING_RX` ile sonuç gelip gelmediğini kontrol edin ve uygulamayı yeniden açıp sayaç değerini doğrulayın.

## Senaryo B — `adb shell am kill` (`pending_am_kill_ok`)
1. Cihaz B'de PendingIntent taraması kayıtlı iken uygulamayı arka plana alın (Home tuşu).
2. Bilgisayardan `adb shell am kill com.canbagi.app` komutunu çalıştırın.
3. 2 dakika bekleyin. `MODULE5_PENDING_RX` loglarının gelip gelmediğini doğrulayın.
4. Sonuçları `docs/phase0/device_matrix.csv` (`pending_swipe_ok`, `pending_am_kill_ok`) sütunlarına yazın.
