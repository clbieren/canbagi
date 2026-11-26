# Denetim Notu — Faz 0 Modül 3 (Extended Advertising & Coded PHY)

- **Durum:** KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, **CİHAZDA TEST EDİLMEDİ**.
- **Dosyalar:** `ExtendedBleTester.kt`, `ExtendedBleHelperTest.kt`, `MANUAL_TESTS_MODULE3.md`.

## 1. Neyi Doğruladım
- Faz 1 `FullPacketCodec` (`<= 160 B`, `isTest=true`, `plainLocation=null`) doğrudan Modül 3 Extended Advertising yayınına bağlandı.
- Donanım destek kapısı (`ExtendedBleHelper.canUseMode`) birim testle doğrulandı (`extAdvSupported`, `codedPhySupported`, `maxAdvDataLen` sınırları).
- Tarayıcı `setLegacy(false)` ve `PHY_LE_ALL_SUPPORTED` ile yapılandırıldı; koordinat veya kişisel veri üretilmedi/loglanmadı.

## 2. Neyi Doğrulayamadım
- Gerçek cihazlarda (özellikle orta/giriş seviyesi modellerde) `startAdvertisingSet` başarısı ve `PHY_LE_CODED` alım kararlılığı (R-05) henüz ölçülmedi.

## 3. Kalan Riskler
- Bazı Android 8–10 cihazlarında `isLeCodedPhySupported=true` dönse bile OEM Bluetooth yığını `ADVERTISE_FAILED_FEATURE_UNSUPPORTED` verebilir; gerçek cihaz matrisiyle doğrulanacaktır.
