# CanBağı — SOS Konum Akışı Denetimi (`AUDIT_SOS_LOCATION`)

**Tarih:** 2026-11-28 · **Faz:** 9.1 (Görev 4) · **Cihaz Durumu:** Fiziksel cihaz yok (`CİHAZ TESTİ BEKLİYOR`)

## 1. Kod Yolu İncelemesi
| Aşama | Dosya ve Satır | Davranış |
|---|---|---|
| Konum sağlayıcı bağlantısı | `android/app/src/main/java/com/canbagi/app/MainActivity.kt` (`VictimSosController` kurulumu) | `locationSource = PassiveNoOpLocationSource()` bağlıdır (`AndroidPlatformServices.kt`). Her zaman `null` döner; Fused veya `LocationManager.getLastKnownLocation` henüz bağlanmamıştır. |
| SOS tetikleme | `android/app/src/main/java/com/canbagi/app/domain/VictimSosController.kt` (`triggerSos()`) | `locationSource.lastKnownLocation()` çağrılır. `(0.0, 0.0)` Null Island reddedilir. Konum `null` olsa bile SOS **engellenmez**, yayın başlar. |
| Paket üretimi | `android/core/src/main/kotlin/com/canbagi/core/SosLifecycle.kt` (`startSos` → `emitPacket`) | `plainLocation = location` (`GeoPoint?`), `accuracyMeters = accuracyMeters` (`Int?`) `FullPacket`'e geçirilir. |
| Mini-beacon kodlama | `android/protocol/src/main/kotlin/com/canbagi/protocol/MiniBeaconCodec.kt` | `location == null` ise `HAS_LOC = 0` bayrağı yazılır, konum baytları atlanır; `accuracyMeters == null` ise `MINI_ACCURACY_UNKNOWN` (bilinmiyor) kodu yazılır. `(0,0)` ASLA yazılmaz. |
| Tam paket kodlama | `android/protocol/src/main/kotlin/com/canbagi/protocol/FullPacketCodec.kt` | `plainLocation == null` ise `HAS_LOC = 0` yazılır; doğruluk yoksa `null`/bilinmiyor gider. `fixAgeSeconds` alanı şu an protokol v1.1 paketinde yer almamaktadır (yalnızca UI durum notunda işaretlenir). |

## 2. Bulunan Açık Hatalar ve Düzeltmeler
| # | Bulunan Hata | Düzeltme | Doğrulayan Test |
|---|---|---|---|
| **L1** | Konum alınamadığında SOS konumsuz yayınlanıyordu ancak kullanıcıya `"Konum alınamadı"` uyarısı gösterilmiyordu. | `VictimSosUiState.locationStatusNote` eklendi; konum `null` ise `"Konum alınamadı — SOS konumsuz yayınlanıyor."` uyarısı `VictimSosSection`'da gösterilir. | `SosLocationAuditTest.g4_sosBroadcastsWithoutLocationAndWarnsUser` |
| **L2** | `LocationSnapshot.fixAgeSeconds` tamamen yok sayılıyordu; saatlerce eski konum taze gibi işleniyordu. | `STALE_LOCATION_THRESHOLD_SEC = 300` (5 dk) eşiği eklendi; daha eski konumda `isLocationStale = true` ve `"Eski konum (X dk önce) — güncel konum alınamadı."` uyarısı üretilir. | `SosLocationAuditTest.g4_staleLocationIsFlaggedAsStaleNotFresh` |
| **L3** | Hatalı/sahte sağlayıcıdan `(0.0, 0.0)` (Null Island) gelmesi durumunda engelleme yoktu. | `(0.0, 0.0)` geçersiz sayılıp `null` (konumsuz) olarak işlenir. | `SosLocationAuditTest.g4_zeroZeroNullIslandIsRejectedAsMissingLocation` |

## 3. Tasarım Kararı Bekleyen Noktalar (Kod Yazılmadı — KARAR BEKLİYOR)
1. **Gerçek cihaz konum sağlayıcısı:** Standart Android `LocationManager.getLastKnownLocation` (GMS gerektirmez, Huawei uyumlu) mu, yoksa Google Play `FusedLocationProviderClient` mı bağlansın? *(Öneri: GMS bağımlılığı olmaması için `LocationManager` + son bilinen konum; Fused opsiyonel).*
2. **Protokolde `fix_age` alanı:** Eski konum yaşı (`fixAgeSeconds`) yetkili panele de iletilmeli mi? Bu `PROTOCOL_V1_1` dışına çıkıp yeni opsiyonel TLV gerektirir *(Öneri: İlk 2-telefon demosundan sonra v1.2 opsiyonel TLV olarak değerlendirilsin)*.
3. **Eski konum eşiği:** 5 dakika (`300 s`) mı yoksa enkaz senaryosunda son bilinen konumun değerli olması nedeniyle 15–30 dakika mı kullanılmalı? *(Öneri: 5 dk üzeri UI'da "Eski konum" etiketiyle gösterilsin ama paketten silinmesin).*
