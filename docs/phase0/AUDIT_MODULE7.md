# Denetim Notu — Faz 0 Modül 7 (Pil Ölçümü & Spike UI Kontrol Bağlantısı)

- **Durum:** KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, **CİHAZDA TEST EDİLMEDİ**.
- **Dosyalar:** `BatteryBenchmarkRecorder.kt`, `BatteryBenchmarkRecorderTest.kt`, `MainActivity.kt`, `AndroidManifest.xml`, `MANUAL_TESTS_MODULE7.md`.

## 1. Neyi Doğruladım
- Pil yüzdesi, sıcaklık (°C), şarj durumu, uçak modu ve Wi-Fi/hücresel ağ özeti `BatteryBenchmarkRecorder` ile kaydediliyor; `BatteryBenchmarkCalculator` 1 saatlik düşüş oranını ve geçersizlik uyarılarını (şarj takılı, <55 dk, pil artışı) birim testle doğruladı.
- `MainActivity.kt` içinde Modül 1–7'nin tamamı sade test kontrol kartlarıyla bağlandı; `DisposableEffect` ile yaşam döngüsü bitiminde BLE/GATT kaynakları serbest bırakılıyor.
- Koordinat, kişisel veri, `ACTION_CALL` veya `CALL_PHONE` yok.

## 2. Neyi Doğrulayamadım
- En az 2 gerçek cihazda 1 saatlik ekran kapalı pil düşüşü ve uçak modu kıyası (R-07) henüz ölçülmedi.

## 3. Kalan Riskler
- Uygulama 1 saat içinde OEM tarafından süreçten düşürülürse `elapsedRealtime` yeniden başlamaz (cihaz yeniden başlamadığı sürece) ve başlangıç kaydı `SharedPreferences`'ta saklandığı için bitiş hesabı yapılabilir; ancak yayın durduysa ölçüm geçersiz olur — bu yüzden Modül 4 nabız kayıtlarıyla birlikte değerlendirilmelidir.
