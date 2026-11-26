# Denetim Notu — Faz 0 Modül 4 (Foreground Service `connectedDevice`)

- **Durum:** KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, **CİHAZDA TEST EDİLMEDİ**.
- **Dosyalar:** `AndroidManifest.xml`, `SpikeBleForegroundService.kt`, `FgsUptimeCalculatorTest.kt`, `MANUAL_TESTS_MODULE4.md`.

## 1. Neyi Doğruladım
- Manifest'te `FOREGROUND_SERVICE` ve `FOREGROUND_SERVICE_CONNECTED_DEVICE` izinleri ile `android:foregroundServiceType="connectedDevice"` tanımlandı; `lintStandardDebug` izin/FGS tipi uyuşmazlığı bildirmedi.
- API 29+ için `startForeground(id, notification, FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)` çağrısı eklendi.
- `FgsUptimeTracker` birim testiyle normal nabız aralığı ve OEM Doze gecikme/duraklama tespiti doğrulandı.

## 2. Neyi Doğrulayamadım
- Gerçek cihazlarda (özellikle Xiaomi MIUI/HyperOS, Huawei EMUI, Samsung One UI) ekran kapalı Doze sırasında FGS'nin öldürülüp öldürülmediği (R-02) ve Android 14+ kısıtları (R-08) henüz ölçülmedi.

## 3. Kalan Riskler
- `Handler.postDelayed` Doze sırasında ertelenebilir; bu durum nabız boşluğu (`maxGapSeconds`) olarak özellikle görünür kılınmıştır. Gerçek cihazda BLE reklamı sürerken CPU nabzı gecikiyorsa bu fark ikinci cihaz taramasıyla ayırt edilmelidir.
