# CanBağı İkili Protokol Sözleşmesi — v1.1

Bu belge, Faz 1 saf Kotlin `:protocol` modülünün ve Faz 2/3 istemci–sunucu sözleşmesinin tek teknik referansıdır.

## 1. Genel Kurallar ve Sabitler
- **Bayt Sırası:** Tüm çok baytlı tamsayılar **Big-Endian** (BLE Manufacturer Data başındaki 2 B Bluetooth SIG Company ID hariç; o BLE standardı gereği Little-Endian'dır).
- **Protokol Sürümü:** `1` (`PROTOCOL_VERSION = 1`, sözleşme revizyonu v1.1).
- **Kaba Konum Izgarası (`LOCATION_PRIVACY_MODE = COARSE_PLAIN_PRECISE_SEALED`):** **`0.001°`** (~110 m), taban yuvarlama (`floor(coord * 1000) / 1000`, negatif koordinatlarda aşağı ızgaraya yuvarlanır).
- **Kimlik Türetimleri:**
  - `device_id` (8 B, yalnızca Tam Paket): `SHA-256(publicKeyX509)[0..7]`
  - `kisa_id` (4 B, Mini-Beacon + Tam Paket): `HMAC-SHA256(k_cihaz, message_id)[0..3]` (ADR-004)
- **Zaman Alanı (`created_epoch_sec`):** Yalnızca **İPUCU (HINT)** amaçlıdır. Cihaz saati kaymış olabileceğinden sunucu mutlak zamanı alım zamanı ve `age_min` üzerinden yeniden kurar.
- **Test Mühürleyici Yasağı:** Test amaçlı 36 B AES-GCM `AesGcmLocationSealer` yalnızca test kaynak setinde (`protocol/src/test/kotlin`) bulunur; üretim/release derlemesinde referans edilmesi derlemeyi kırar (`verifyNoTestCryptoInRelease` göreviyle ayrıca denetlenir).

---

## 2. Mini-Beacon (20 B Üretici Verisi; 3 B `Flags` + 4 B AD/CompanyID ile 27 B ≤ 31 B)

| Ofset | Alan | Boyut | Biçim ve Kural |
|-------|------|-------|----------------|
| `0` | `version_flags` | 1 B | Üst 4 bit: `version=1`; Alt 4 bit: bit0=`IS_TEST`, bit1=`HAS_LOC`, bit2=`IS_COARSE`, bit3=`FULL_PKT_AVAIL` |
| `1` | `people_battery` | 1 B | Üst 4 bit: `people_count` (`0..14`, `15`=bilinmiyor); Alt 4 bit: `battery` (%7 adım: `round(pct / 7.0).coerceIn(0, 14)` -> `%0..%98`, `±3,5` puan, `15`=bilinmiyor; bkz. ADR-011) |
| `2` | `accuracy_log` | 1 B | Log ölçek doğruluk: `0..254` -> `1 m .. 10.000 m` (`10^(4 * code / 254)`), `0xFF`=bilinmiyor |
| `3..6` | `kisa_id` | 4 B | `HMAC-SHA256(k_cihaz, message_id)[0..3]` |
| `7` | `seq` | 1 B | `uint8` (`0..255`, mod-256) |
| `8..9` | `age_min` | 2 B | `uint16` BE (`0..65535` dk) |
| `10..12` | `lat_e4` | 3 B | `int24` BE (`lat * 1e4`, ~11 m — bkz. ADR-009; `0x7FFFFF`=konum yok) |
| `13..15` | `lon_e4` | 3 B | `int24` BE (`lon * 1e4`, ~11 m — bkz. ADR-009; `0x7FFFFF`=konum yok) |
| `16..19` | `hmac_tag` | 4 B | `HMAC-SHA256(k_cihaz, bytes[0..15])[0..3]` |

- **Not:** `urgency` alanı v1.1'de kaldırılmıştır.
- **31 B Legacy Adv Bütçesi:** `3 B (auto Flags) + 2 B (AD len/type) + 2 B (CompanyID) + 20 B (Mini-Beacon) = 27 B <= 31 B` (4 B pay).

---

## 3. Tam Paket (129–200 B Üst Sınır; Extended Adv / GATT)

| Ofset | Alan | Boyut | Biçim ve Kural |
|-------|------|-------|----------------|
| `0` | `version` | 1 B | `1` |
| `1` | `flags` | 1 B | bit0=`IS_TEST`, bit1=`HAS_LOC`, bit2=`COARSE_PLAIN`, bit3=`HAS_SEALED_LOC`, bit4=`HAS_TLV`, bit5..7=`0` (ayrılmış) |
| `2..9` | `device_id` | 8 B | `SHA-256(publicKeyX509)[0..7]` |
| `10..25` | `message_id` | 16 B | Oturum benzersiz kimliği |
| `26..29` | `kisa_id` | 4 B | `HMAC-SHA256(k_cihaz, message_id)[0..3]` |
| `30` | `seq` | 1 B | `uint8` (`0..255`) |
| `31..32` | `age_min` | 2 B | `uint16` BE (`0..65535` dk) |
| `33..40` | `created_epoch_sec` | 8 B | `int64` BE — **Yalnızca İPUCU (HINT)**; sunucu zamanı alım zamanından yeniden kurar |
| `41` | `battery_pct` | 1 B | `0..100` veya `0xFF`=bilinmiyor |
| `42..45` | `lat_e7` | 4 B | `int32` BE (`lat * 1e7`; `0x7FFFFFFF`=konum yok; kaba modda `0.001°` ızgarası) |
| `46..49` | `lon_e7` | 4 B | `int32` BE (`lon * 1e7`; `0x7FFFFFFF`=konum yok; kaba modda `0.001°` ızgarası) |
| `50..51` | `accuracy_m` | 2 B | `uint16` BE (`0..65534` m, `0xFFFF`=bilinmiyor) |
| `52` | `people_count` | 1 B | `uint8` (`0..254`, `0xFF`=bilinmiyor) |
| `53` | `sealed_key_id` | 1 B | `uint8` (`0..255`); mühürlü konum yoksa `0` olmalıdır |
| `54` | `sealed_loc_len` | 1 B | Mühürlü konum bayt uzunluğu |
| `55` | `note_len` | 1 B | UTF-8 kısa not bayt uzunluğu (TLV bölümüyle çakışmaz) |
| `56` | `tlv_bytes_len` | 1 B | İsteğe bağlı TLV bölümü toplam bayt uzunluğu |
| `57..` | `sealed_loc` | `sealed_loc_len` B | Mühürlü hassas konum |
| `...` | `note_utf8` | `note_len` B | UTF-8 kısa not |
| `...` | `tlv_section` | `tlv_bytes_len` B | Ardışık `[type: 1B][len: 1B][value: len B]` kayıtları |
| `son-72..son-65` | `hmac_tag` | 8 B | `HMAC-SHA256(k_cihaz, bytes[0..varEnd])[0..7]` |
| `son-64..son-1` | `ecdsa_sig` | 64 B | ECDSA P-256 ham `R\|\|S` (`bytes[0..hmacEnd]` üzerinden) |

- **Sabit Taban Boyutu:** `57 + 72 = 129 B`.
- **Üst Sınır:** **`200 B`** (`sealed_loc_len + note_len + tlv_bytes_len <= 71 B`). `200 B` geçer, `201 B` reddedilir.

### TLV Genişleme Tipleri
- `0x01`: `BARO_DELTA` (baro_delta)
- `0x02`: `STEP_COUNT` (adım_sayısı)
- `0x03`: `WIFI_FINGERPRINT` (wifi_parmak_izi)
- `0x04`: `CELL_ID` (hücre_kimliği)
- `0x05`: `UNREGISTERED_PUBKEY` (kayıtsız cihaz için 33 B sıkıştırılmış P-256 açık anahtar: `0x02`/`0x03` + 32 B X; bkz. ADR-010)
- **İleri Uyumluluk:** Bilinmeyen TLV tipleri hata vermeden güvenle atlanır.
- **Bozuk TLV Reddi:** Kesik başlık (1 B kalan) veya bölüm sonunu aşan `len` alanı `ProtocolException` ile reddedilir. 0 uzunluklu TLV (`[type, 0]`) ve aynı tipin tekrarı geçerlidir.

---

## 4. SightingRecord v1 Kanonik İkili Biçimi (Gözlem Kaydı)

Gönüllü cihazın bir afetzede sinyalini gözlemlediğinde imzaladığı kanonik ikili kayıttır. **Mutlak saat YOKTUR** (yalnızca `observation_age_min` kullanılır) ve **RSSI'dan mesafe hesaplanmaz**.

| Sıra | Alan | Boyut | Biçim ve Kural |
|------|------|-------|----------------|
| 1 | `version` | 1 B | `1` |
| 2 | `flags` | 1 B | bit0=`IS_TEST`, bit1=`HAS_MESSAGE_ID` (0: `kisa_id+seq`, 1: `message_id`), bit2=`HAS_OBSERVER_LOC`, bit3..4=`phy` (`0=LE_1M`, `1=LE_2M`, `2=LE_CODED`, `3=UNKNOWN`), bit5..7=`0` (ayrılmış) |
| 3 | `observer_device_id` | 8 B | `SHA-256(observerPublicKeyX509)[0..7]` |
| 4 | Hedef Kimliği | 5 B veya 16 B | `HAS_MESSAGE_ID=0` ise `kisa_id` (4 B) + `seq` (1 B); `HAS_MESSAGE_ID=1` ise `message_id` (16 B) |
| 5 | `rssi_avg_dbm` | 1 B | `int8` (`-127..0`, `rssi_avg_dbm <= rssi_max_dbm` olmalıdır) |
| 6 | `rssi_max_dbm` | 1 B | `int8` (`-127..0`) |
| 7 | `rssi_sample_count` | 2 B | `uint16` BE (`1..65535`, `0` reddedilir) |
| 8 | `observation_age_min` | 2 B | `uint16` BE (`0..65535` dk; mutlak zaman damgası YOK) |
| 9 | Gözlemci Konumu *(ops.)* | 0 B veya 12 B | `HAS_OBSERVER_LOC=1` ise: `lat_e6` (4 B `int32` BE µ°), `lon_e6` (4 B `int32` BE µ°), `accuracy_m` (2 B `uint16`, `0xFFFF`=yok), `fix_age_sec` (2 B `uint16`, `0xFFFF`=yok) |
| 10 | `ecdsa_sig` | 64 B | ECDSA P-256 ham `R\|\|S` — **1..9 arası kanonik baytlar** üzerinden |
| 11 | `carrier_hop_count` | 1 B | `uint8` (`0..255`) — **İMZA DIŞINDA** (taşıyıcı aktarımı sırasında imzayı bozmadan artırılabilir) |

- **Boyut:** 86 B (`kisa_id+seq`, konumsuz) .. 109 B (`message_id`, konumlu).

---

## İstemci Davranışı Notu — Eski Konumda Doğruluk Yarıçapı Büyütme (Faz 9.2 Görev 2)
> **Not:** Bu kural yalnızca istemci tarafı kodlama öncesindeki `accuracy_m` hesabını düzenler; **Protokol v1.1 paket baytları ve TLV yapısı DEĞİŞMEZ.**

- İstemci, SOS anında elindeki konumun yaşı (`fix_age`, saniye) taze eşiği (`60 sn`) aşıyorsa pakete yazacağı doğruluk yarıçapını büyütür:
  `accuracy_m = clamp(ham_doğruluk + round(eski_konum_hızı × fix_age), alt = ham_doğruluk, üst = 5000 m)`
- `eski_konum_hızı` yapılandırılabilir bir parametredir; varsayılan değer **`0,8 m/sn` (~48 m/dk)** olup *"başlangıç hipotezi"* olarak işaretlidir.
- `fix_age` bilinmiyor ve konum *"son bilinen"* (`lastKnown`) ise `fix_age = 300 sn` (5 dakika) varsayılır.
- Yetkili web paneli doğruluk dairesini doğrudan pakette bildirilen `accuracy_m` değerine göre çizer.
