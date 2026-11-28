# CanBağı Kurtarıcı Komut Protokolü — COMMAND_V1

- **Sürüm:** `1` (`0x01`)
- **Bayt Sırası:** Big-Endian
- **Kapsam:** Yetkili kurtarıcı cihazın yakın mesafede afetzede cihazına ses (`BEEP`), flaş (`FLASH`), titreşim (`VIBRATE`) veya susturma (`QUIET`) komutu göndermesi ve afetzede cihazının bunu **çevrimdışı** doğrulaması (Rapor 5.4).
- **Saat Bağımsızlığı:** Afetzede cihazının mutlak saati güvenilmez olabileceğinden bitiş denetimi mutlak saat yerine **`age_seconds` (yaş)** ve sertifikadaki **`ttl_seconds`** (en fazla 12 saat = `43200 s`) üzerinden yapılır.

---

## 1. Kurtarıcı Sertifikası (`RESPONDER_CERT_V1`)

Sunucu (`GET /v1/responder/cert`, yalnız `operator`/`admin`) tarafından imzalanır.

| Alan | Boyut | Kural |
|------|-------|-------|
| `magic` | 2 B | `0x43, 0x52` (`"CR"`) |
| `version` | 1 B | `0x01` |
| `responder_id` | 8 B | Kurtarıcı kimliği |
| `scope_mask` | 1 B | Bit 0=`BEEP` (`0x01`), Bit 1=`FLASH` (`0x02`), Bit 2=`VIBRATE` (`0x04`), Bit 3=`QUIET` (`0x08`), Bit 4..7=`0` |
| `issued_at_epoch_sec` | 4 B | `uint32` (bilgilendirme / denetim izi) |
| `ttl_seconds` | 4 B | `uint32`, `1..43200` (en fazla 12 saat) |
| `responder_pub_key_len` | 2 B | `uint16`, `32..256` (X.509 DER ECDSA P-256 açık anahtar) |
| `responder_pub_key_x509` | `len` B | Kurtarıcı açık anahtarı |
| `server_sig` | 64 B | ECDSA P-256 ham `R||S`: `SIGN(server_priv, ASCII("CB_RESP_CERT_V1") || cert_body_without_sig)` |

---

## 2. Komut Paketi (`COMMAND_V1`, sabit 90 B)

| Ofset | Alan | Boyut | Kural |
|-------|------|-------|-------|
| 0 | `magic` | 2 B | `0x43, 0x4D` (`"CM"`) |
| 2 | `version` | 1 B | `0x01` |
| 3 | `command_type` | 1 B | `0x01=BEEP`, `0x02=FLASH`, `0x03=VIBRATE`, `0x04=QUIET` |
| 4 | `target_kisa_id` | 4 B | Hedef afetzede oturum `kisa_id` |
| 8 | `nonce` | 8 B | Tek kullanımlık rastgele değer (replay koruması) |
| 16 | `age_seconds` | 2 B | `uint16` komut yaşı (saniye) |
| 18 | `responder_id` | 8 B | Sertifikadaki `responder_id` ile eşleşmeli |
| 26 | `responder_sig` | 64 B | ECDSA P-256 ham `R||S`: `SIGN(responder_priv, ASCII("CB_CMD_V1") || cmd_bytes[0..26])` |

---

## 3. Çevrimdışı Doğrulama ve Koruma Kuralları (Afetzede Cihazı)

1. **"Son Nefes" Koruması:** Cihaz pil < %3 (`isLastBreathMode = true`) ise tüm komutlar reddedilir (`REJECTED_LAST_BREATH_MODE`).
2. **Sertifika İmza ve Süre Denetimi:** `server_sig` sunucu açık anahtarıyla doğrulanır; `ttl_seconds` `1..43200` aralığında olmalıdır.
3. **Kimlik ve Kapsam Denetimi:** `cmd.responder_id == cert.responder_id` ve `cmd.command_type` biti `cert.scope_mask` içinde set olmalıdır.
4. **Yaş Tabanlı Süre Denetimi:** `cmd.age_seconds <= maxCommandAgeSec` (varsayılan `300 s`) ve `cmd.age_seconds <= cert.ttl_seconds` olmalıdır.
5. **Komut İmzası:** `responder_sig`, sertifikadaki `responder_pub_key_x509` ile doğrulanır.
6. **Replay Önleme:** Aynı `nonce` önbellekte varsa reddedilir (`REJECTED_REPLAY_NONCE`).
7. **Hız Sınırı:** Aynı kurtarıcı/komut için minimum bekleme süresi (`minIntervalMs`, varsayılan `10_000 ms`) dolmadan gelen komut reddedilir (`REJECTED_RATE_LIMITED`).
