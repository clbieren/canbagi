# Denetim Notu — Faz 2 Android Çekirdeği (`:app` B2, B3, B4)

- **Durum:** KODLANDI + DERLENDİ + JVM BİRİM TESTLERİ GEÇTİ + R8 RELEASE GEÇTİ, **CİHAZ TESTİ BEKLİYOR**.
- **Bileşenler:**
  - **B2 Soyutlama:** `CanBagiAbstractions.kt` (`BleAdvertiser`, `BleScanner`, `GattServerTransport`, `GattClientTransport`, `LocalStore`, `SignerProvider`, `LocationSource`, `Clock`, `ConnectivityMonitor`, `UploadApi`, `EmergencyDialer`, `AdvertisingStrategySelector`), `VictimSosController.kt`, `OutboxUploader`.
  - **B3 Android Uygulamaları (CİHAZ TESTİ BEKLİYOR):** `AndroidPacketSigner` (Keystore ECDSA P-256, StrongBox -> TEE fallback), `KeystoreDbKeyWrapper` (AES-256-GCM DB anahtarı sarmalama), `CanBagiDatabase` + `RoomSqlCipherLocalStore` (4 tablo: `messages`, `sightings`, `outbox`, `acks`; şema dışa aktarımı `android/app/schemas/.../1.json`), `ProtectionModeService` (`connectedDevice` FGS, `PowerStateMachine`, `BOOT_COMPLETED` YOK), `AndroidBleTransports` (zorunlu `ScanFilter`, tek-thread `Handler` seri GATT istemcisi, Nordic YOK — ADR-003), `AndroidPlatformServices` (`ConnectivityMonitor`, `OutboxSyncWorker` WorkManager, `FakeInMemoryUploadApi`, `AndroidEmergencyDialer` yalnızca `ACTION_DIAL`).
  - **B4 Compose Arayüzü:** `Phase2Screens.kt` + `MainActivity.kt` (Afetzede + Gönüllü + Faz 0 Spike sekmeleri, Türkçe `strings.xml`, büyük yazı / yüksek kontrast / `contentDescription`, TEST etiketi, koordinat loglama yok).
- **Enstrümantasyon Testi (CİHAZ TESTİ BEKLİYOR, koşulmadı):** `AndroidKeystoreAndSqlCipherInstrumentedTest.kt`.
- **Yasak Kontrolü:** `AfetMesh=0`, `ACTION_CALL=0`, `CALL_PHONE=0` (kod/manifest), `neverForLocation` yalnızca `nflTest`, `AesGcmLocationSealer` ana/release kaynaklarında `0`, gerçek REST istemcisi YOK, `BOOT_COMPLETED` manifestte YOK.
