# Denetim Notu — Faz 2 `:core` Modülü (Saf Kotlin JVM)

- **Durum:** DERLENDİ + TEST GEÇTİ (Android bağımsız saf Kotlin modülü; tüm bileşenler cihazsız doğrulandı)
- **Bileşenler:** `PowerStateMachine` (Rapor 10.4 6 kademeli güç tablosu + histerezis — `"BAŞLANGIÇ HİPOTEZİ, CİHAZDA ÖLÇÜLECEK (T9)"`), `SosLifecycle` (imzalı tombstone iptal/güvendeyim), `InMemoryMessageStore` (72 sa TTL, 5000 kayıt / 20 MB, 10.000 sahte kimlik flood koruması, tombstone koruması), `SightingAggregator` (son 5 RSSI ort/maks, PHY, monoton saat replay dedup, RSSI'dan mesafe YOK), `OutboxPolicy` (öncelik sıralama, üstel geri çekilme, ACK temizleme; ACK yayılımı YOK).

## 1. Kapsam ve Mutasyon Kanıtları
- **JaCoCo (`:core`):** Satır **`97.57%`** (`401/411`), Dal **`88.59%`** (`163/184`), Sınıf **`100%`**.
- **Mutasyon Testleri (`C1..C5` — 5 / 5 Yakalandı):**
  - `C1` (Histerezis kaldırma): `EXIT=1` (`PowerStateMachineTest`, `CoreEdgeAndBranchTest`)
  - `C2` (Tombstone çıkarma sırasını ters çevir): `EXIT=1` (`CoreEdgeAndBranchTest`, `MessageStoreTest`)
  - `C3` (Flood korumasında kapasite reddini kaldır): `EXIT=1` (`CoreEdgeAndBranchTest`, `MessageStoreTest`)
  - `C4` (Replay dedup penceresini devre dışı bırak): `EXIT=1` (`SightingAggregatorTest`)
  - `C5` (Outbox `isNewIdentity` önceliğini ters çevir): `EXIT=1` (`OutboxPolicyTest`)

## 2. Kalan Riskler
- `PowerPolicyConfig` eşikleri ve görev döngüleri başlangıç hipotezidir; Faz 0 Modül 7 gerçek cihaz pil ölçümleriyle (T9) kalibre edilmelidir.
