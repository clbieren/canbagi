# Dürüst Denetim Notu — Faz 1 Protokol Modülü v1.1 (`:protocol`)

- **Durum:** DERLENDİ + TEST GEÇTİ (Saf Kotlin JVM modülü, Android bağımlılığı yok; bkz. [docs/PROTOCOL_V1_1.md](../PROTOCOL_V1_1.md))
- **Önceki Hata Düzeltmesi:** 2026-11-26 ilk nihai rapordaki "Rapora uyum: UYUMLU" tablosu yanlıştı; çünkü v1.0 kodunda `device_id` yoktu, kaba ızgara `0.01°` (~1.1 km) idi, Mini-Beacon'da tasarım dışı `urgency` vardı, `people_count`/`accuracy_log` yoktu, TLV yoktu, Tam Paket tavanı 160 B idi ve test sealer ana kaynak setindeydi. Bu belgede her madde **kanıtıyla birlikte** yeniden değerlendirilmiştir.

---

## 1. Tasarım Belgesi vs Protokol v1.1 Madde Madde Uyum Tablosu

| Bölüm | Gereksinim / Tasarım Maddesi | v1.1 Durumu | Kanıt / Gerekçe |
|-------|------------------------------|-------------|-----------------|
| **10.2** | Proje adı CanBağı, `com.canbagi.app`, ASCII yol, `ACTION_CALL`/`CALL_PHONE` yok, TEST bayrağı | **uyumlu** | `ProtocolConstants.FLAG_IS_TEST`, `git grep` taramasında `AfetMesh=0`, `ACTION_CALL=0`, `CALL_PHONE=0` (kod/manifest) |
| **10.3** | Mini-Beacon 31 B BLE Legacy sınırı (3 B otomatik `Flags` dahil) | **uyumlu** | 20 B yük + 7 B çerçeve = **27 B ≤ 31 B**; `MiniBeaconCodecTest.legacyAdvByteLimits_v11Payload20BFits31BAndOverflowFails` (31 B geçer, 32 B kalır) |
| **10.3** | Mini-Beacon alanları: `people_count` (4 bit, 15=yok), `pil` (4 bit, %6 adım, 15=yok), `accuracy_log` (1 B, 1 m–10 km), `urgency` yok | **uyumlu** | `MiniBeaconCodec.kt`, `AccuracyLogCodec`, `MiniBeaconCodecTest` (round-trip + sentinel + sınır testleri) |
| **10.3** | Mini-Beacon konum çözünürlüğü (tasarım hedefi ~1.2–2.4 m vs v1.1 `1e-4°` ~11 m) | **bilinçli sapma (ADR-009)** | 31 B bütçesinde 4 B pay bırakmak ve açık Legacy yayında santimetre hassasiyeti ifşa etmemek için `int24` `1e-4°` (~11 m) seçildi; hassas `1e-7°` Tam Paket'tedir |
| **10.3** | Tam Paket `device_id` (8 B = `SHA-256(pubKey)[0..7]`) | **uyumlu** | `DeviceIdDeriver.derive`, `FullPacketCodec.encode/decode` doğrulaması, `FullPacketCodecTest` |
| **10.3** | Tam Paket üst sınırı 200 B, `sealed_key_id` (1 B), `note` + isteğe bağlı TLV (`0x01..0x04`) | **uyumlu** | `FULL_PACKET_MAX_BYTES=200`; `FullPacketCodecTest.fullPacketSizeBoundary_200PassesAnd201Fails` (200 B geçer, 201 B kalır); `tlv_skipsUnknownTypesForForwardCompatibilityAndRejectsMalformedTlvs` |
| **10.3** | `created_epoch_sec` yalnızca İPUCU; mutlak zamanı sunucu kurar | **uyumlu** | Alan `createdEpochSecHint` olarak adlandırıldı ve `docs/PROTOCOL_V1_1.md` + KDoc içinde belgelendi |
| **10.3** | `kisa_id = HMAC-SHA256(k_cihaz, message_id)[0..3]`, `(kisa_id, seq)` geçici anahtarı, `age_min` + mod-256 taşma | **uyumlu** | `KisaIdDeriver`, `SightingTempKey`, `SeqWrapHelper`, `KisaIdAndSeqWrapTest` |
| **10.3 / 10.5** | `k_cihaz` sağlama (provisioning) ve çevrimdışı ilk kurulumda HMAC üretimi | **sapma, karar bekliyor (ADR-010)** | Keystore simetrik anahtar dışa aktarılamaz; çevrimiçi ön-kayıt vs çevrimdışı fallback Faz 3'te karara bağlanacak |
| **10.5 / 5.2** | `LOCATION_PRIVACY_MODE` ve kaba konum ızgarası `0.001°` (~110 m) | **uyumlu (üretim varsayılanı karar bekliyor — ADR-005)** | `COARSE_GRID_DEGREES = 0.001` (`GeoPoint.toCoarse()`), her iki kodekte testli; üretim KVKK varsayılanı karar bekliyor |
| **10.5 / 5.2** | Test amaçlı 36 B AES-GCM sealer'ın üretim/release derlemesinde yasaklanması | **uyumlu** | `AesGcmLocationSealer` yalnızca `protocol/src/test/kotlin` içindedir + `:app:verifyNoTestCryptoInRelease` ihlalde derlemeyi kırar (M5 mutasyon testiyle kanıtlandı) |
| **5.2** | Standart kriptografi (kendi kriptosu yok), gerçek konum/kişisel veri yok | **uyumlu** | Yalnızca JCA `HmacSHA256`, `SHA256withECDSA` (P-256), `SHA-256`; Android Keystore adaptörü Faz 2'de |
| **Araç Zinciri** | Gradle 8.9 yerine 8.14 kullanımı | **bilinçli sapma (ADR-008)** | AGP 8.7.3 + JDK 21 uyumu için Gradle 8.14 sabitlendi |

---

## 2. Doğrulanan Test, Çapraz Uygulama, Mutasyon ve Kapsam Kanıtları
- **JaCoCo Kapsamı (`:protocol`):** Satır **`98.32%`**, Dal **`82.95%`** (`MiniBeaconCodec %93.5`, `FullPacketCodec %85.3`, `EcdsaSignatureFormat %83.3`, `HmacSha256`/`DeviceIdDeriver`/`KisaIdDeriver`/`JvmEcdsaP256Verifier` `%100`).
- **Kalan Kapsanmayan Dalların Gerekçesi (88/516 dal):**
  - `MiniBeacon`/`FullPacket` veri sınıflarının `equals`/`hashCode` kısa devre dallarının tüm tek-alan fark permütasyonları (~44 dal) — alan bazlı doğrulama kodek round-trip testleriyle zaten kanıtlı.
  - `FullPacketCodec.encode` içindeki savunmacı `effectiveSealed.size > 255 || noteBytes.size > 255 || tlvBytes.size > 255` kontrolü (~6 dal) — `totalLen > 200` kapısı bunu önceden reddettiği için ulaşılamaz (savunmacı koruma).
  - `FullPacketCodec.encode` içindeki `rawSig.size != 64` (~2 dal) — `PacketSigner` sözleşmesi her zaman 64 B üretir.
  - `EcdsaSignatureFormat.derToRaw64` içindeki uzun-biçim ASN.1 uzunluk (`len > 127` dalı, ~4 dal) — P-256 DER imzaları en fazla 72 B olduğu için pratikte ulaşılamaz.
  - `GeoPoint.toCoarse()` / `SeqWrapHelper` tekil kenar dalları (~6 dal).
- **Çapraz Uygulama Testi (A3 + A4):** `docs/golden/golden_vectors.json` (15 geçerli mini-beacon + 15 geçerli tam paket + 5 geçerli sighting record + 35 geçersiz = **70 vektör**; ilk koşuda 60 vektör) hem Kotlin `GoldenVectorsTest` hem de yalnızca `docs/PROTOCOL_V1_1.md`'ye bakılarak yazılan bağımsız `tools/verify_py/verify_vectors.py` (Python 3.13 + `cryptography`) ile koşuldu.
  - **İlk Koşu Çıktısı (DEVLOG Adım 14, A3 kapanışı):** İlk koşuda **60 / 60 GEÇTİ, 0 fark** (`PASS: 60/60 golden vectors verified independently by Python`) alındı; `SightingRecord` v1 eklemesinden sonra **70 / 70 GEÇTİ, 0 fark**.
  - **Fark çıkmamış olsa da spesifikasyonda (`docs/PROTOCOL_V1_1.md`) potansiyel olarak belirsiz olabilecek 5 nokta:**
    1. **TLV tekrarlayan tip kuralı:** `PROTOCOL_V1_1.md` bilinmeyen TLV tiplerinin atlanacağını ve bozuk TLV'nin reddedileceğini söyler; aynı TLV tipinin tek pakette birden fazla kez geçmesinin (örn. iki adet `0x01`) serbest mi yoksa red mi olduğu açıkça belirtilmemiştir (Kotlin kodeği şu an yinelenen tipi reddeder).
    2. **Sıfır uzunluklu TLV değeri (`len == 0`):** `PROTOCOL_V1_1.md` tip/uzunluk/değer formatını tanımlar ancak `len == 0` olan boş bir TLV kaydının geçerli olup olmadığı metinde açıkça hükme bağlanmamıştır (Kotlin ve Python kodekleri şu an `len == 0` kabul eder).
    3. **Sıkıştırılmış P-256 açık anahtar vs X.509 SPKI formatı:** `device_id = SHA-256(pubKey)[0..7]` formülünde açık anahtarın 33 B SEC1 sıkıştırılmış baytları mı yoksa 91 B X.509 SPKI DER baytları mı olduğu Faz 3 `/v1/devices/register` ile birlikte kesinleştirilmelidir (Faz 1/2 kodeği X.509 SPKI üzerinden türetirken Faz 3 API 33 B sıkıştırılmış anahtarı kabul eder — sunucu hem 33 B sıkıştırılmış anahtardan X.509 SPKI'ye çevrim hem de tek kanonik `device_id` türetimi kuralını `openapi.yaml` ve `PROTOCOL_V1_1.md` içinde hizalamalıdır).
    4. **Negatif koordinatlarda `int24` ikiye tümleyen (two's complement) sınır değeri (`-8388608`):** `1e-4°` ölçekli `int24` kodlamasında `-90.0000°` (`-900000`) ve `-180.0000°` (`-1800000`) geçerli aralıktadır, ancak `0x800000` (`-8388608`) gibi coğrafi sınır dışı değerlerin decode aşamasında reddedilme zorunluluğu yalnızca üst/alt derece aralığı (`[-90, 90]`, `[-180, 180]`) üzerinden dolaylıdır.
    5. **`sealed_key_id` ve `HAS_SEALED` tutarsızlığı + `note` UTF-8 doğrulaması:** `sealed_len == 0` iken `sealed_key_id != 0` durumunun reddi ve `note` alanının geçersiz UTF-8 bayt dizilerinde nasıl davranacağı (replacement char mı, hata mı) spesifikasyon metninde açıkça listelenmelidir.
- **500x ECDSA Stres Testi:** `EcdsaSignatureFormatStressTest` — 500 rastgele P-256 imzada DER <-> 64 B ham `R||S` dönüşümü geçti.
- **Mutasyon Testleri (M6–M14 — 9 / 9 Yakalandı):**
  - `M6` (Mini-Beacon HMAC aralığı 1 B daraltma): `EXIT=1` (`GoldenVectorsTest`, `MiniBeaconCodecTest`)
  - `M7` (Tam Paket imzasından HMAC çıkar): `EXIT=1` (`FullPacketCodecTest`)
  - `M8` (`kisa_id` kontrolünü kaldır): İlk koşuda `EXIT=0` (test boşluğu tespit edildi!) -> geçerli HMAC+ECDSA'lı sahte `kisa_id` testi eklendi -> yeniden koşuda `EXIT=1` (`ProtocolBranchValidationTest`)
  - `M9` (`device_id` kontrolünü kaldır): İlk koşuda `EXIT=0` (test boşluğu tespit edildi!) -> geçerli HMAC+ECDSA'lı sahte `device_id` testi eklendi -> yeniden koşuda `EXIT=1` (`ProtocolBranchValidationTest`)
  - `M10` (`seq` yenilik sırasını ters çevir): `EXIT=1` (`KisaIdAndSeqWrapTest`)
  - `M11` (Bilinmeyen TLV'yi reddet): `EXIT=1` (`FullPacketCodecTest`, `GoldenVectorsTest`)
  - `M12` (Kaba konum `floor` -> truncate-toward-zero): `EXIT=1` (`MiniBeaconCodecTest` negatif koordinat testi)
  - `M13` (`age_min` 65535 doyurmasını kaldır): `EXIT=1` (`KisaIdAndSeqWrapTest`)
  - `M14` (`AccuracyLog` `0xFF` sentinelini geçerli say): `EXIT=1` (`GoldenVectorsTest`, `MiniBeaconCodecTest`)
- **Release R8/ProGuard (A6):** `assembleStandardRelease` (`isMinifyEnabled = true`, `-keep class com.canbagi.protocol.** { *; }`, imzasız release APK) + `lintVitalStandardRelease` + `verifyNoTestCryptoInRelease` -> **`BUILD SUCCESSFUL`**.
