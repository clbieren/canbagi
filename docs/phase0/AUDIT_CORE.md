# Dürüst Denetim Notu — Çekirdek Modül (`:core`)

- **Durum:** DERLENDİ + TÜM BİRİM, SENTETİK İZ, SÖZLEŞME VE MUTASYON TESTLERİ GEÇTİ (`:core:test`, `:core:jacocoTestReport`).
- **Kapsam Sınırı:** Fiziksel BLE/GATT/ivmeölçer donanım doğrulaması yapılmamıştır (`CİHAZ TESTİ BEKLİYOR`). Hiçbir sınıf otomatik kurtarma önceliklendirme/ekip yönlendirme kararı üretmez.

## 1. Alt Modüller ve Durum

| Bileşen | Paket | Kapsam / Test | Durum |
|---------|-------|---------------|-------|
| `MessageStore`, `PowerStateMachine`, `OutboxPolicy`, `SightingAggregator`, `SosLifecycle` | `com.canbagi.core` | Dal `%88.6`, Satır `%97.8` | DERLENDİ+TEST GEÇTİ |
| `SyncCodec` + `SyncEngine` (`SYNC_V1`) | `com.canbagi.core.sync` | Dal `%87.0` (`314/361`), Satır `%99.0`; 30 altın vektör + `verify_sync.py` (`30/30`, 0 fark); `SYNC_M1..M8` 8/8 yakalandı | DERLENDİ+TEST GEÇTİ |
| `AutoTriggerMachine` | `com.canbagi.core.trigger` | 42 açıkça sentetik iz (0 yanlış alarm / 0 kaçırma — **gerçek kalibrasyon DEĞİL**); 30–60 sn iptal edilebilir geri sayım, `trigger=auto` | DERLENDİ+TEST GEÇTİ (eşikler CİHAZ BEKLİYOR) |
| `SearchEngine` + `SyntheticPropagationBenchmark` | `com.canbagi.core.search` | Medyan+EMA filtre, histerezisli `WARMER/COLDER/STEADY`, ızgara ısı haritası (ASLA mesafe/koordinat üretmez); sentetik $\sigma \in \{4,8,12\}$ dB | DERLENDİ+TEST GEÇTİ (radyo modeli SENTETİK) |

## 2. Bilinen Sınırlamalar
- `PowerStateMachine` ve `AutoTriggerMachine` eşikleri `"başlangıç hipotezi"`dir; gerçek cihaz pil ve ivmeölçer kayıtlarıyla kalibre edilmeden sahada güvenilmez.
- `SearchEngine` sentetik log-distance modeli betonarme enkaz fiziğini temsil etmez.
