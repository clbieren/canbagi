# CanBağı — Saat ve Süre Hesabı Denetimi (`AUDIT_CLOCKS.md`)

**Tarih:** 2026-11-30 · **Faz:** 9.5 (G3) + **9.6 (G1)** · **Kural:** Android'de `System.nanoTime()` (`CLOCK_MONOTONIC`) ve `SystemClock.uptimeMillis()` derin uykuda **ilerlemez**. Tüm süre hesapları (`fix_age`, `age_min`, son yayın sayacı, TTL, çağrı süresi, hız sınırları) derin uykuyu sayan `SystemClock.elapsedRealtime()` / `elapsedRealtimeNanos()` (`CLOCK_BOOTTIME`) veya `SystemClockImpl` üzerinden enjekte edilen `Clock` ile yapılmalıdır.

## 1. Tarama ve Düzeltme Özeti
- **`SystemClock.uptimeMillis()` kullanımı (tüm `src/main`):** `0` bulgu.
- **`System.nanoTime()` kullanımı (tüm `src/main`):** `0` bulgu (**Faz 9.6 G1 düzeltmesi:** `SosLifecycle.kt:50` varsayılan `monotonicMsProvider = { System.nanoTime() / 1_000_000L }` ve `epochSecHintProvider` varsayılanları tamamen **KALDIRILDI**; her iki saat parametresi artık derleme zamanında **ZORUNLU**).
- **Duvar saati `System.currentTimeMillis()`:** Yalnızca epoch/duvar zaman damgalarında (`epochSecondsHint`, KVKK rıza onay zamanı, sunucu JWT/TOTP/DB UTC saatleri) kullanılır; süre hesabında **0** kullanım.

## 2. Sınıf Sınıf Saat Enjeksiyonu Tablosu (`:core`, `:protocol`, `:app`)
| Modül | Sınıf | Saat Girdisi | Varsayılan Saat Var mı? | Android Uygulamasındaki Enjeksiyon |
|---|---|---|---|---|
| `:core` | `SosLifecycle` | `monotonicMsProvider: () -> Long`, `epochSecHintProvider: () -> Long` | **YOK (zorunlu)** | `VictimSosController` → `SystemClockImpl` (`elapsedRealtime`) |
| `:core` | `SightingAggregator` | `monotonicMsProvider: () -> Long` | **YOK (zorunlu)** | `VolunteerCapturePipeline` / `VolunteerPipeline` → `SystemClockImpl` |
| `:core` | `InMemoryMessageStore` / `MessageStore` (TTL) | `nowMs: Long` (metot parametresi) | **YOK (zorunlu)** | `VolunteerCapturePipeline` / `RoomSqlCipherLocalStore` → `SystemClockImpl` |
| `:core` | `PowerStateMachine` | Saf durum makinesi (pil yüzdesi; saat bağımlılığı yok) | Yok | N/A |
| `:core` | `OutboxPolicy` | Saf bekleme hesabı (deneme sayısı → ms; saat bağımlılığı yok) | Yok | N/A |
| `:core` | `SearchEngine` / `SyncEngine` / `SyncCodec` | Saf işlevler (saat çağrısı yok) | Yok | N/A |
| `:protocol` | `FullPacketCodec`, `MiniBeaconCodec`, `SightingRecordCodec`, `CommandPacketCodec`, `AutoTriggerMachine`, `SeqWrapHelper` | Saf codec/model (dışarıdan verilen zaman/süre değerleri; saat çağrısı yok) | Yok | N/A |
| `:app/domain` | `VictimSosController` | `clock: Clock` | **YOK (zorunlu)** | `MainActivity` → `SystemClockImpl()` (`elapsedRealtime`) |
| `:app/domain` | `VolunteerCapturePipeline` / `VolunteerPipeline` | `clock: Clock` | **YOK (zorunlu)** | `MainActivity` → `SystemClockImpl()` (`elapsedRealtime`) |
| `:app/domain` | `VerifiedOutboxSyncer` / `OutboxUploader` | `clock: Clock` | **YOK (zorunlu)** | `MainActivity`, `ProtectionModeService`, `OutboxSyncWorker` → `SystemClockImpl()` |
| `:app/domain` | `ScanRestartGuard` | `clock: Clock` | **YOK (zorunlu)** | `AndroidBleScanner` → `SystemClockImpl()` (`elapsedRealtime`) |
| `:app/domain` | `GattRetryCoordinator` | `scheduleDelayed: (Long, () -> Unit) -> Unit` | **YOK (zorunlu)** | `AndroidGattClientTransport` → `Handler.postDelayed` |
| `:app/domain` | `UploadTrigger` | Olay tabanlı (saat bağımlılığı yok) | Yok | N/A |
| `:app/platform` | `SystemClockImpl` | `SystemClock.elapsedRealtime()` | Android doğrudan | Kök `Clock` sağlayıcısı (`CLOCK_BOOTTIME`) |
| `:app/platform` | `AndroidLocationSource` | `LocationProviderGateway.nowElapsedRealtimeNanos()` | **YOK (zorunlu)** | `AndroidLocationManagerGateway` → `SystemClock.elapsedRealtimeNanos()` |
| `:app/platform` | `AndroidBleAdvertiser` | `SystemClock.elapsedRealtime()` | Android doğrudan | `onStartSuccess` / `startAdvertising` canlılık damgası |
| `:app/platform` | `ProtectionModeService` / `FgsUptimeTracker` | `SystemClock.elapsedRealtime()` | Android doğrudan | `heartbeatRunnable` & `uptimeTracker.start` |

## 3. Robolectric 3 Saatlik Derin Uyku Doğrulaması
`DeepSleepClockResilienceTest.allCoreAndDomainClassesCount3HoursOfRobolectricDeepSleepAccuratelyViaSystemClockImpl` testi `ShadowPausedSystemClock.deepSleep(3 * 3_600_000L)` ile `uptimeMillis` donmuşken `elapsedRealtime`'ı 3 saat ilerletir ve şu 6 bileşenin tamamını `SystemClockImpl` enjeksiyonuyla doğrular:
1. `SosLifecycle` (`age_min = 180 dk`)
2. `VictimSosController` (`secondsSinceLastSuccess >= 10800 sn`, `isStalled = true`)
3. `AndroidLocationSource` (`fix_age >= 10800 sn`)
4. `InMemoryMessageStore` (2 saatlik TTL 3 saatlik derin uykuda silinir)
5. `SightingAggregator` (replay penceresi derin uykuda ilerler)
6. `ScanRestartGuard` (30 sn penceresi derin uykuda açılır)
