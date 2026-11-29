# CanBağı — Saat ve Süre Hesabı Denetimi (`AUDIT_CLOCKS.md`)

**Tarih:** 2026-11-29 · **Faz:** 9.5 (G3) · **Kural:** Tüm süre hesapları (`fix_age`, `age_min`, son yayın sayacı, TTL, çağrı süresi, hız sınırları) derin uykuda da ilerleyen `SystemClock.elapsedRealtime()` / `elapsedRealtimeNanos()` (veya `Clock.monotonicMs()`) kullanmalıdır; `uptimeMillis()` ve duvar saati `currentTimeMillis()` süre hesabında KULLANILMAZ.

## 1. Tarama Özeti
- **`SystemClock.uptimeMillis()` kullanımı (tüm `src/main`):** `0` bulgu.
- **`System.currentTimeMillis()` kullanımı:**
  - **Düzeltilen bulgu (1 adet):** `android/core/src/main/kotlin/com/canbagi/core/SosLifecycle.kt:50` — varsayılan `monotonicMsProvider` lambdası `{ System.currentTimeMillis() }` yerine monoton `{ System.nanoTime() / 1_000_000L }` olarak düzeltildi (Android'de `SystemClockImpl.monotonicMs()` = `SystemClock.elapsedRealtime()` geçirilir).
  - **Doğru duvar saati kullanımları (süre hesabı değil):**
    - `AndroidPlatformServices.kt:32` — `epochSecondsHint()` (protokol ipucu)
    - `MainActivity.kt:340` — KVKK rıza onay zaman damgası
    - `ExtendedBleTester.kt:115`, `GattSpikeTester.kt:207` — test paketi epoch ipucu
    - `server/` (`JwtAuth.kt`, `ServerAuthAndTotp.kt`, `UploadValidationPipeline.kt`, `Application.kt`, `CreateUserCli.kt`, `Main.kt`) — sunucu JWT/TOTP/DB UTC epoch saatleri

## 2. Süre Hesapları Doğrulama Tablosu
| Süre Hesabı | Kaynak Dosya | Kullanılan Saat | Durum |
|---|---|---|---|
| `fix_age` (konum yaşı) | `AndroidLocationSource.kt` | `SystemClock.elapsedRealtimeNanos()` | UYUMLU |
| `age_min` (çağrı yaşı) | `SosLifecycle.kt` + `SystemClockImpl` | `Clock.monotonicMs()` → `elapsedRealtime()` | DÜZELTİLDİ & UYUMLU |
| Son yayın sayacı & durgunluk | `AndroidBleTransports.kt`, `VictimSosController.kt` | `SystemClock.elapsedRealtime()` / `Clock.monotonicMs()` | UYUMLU |
| Çağrı süresi & hız sınırları | `VictimSosController.kt`, `Phase2Screens.kt` | `Clock.monotonicMs()` / `SystemClock.elapsedRealtime()` | UYUMLU |
| Koruma Modu nabız & seans olayları | `ProtectionModeService.kt`, `MainActivity.kt` | `SystemClock.elapsedRealtime()` | UYUMLU |
| Tarama yeniden başlatma sınırı (G6) | `ScanRestartGuard.kt` | `Clock.monotonicMs()` | UYUMLU |

## 3. Derin Uyku Doğrulaması
`DeepSleepClockResilienceTest` iki katmanda doğrular:
1. Sahte `Clock` ile 3 saatlik derin uyku (monotonik saat +10.800 sn ilerlerken `uptime` sabit kalır) → `age_min`, `evaluateBroadcastLiveness` ve `fix_age` doğru ilerler.
2. Robolectric `ShadowSystemClock.deepSleep` simülasyonunda `SystemClockImpl.monotonicMs()` derin uyku süresini içerir (`elapsedRealtime` ilerler, `uptimeMillis` ilerlemez).
