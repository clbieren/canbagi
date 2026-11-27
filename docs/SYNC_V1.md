# CanBağı Store-and-Forward Senkronizasyon Protokolü — SYNC_V1

- **Sürüm:** `1` (`0x01`)
- **Bayt Sırası:** Big-Endian (işaretsiz tam sayılar)
- **Kapsam:** Cihazlar arası (gönüllü ↔ gönüllü / afetzede → gönüllü) BLE GATT veya soyut taşıyıcı üzerinden store-and-forward özet vektörü ve aktarım çerçevesi sözleşmesi.
- **Not:** MVP tek atlama (`multiHopEnabled = false`, `maxHop = 1`) veya çok atlama (`multiHopEnabled = true`, `TTL_HOP = 3` varsayılan) bayrağıyla yapılandırılır. Otomatik kurtarma önceliklendirmesi veya ekip yönlendirmesi **yapılmaz**; aktarım sırası yalnızca iletim/kapsama verimliliği içindir.

---

## 1. Çerçeve Üstbilgisi ve Sınırlar

Her çerçeve 4 baytlık ortak başlıkla başlar:

| Alan | Boyut | Değer / Açıklama |
|------|-------|------------------|
| `magic` | 2 B | `0x43, 0x42` (`"CB"`) |
| `version` | 1 B | `0x01` (`SYNC_VERSION = 1`) |
| `frame_type` | 1 B | `0x01` = `SUMMARY_VECTOR`, `0x02` = `TRANSFER_FRAME` |

Sert sınırlar (DoS / bellek taşması koruması):
- `MAX_SUMMARY_BYTES = 1024` (varsayılan, yapılandırılabilir üst sınır ≤ 4096 B)
- `MAX_SUMMARY_ENTRIES = 64` (sayfa başı kayıt özeti)
- `MAX_SUMMARY_ACKS = 64` (sayfa başı bilinen sunucu ACK kimliği)
- `MAX_TRANSFER_BYTES = 4096` (temas başı aktarım bütçesi, varsayılan)
- `MAX_TRANSFER_RECORDS = 16` (çerçeve başı en fazla kayıt)
- `MAX_TRANSFER_ACKS = 16` (çerçeve başı en fazla imzalı sunucu ACK)
- `DEFAULT_TTL_HOP = 3` (MVP tek atlama modunda `1`)
- Çerçeve sonunda artakalan (trailing) bayt **reddedilir**.

---

## 2. Özet Vektörü Çerçevesi (`frame_type = 0x01`)

Eş cihazın elindeki mesajların ve doğrulanmış sunucu ACK'larının sayfalanmış özetidir.

### Üstbilgi (10 B)
| Ofset | Alan | Boyut | Kural |
|-------|------|-------|-------|
| 0 | `magic` | 2 B | `0x43, 0x42` |
| 2 | `version` | 1 B | `0x01` |
| 3 | `frame_type` | 1 B | `0x01` |
| 4 | `page_index` | 2 B | `uint16`, `0 <= page_index < total_pages` |
| 6 | `total_pages` | 2 B | `uint16`, `>= 1` |
| 8 | `entry_count` | 1 B | `uint8`, `0..64` |
| 9 | `ack_count` | 1 B | `uint8`, `0..64` |

### Kayıt Özeti (`entry_count × 19 B`)
| Alan | Boyut | Kural |
|------|-------|-------|
| `message_id` | 16 B | Mesaj kimliği |
| `seq` | 1 B | `uint8` |
| `hop_count` | 1 B | `uint8` |
| `flags` | 1 B | Bit 0: `IS_TOMBSTONE` (`0x01`), Bit 1: `HAS_SERVER_ACK` (`0x02`), Bit 2..7: ayrılmış (`0` olmalı) |

### Bilinen Sunucu ACK Listesi (`ack_count × 16 B`)
| Alan | Boyut | Kural |
|------|-------|-------|
| `message_id` | 16 B | Doğrulanmış sunucu ACK'sı bulunan mesaj kimliği |

---

## 3. Aktarım Çerçevesi (`frame_type = 0x02`)

### Üstbilgi (7 B)
| Ofset | Alan | Boyut | Kural |
|-------|------|-------|-------|
| 0 | `magic` | 2 B | `0x43, 0x42` |
| 2 | `version` | 1 B | `0x01` |
| 3 | `frame_type` | 1 B | `0x02` |
| 4 | `flags` | 1 B | Bit 0: `MULTI_HOP_ENABLED` (`0x01`), Bit 1..7: ayrılmış (`0` olmalı) |
| 5 | `record_count` | 1 B | `uint8`, `0..16` |
| 6 | `ack_count` | 1 B | `uint8`, `0..16` |

### Taşınan Kayıt (`record_count` adet)
| Alan | Boyut | Kural |
|------|-------|-------|
| `hop_count` | 1 B | `uint8`, `0..maxHop` (`MULTI_HOP_ENABLED=0` ise en fazla `1`) |
| `battery_hint` | 1 B | `uint8`, `0..100` veya `0xFF` (bilinmiyor) |
| `sighting_count` | 2 B | `uint16`, en az `1` |
| `is_tombstone` | 1 B | `0x00` veya `0x01` (başka değer reddedilir) |
| `source_payload_len` | 2 B | `uint16`, `129..200` (v1.1 `FullPacket` sınırı) |
| `source_payload` | `source_payload_len` B | **Kaynak cihazın dokunulmamış imzalı v1.1 `FullPacket` baytları** |
| `carrier_device_id` | 8 B | Bu atlamayı ileten taşıyıcının `device_id`'si |
| `carrier_hop_timestamp_sec` | 4 B | `uint32` taşıyıcı gözlem/atlama zaman damgası |
| `carrier_sig` | 64 B | ECDSA P-256 ham `R||S` imzası (aşağıda tanımlı) |

**Taşıyıcı İmzası (`carrier_sig`):**
Taşıyıcı, kaynak `source_payload`'a ve kaynak imzasına **ASLA DOKUNMAZ**. Kendi atlama/gözlem üstverisini kaynak imzasının **dışında** şu özet üzerinden ECDSA P-256 ile imzalar:
```text
hop_signing_input = ASCII("CB_SYNC_HOP_V1") || message_id(16B) || hop_count(1B) || carrier_device_id(8B) || carrier_hop_timestamp_sec(4B)
carrier_sig       = ECDSA_P256_SIGN(carrier_priv_key, hop_signing_input)  // 64 B ham R||S
```
(`message_id`, v1.1 `source_payload` ofset `10..26` baytlarından okunur.)

### İmzalı Sunucu ACK (`ack_count × 84 B`)
| Alan | Boyut | Kural |
|------|-------|-------|
| `message_id` | 16 B | Sunucunun kabul ettiği mesaj kimliği |
| `acked_at_epoch_sec` | 4 B | `uint32` sunucu onay zamanı |
| `server_sig` | 64 B | ECDSA P-256 ham `R||S` imzası |

```text
ack_signing_input = ASCII("CB_SERVER_ACK_V1") || message_id(16B) || acked_at_epoch_sec(4B)
server_sig        = ECDSA_P256_SIGN(server_priv_key, ack_signing_input)  // 64 B ham R||S
```

---

## 4. Aktarım Önceliği, Döngü Koruması ve ACK/Tombstone Yayılımı

1. **ACK Yayılımı:** Doğrulanmış sunucu ACK'sı bulunan bir `message_id` artık yük kaydı olarak gönderilmez; yalnızca eş cihazın özetinde yoksa 84 B imzalı ACK olarak yayılır.
2. **Atlama Sınırı (`TTL_HOP`):** `hop_count >= maxHop` olan kayıtlar daha ileri aktarılmaz (`maxHop = if (multiHopEnabled) ttlHop else 1`).
3. **Döngü Koruması:** Eş cihazın `device_id`'si kaydın `source_device_id`'si veya son `carrier_device_id`'si ile aynıysa ya da eş cihaz aynı/daha yeni `(seq, is_tombstone)` sürümüne zaten sahipse kayıt gönderilmez.
4. **Öncelik Sırası (temas başı bayt/adet bütçesi içinde):**
   1. **Tombstone yüksek öncelikli** (`isTombstone = true` önce)
   2. **Yeni `message_id` > Güncelleme** (eşte hiç olmayan kayıt, eşte eski `seq` bulunan kayıttan önce)
   3. **En düşük pil önce** (`battery_hint` küçük olan önce; bilinmeyen `0xFF` en sonda)
   4. **En az gözlem önce** (`sighting_count` küçük olan önce)
   5. Deterministik eşitlik bozucu: `message_id` küçükten büyüğe.
5. **Kötü Niyetli Taşıyıcı Reddi:**
   - Kaynak `FullPacket` v1.1 çözümü veya kaynak ECDSA P-256 imzası başarısızsa kayıt reddedilir.
   - `carrier_sig` doğrulaması başarısızsa veya tümü sıfırsa kayıt reddedilir.
   - `hop_count > maxHop` ise kayıt reddedilir.
   - `server_sig` sunucu açık anahtarıyla doğrulanamazsa ACK reddedilir.
   - Bütçe/boyut aşımı, ayrılmış bayrak bitlerinin set olması veya artakalan bayt çerçeveyi reddeder.
6. **Depo Çıkarma (`MessageStore` Uyumlu):** `SyncEngine` dahili deposu `MessageStore` ile aynı kuralları izler: `tombstone` en son çıkarılır, yüksek güven > düşük güven, eski kayıt önce çıkarılır.
