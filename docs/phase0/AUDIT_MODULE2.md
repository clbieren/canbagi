# Denetim Notu — Faz 0 Modül 2 (Legacy Advertising & `neverForLocation`)

- **Durum:** KODLANDI + DERLENDİ + BİRİM TEST GEÇTİ, **CİHAZDA TEST EDİLMEDİ**.
- **Dosyalar:** `ScanRecordParser.kt`, `LegacyBleTester.kt`, `ScanRecordParserTest.kt`, `MANUAL_TESTS_MODULE2.md`.

## 1. Neyi Doğruladım
- Faz 1 `MiniBeaconCodec` (19B yük, `isTest=true`, `location=null`) doğrudan Modül 2 yayıncısına bağlandı.
- `ScanRecordParser` ham AD yapılarını çözümleyip 3B `Flags` varlığını, toplam aktif bayt uzunluğunu (26B <= 31B) ve little-endian Company ID'yi birim testle doğruladı; kesik/bozuk AD yapısında çökmeden `malformedTruncated=true` dönüyor.
- Geçici test Company ID ve servis UUID `SpikeConfig` (`BuildConfig`) üzerinden okunuyor (ADR-007); `standard` manifestte `neverForLocation` yok (ADR-006).
- Koordinat, kişisel veri veya `ACTION_CALL`/`CALL_PHONE` yok.

## 2. Neyi Doğrulayamadım
- Gerçek cihazlarda `startAdvertising` başarı/hata kodları ve OEM'lerin 3B `Flags` ekleme davranışı (R-03) henüz ölçülmedi.
- Android 12+ cihazlarda `nflTest` varyantının manufacturer-data beacon'ı süzüp süzmediği (R-04) henüz ölçülmedi.

## 3. Kalan Riskler
- Bazı eski cihazlarda `setConnectable(true)` ile Scan Response birleştiğinde farklı OEM davranışları görülebilir; cihaz testinde `includeScanResponse=false` ile de karşılaştırma yapılabilir.
