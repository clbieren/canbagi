# Denetim Notu — Faz 0 Modül 5 (`PendingIntent` Arka Plan Taraması)

- **Durum:** KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, **CİHAZDA TEST EDİLMEDİ**.
- **Dosyalar:** `AndroidManifest.xml`, `PendingIntentScanManager.kt`, `PendingScanLogFormatterTest.kt`, `MANUAL_TESTS_MODULE5.md`.

## 1. Neyi Doğruladım
- Android 14+ güvenlik kuralına uygun olarak explicit `Intent(context, PendingScanReceiver::class.java)` + `FLAG_MUTABLE` kullanıldı (sistem `EXTRA_LIST_SCAN_RESULT` ekleyebilsin diye).
- `PendingScanReceiver` `android:exported="false"` olarak kaydedildi ve Android 13+ `getParcelableArrayListExtra(..., ScanResult::class.java)` uyumlu yazıldı.
- Sonuçlar `SharedPreferences` + Logcat'e koordinatsız biçimde yazılıyor.

## 2. Neyi Doğrulayamadım
- Son uygulamalardan kaydırma ve `adb shell am kill` sonrası OEM davranışları (R-06) gerçek cihazda henüz ölçülmedi.

## 3. Kalan Riskler
- Bazı Çinli OEM'ler (Xiaomi/Oppo/Vivo/Huawei) son uygulamalardan kaydırma eylemini "Force stop" gibi işleyerek `PendingIntent` teslimatını kesebilir; bu durum `device_matrix.csv` üzerinde açıkça belgelenecektir.
