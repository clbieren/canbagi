# CanBağı Android A→B→C Aktarım (Relay) Tasarımı — RELAY_ANDROID

- **Kapsam:** Yalnızca 1 atlamalı (`A → B → C`, `maxHop = 1`) Android BLE store-and-forward aktarımı (`SYNC_V1` çerçeveleri üzerinde).
- **Protokol Bayt Değişmezliği:** `v1.1` (`MiniBeacon` / `FullPacket` / `SightingRecord`), `SYNC_V1` (`SUMMARY_VECTOR` / `TRANSFER_FRAME`) ve `COMMAND` protokol baytlarına **KESİNLİKLE DOKUNULMAZ** (`android/protocol/src/main` ve `SyncCodec.kt` değişmez).
- **Temel İlkeler (K1–K7):**
  - **K1:** Aktarım yalnızca `SYNC_V1` çerçeveleri üzerinden GATT ile yapılır; taşıyıcı (`B`), kurbanın (`A`) mini-beacon'ını ASLA yeniden yayınlamaz (`C` "A yakınımda" sanmaz).
  - **K2:** Taşıyıcı varlık yayını yalnızca 128-bit `SYNC_SERVICE_UUID` içerir; üretici verisi/kimlik yoktur; `LOW_POWER` + `TX_MEDIUM` (≥1 sn aralık) ile yalnızca (a) taşınabilir hop<1, TTL-içi, ACK'siz kayıt varsa, (b) pil ≥%20, (c) relay anahtarı açık, (d) aktif SOS yoksa yayınlanır.
  - **K3:** Tek reklam seti & tek `BluetoothGattServer` kuralı korunur (`TEST_SERVICE_UUID` + `SYNC_SERVICE_UUID` aynı GATT sunucusunda); aktif SOS'taki telefon taşıyıcı yayını açmaz.
  - **K4:** Yalnızca doğrudan alınan (`hop = 0`) kayıt aktarılır; `hop = 1` kayıt yeniden aktarılmaz (`maxHop = 1`).
  - **K5:** Alıcı (`C`), aktarılan kaydı cihazda **doğrulanmamış** (`LOW_UNREGISTERED`) sayar (kaynak açık anahtarı cihazda yoksa); sunucu `/v1/uploads` aşamasında kaynak ECDSA P-256 imzasını doğrular.
  - **K6:** UI'da `"Aktarılan · X dk önce"` gösterilir; sinyal çubuğu yoktur; `Ara` ile takip edilmez (`"Bu çağrı doğrudan duyulmuyor. Takip için yaklaşın."`). Aynı çağrı doğrudan da duyulursa tek satırda birleşir (doğrudan kazanır).
  - **K7:** Varsayılan ayar: debug/test derlemesinde relay **AÇIK**, release derlemesinde **KAPALI** (`BuildConfig.RELAY_DEFAULT_ENABLED = DEBUG`), Ayarlar'dan kullanıcı tarafından değiştirilebilir.

---

## 1. GATT Servisi ve Taşıma Çerçeveleme (Chunking)

### 1.1 GATT Servis ve Karakteristikler
Tek `BluetoothGattServer` üzerinde tam paket servisine (`0000cb01-...`) ek olarak `SYNC` servisi sunulur:

| Bileşen | UUID | Özellikler | Kullanım |
|---|---|---|---|
| **SYNC Servisi** | `0000cb10-0000-1000-8000-00805f9b34fb` | Primary Service | Taşıyıcı reklamında yalnızca bu servis UUID yayınlanır |
| **SYNC_SUMMARY** | `0000cb11-0000-1000-8000-00805f9b34fb` | `READ`, `WRITE` | İstemci `B`'nin özet vektörünü (`SUMMARY_VECTOR`) parçalar hâlinde okur (veya kendi özetini yazar) |
| **SYNC_TRANSFER** | `0000cb12-0000-1000-8000-00805f9b34fb` | `WRITE`, `READ`, `NOTIFY` | İstemci kendi özetini yazar; sunucu `B` eksik kayıtları (`TRANSFER_FRAME`) parçalar hâlinde iletir |
| **SYNC_ACK** | `0000cb13-0000-1000-8000-00805f9b34fb` | `WRITE`, `READ` | İstemci (`C`) sunucudan edindiği imzalı ACK listesini (`TRANSFER_FRAME` / `0` kayıt) `B`'ye aktarır |

- **ATT MTU Hedefi:** Bağlantı sonrası istemci `requestMtu(247)` ister (etkin karakteristik değeri en çok `244 B`). Donanım düşük MTU'da kalırsa (`min payload slice = 1 B`, `max chunk = 244 B`) daha küçük dilimlere bölünür.

### 1.2 Parçalama (Chunking) Başlık Sözleşmesi — `SYNC_V1` Altında Taşıma Katmanı
Parçalama başlığı **salt taşıma katmanıdır** (`SYNC_V1` baytlarına dokunmaz). Yeniden birleştirme tamamlandıktan sonra elde edilen ham bayt dizisi doğrudan `SyncCodec` (`SUMMARY_VECTOR` veya `TRANSFER_FRAME`) girişidir.

- **Bayt Sırası:** Big-Endian (`uint16`, `uint8`).
- **Sabit Üstbilgi Boyutu:** `8 B` (`CHUNK_HEADER_BYTES = 8`).

| Ofset | Alan | Boyut | Değer / Doğrulama Kuralı |
|---|---|---|---|
| `0..1` | `magic` | `2 B` | `0x43, 0x52` (`"CR"` — CanBağı Relay Transport) |
| `2` | `version` | `1 B` | `0x01` (`TRANSPORT_VERSION = 1`); farklı sürüm reddedilir |
| `3` | `flags` | `1 B` | `0x00` (tüm bitler ayrılmış; sıfır dışındaki her değer reddedilir) |
| `4..5` | `session_id` | `2 B` | `uint16`, `1..65535` (`0` reddedilir) |
| `6` | `chunk_index` | `1 B` | `uint8`, `0 <= chunk_index < total_chunks` |
| `7` | `total_chunks` | `1 B` | `uint8`, `1..64` (`0` veya `> 64` reddedilir) |
| `8..` | `payload_slice` | `1..236 B` | Boş olamaz (`len >= 1`); toplam parça uzunluğu `<= 244 B` |

**Yeniden Birleştirme (Reassembly) Sert Sınırları:**
1. İlk parça **`chunk_index == 0`** olmalıdır; aksi halde oturum reddedilir.
2. Ardışık her parça tam olarak `expected_index = prev + 1` sırada gelmelidir (sıra atlama / geri sarma / çift parça reddedilir).
3. Tüm parçalar aynı `session_id` ve aynı `total_chunks` değerini taşımalıdır.
4. Birleştirilen toplam yük **`MAX_REASSEMBLED_BYTES = 4096 B`** sınırını aşamaz (taşma anında reddedilir).
5. Son parça (`chunk_index == total_chunks - 1`) gelmeden çıktı üretilmez; tamamlanınca birleştirilmiş bayt dizisi döner.

Altın vektör seti: `docs/golden/relay_transport_vectors.json` (`>= 20` vektör, `>= 8` geçersiz); bağımsız doğrulayıcı: `tools/verify_py/verify_relay_transport.py`.

---

## 2. Oturum Akışı ve Bütçe Kuralları

1. **Bağlan:** Taşıyıcı `SYNC_SERVICE_UUID` algılanır → tek eşzamanlı GATT kilidi alınır (`capture` ile paylaşılır) → bağlantı zaman aşımı **`<= 3000 ms`**, MTU `247` istenir.
2. **Özet Değişimi & Aktarım:** `C`, kendi `SummaryVectorFrame` baytlarını (`hop=0/1` ve bilinen ACK listesi) parçalayıp `SYNC_TRANSFER`'a yazar; `B`, `SyncEngine.buildTransferFrameBytes(...)` (`maxHop = 1`, en çok **5 kayıt**, en çok **4096 B**) sonucunu parçalı olarak döndürür veya `SYNC_SUMMARY` üzerinden özet sunup parçalı okutur.
3. **ACK Yayılımı:** `C` elinde `B`'de olmayan imzalı sunucu ACK'leri varsa `SYNC_ACK` üzerinden 0-kayıtlı `TransferFrame(serverAcks)` yazar → `B` doğrular ve o kayıtları iletmeyi durdurur.
4. **Kapat:** Toplam oturum süresi tavanı **`<= 6000 ms`**; oturum bitiminde veya hatada `gatt.close()` çağrılır ve kilit serbest kalır.
5. **Bekleme / Hız Sınırları:**
   - Başarılı oturum sonrası aynı eş (`addressHash`) için bekleme: **`60 sn`** (`60_000 ms`).
   - Başarısız oturum sonrası aynı eş için üstel geri çekilme: **`30 sn -> 60 sn -> 120 sn -> 240 sn -> 480 sn -> 600 sn`** (`max 10 dk`).
   - Eşzamanlı GATT oturumu sayısı: **en çok `1`** (ikinci istemci sunucu tarafında `BUSY`, istemci tarafında ertelenir).
   - **Askıya Alma Koşulu:** `Ara` ekranı (`FollowSignalScreen`) açıkken **VEYA** ham tarama paketi akışı beklenen yoğunluğun altındayken yeni relay GATT oturumu BAŞLATILMAZ (süper-kritik canlı sinyal takibi bozulmaz).
   - Yürütücü İzolasyonu: Relay GATT ayrı `relayDispatcher` üzerinde çalışır; `AndroidBleScanner` yakalama hattını ve `BEACON_CAPTURED` loglarını asla bloke etmez.

---

## 3. Taşıyıcı Varlık Yayını & Tarama Profili

- **Taşıyıcı Koşulları (K2):** `CarrierBeaconController` yalnızca şu 6 şartın TÜMÜ sağlanırsa reklam açar:
  1. Cihazda en az 1 aktarılabilir kayıt (`hop < 1`, TTL içinde, `!uploadedToServer`, `!isAcked`).
  2. Pil düzeyi `>= %20` (bilinmiyorsa kapalı).
  3. Ayarlar'dan aktarım (`relayEnabled`) açık.
  4. KVKK/açık rıza (`consentAccepted`) verilmiş.
  5. Bluetooth açık (`bluetoothEnabled`) VE çoklu reklam desteği mevcut (`isMultipleAdvertisementSupported = true`; yoksa `"taşıyıcı: desteklenmiyor"`).
  6. Aktif SOS (`activeSos`) YOK (K3 tek yayın seti kuralı).
- **Reklam Ayarları:** `ADVERTISE_MODE_LOW_POWER` (`>= 1000 ms`), `ADVERTISE_TX_POWER_MEDIUM`, `connectable = true`, `AdvertiseData` içinde yalnızca `SYNC_SERVICE_UUID` (`0` bayt üretici verisi, `includeDeviceName = false`).
- **Tüketici (`C`) Tarama Filtresi:** `AndroidBleScanner` mevcut `TEST_COMPANY_ID (0xFFFF)` filtresine **ek olarak** `ParcelUuid(SYNC_SERVICE_UUID)` filtresi ekler. Yalnızca `SYNC` servisi taşıyan çerçeveler üretici filtresine girmeyip ayrı `onSyncCarrierDiscovered` yolundan `RelayScheduler`'a gider ve ham sayaçta ayrı `"SYNC servisi"` satırıyla sayılır. Ön planda `LOW_LATENCY`, arka planda mevcut Koruma Modu profili geçerlidir.

---

## 4. Döngü, Kötü Niyetli Taşıyıcı ve Depo Savunmaları

- **Hop Sınırı (K4):** `SyncEngineConfig(multiHopEnabled = false, ttlHop = 1)` kullanılır; `hopCount == 0` kayıtlar `hopCount = 1` olarak iletilir, `hopCount >= 1` kayıtlar tekrar yayınlanmaz/aktarılmaz.
- **Kötü Niyetli Taşıyıcı / Eş Savunmaları:**
  - Eş başına saatlik kabul/aktarım üst sınırı (`maxRecordsPerPeerPerHour = 25`), oturum başına `<= 5` kayıt ve `<= 4096 B`.
  - Geçersiz `FullPacket` v1.1 yapısı, bozuk parça başlığı/sırası, `hop_count > 1`, `BAD_CARRIER_SIG`, `ZERO_CARRIER_SIG`, `BAD_SOURCE_SIG` (bilinen anahtarda) reddedilir ve sayaç/olay olarak kaydedilir.
  - Eski/mükerrer kayıtlar yalnızca `sightingCount` günceller; depo tavanı `MessageStore` çıkarmasıyla korunur.
- **Doğrudan Birleşme ve TTL (G5):**
  - Aynı `message_id` hem `hop = 0` hem `hop = 1` geldiyse doğrudan (`hop = 0`) kazanır; UI'da tek satır olur (`RELAY_DIRECT_MERGE` sayacı artar).
  - Aktarılan kaydın yaşı `X = source_age_min + floor((nowMs - relayedReceivedMs) / 60_000)` olarak hesaplanır ve TTL hesabında kaynak yaşı da sayılır.

---

## 5. Seans Raporu Metrikleri (G8) ve Açık Riskler

- **Seans Raporu:** Taşıyıcı yayın süresi + sebep sayıları (`CARRIER_BEACON_START`/`STOP`), eş hash başına algılanan taşıyıcı varlığı (`RELAY_CARRIER_SEEN`), relay oturum sayısı / başarı / hata nedenleri / süre dağılımı (`RELAY_SESSION_START`/`END`), aktarılan kayıt ve `hop` dağılımı (`RELAY_RECORD_RECEIVED`), aktarım gecikmesi (`capture→C receive ms`), taşıyıcı 4-hex hash eşlemesi, doğrudan-aktarılan birleşme sayısı (`RELAY_DIRECT_MERGE`) ve huniye `"SYNC servisi"` satırı. Ham MAC adresi/koordinat ASLA yazılmaz.
- **Açık Riskler:**
  1. Xiaomi (`2303CRA44A`) TX yavaşlığı (`~2,02 sn` katları) / `GATT status=8` donanım davranışı relay GATT oturumlarını da etkileyebilir (**CİHAZ TESTİ BEKLİYOR**).
  2. `6 sn` GATT tavanı altında MTU `247` anlaşması başarısız olan eski/OEM cihazlarda parça sayısı artıp süre sınırı aşılabilir (**CİHAZ TESTİ BEKLİYOR**).
  3. Ek `LOW_POWER` taşıyıcı varlık yayınının saatlik pil tüketimi ve yakınlık gizliliği maliyeti 6. seansta ölçülecektir (**CİHAZ TESTİ BEKLİYOR**).
