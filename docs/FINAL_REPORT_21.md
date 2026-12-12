# CanBağı — Faz 14 Kapanış Raporu (`FINAL_REPORT_21`)

> Tarih: 2026-12-12  
> Kapsam: **Faz 14 (G0–G10)**: A→B→C aktarımı (`SYNC_V1` üzerinden), Faz 13.1 mutasyon kapanışı ve 6. Seans planı (`ALTINCI SEANS`).  
> Commit aralığı: `9435a16..HEAD` (`2854e0a`, `f59b325`, `e6c4cf1`, `f84521f`, `bc0e39a` + kapanış commit'i)

---

## 1. Durum Özet Tablosu

| Bileşen / Kapsam | Durum | Kanıt / Not |
|---|---|---|
| Faz 13.1 mutasyon yeniden doğrulaması (`G0`) | **DERLENDİ+TEST GEÇTİ** | `F13_M1..F13_M8` gerçek JUnit çıktılarına güncellendi (`docs/FINAL_REPORT_20.md`) |
| `RELAY_ANDROID.md` + taşıma parçalama + 25 vektör + Python doğrulayıcı (`G1`) | **DERLENDİ+TEST GEÇTİ** | `RelayTransportChunkerTest` (3/3), `verify_relay_transport.py` (`25/25`, 11 geçersiz) |
| Tek `BluetoothGattServer` SYNC servisi + `CarrierBeaconController` (`G2–G3`) | **DERLENDİ+TEST GEÇTİ** | `RelayGattServerTest` (2/2), `CarrierBeaconControllerTest` (2/2), `SessionRecorderTest` (5/5) |
| Relay tarama filtresi + `RelayScheduler` + `SyncEngine` + depo birleştirme (`G4–G5`) | **DERLENDİ+TEST GEÇTİ** | `:core:test` (29/29), `FakeBleAirwayRelayTest` (2/2), `RelayStoreMergeAndOutboxTest` (2/2) |
| UI (aktarılan satır/özet/bilgi sayfası/Ayarlar relay + 5 ekran görüntüsü) (`G6`) | **DERLENDİ+TEST GEÇTİ** | `RelayNearbyUiTest` (2/2), `AndroidScreenshotsTest` (`29..33` PNG'ler) |
| Sunucu A→B→C 10-adım E2E + Python sözleşme testi (`G7`) | **DERLENDİ+TEST GEÇTİ** | `RelayEndToEndServerTest` (1/1), `PythonContractIntegrationTest` (1/1) |
| Seans Raporu relay metrikleri + `SYNC servisi` huni satırı (`G8`) | **DERLENDİ+TEST GEÇTİ** | `RelaySessionReportTest` (1/1) |
| `SESSION_GUIDE.md` 6. Seans rehberi (`G9`) | **KODLANDI-DOĞRULANMADI** | Belge güncellendi; insanlı 3-telefon saha testi henüz koşulmadı |
| Gerçek Android BLE çoklu-yayın, GATT SYNC, RSSI ve pil tüketimi | **CİHAZ TESTİ BEKLİYOR** | Realme + Xiaomi + Samsung donanım davranışları yalnızca `FakeBleAirway` ile JVM'de test edildi |
| `:server` PostgreSQL + PostGIS Docker testi (`PostgresPostGisIntegrationTest`) | **ORTAM** | Bu Windows oturumunda Docker Desktop daemon kapalı olduğu için çalışamadı (`DockerClientProviderStrategy`) |
| Protokol bayt değişikliği (Kapsam Dışı), iOS, otomatik tetikleme, kurtarıcı komutu | **YAPILMADI** | Bilinçli kapsam dışı (K1–K7 ve durma kuralları gereği değiştirilmedi) |

---

## 2. Görev Sonuçları (`G0–G10`)

- **G0 (`2854e0a`):** `FINAL_REPORT_20.md` Bölüm 5'teki `F13_M1..F13_M8` mutasyonları tek tek yeniden enjekte edilip gerçek JUnit `<failure>` iletileri ve `Dosya.kt:satır` konumları işlendi; tüm kontrol testleri yeşile döndü.
- **G1 (`f59b325`):** `docs/RELAY_ANDROID.md` yazıldı; `SpikeConfig.kt` içine `SYNC_SERVICE_UUID` ve karakteristik UUID'leri (`SUMMARY`, `TRANSFER`, `ACK`) eklendi. `RelayTransportChunker` (`hdr(6B) + parça`) ile `SYNC_V1` baytlarının altında çalışan taşıma katmanı, 25 vektörlük `docs/golden/relay_transport_vectors.json` (14 geçerli, 11 geçersiz) ve bağımsız `tools/verify_py/verify_relay_transport.py` doğrulandı.
- **G2 (`e6c4cf1`):** `RelayGattServer.kt` (`RelayGattSessionHandler`) ile eşzamanlı tek istemci kilidi, parça/oturum/yazma-okuma bütçesi (≤4 KB aktarım, maks 5 kayıt), 4-hex eş hash loglaması ve `AndroidGattServerTransport` içinde tek `BluetoothGattServer` altında `TEST_SERVICE_UUID` + `SYNC_SERVICE_UUID` sunumu eklendi.
- **G3 (`e6c4cf1`):** `CarrierBeaconController` yalnızca K2 koşulları tamamsa (taşınabilir hop=0/ACK'siz/TTL-içinde kayıt ≥1, pil ≥%20, relay açık, aktif SOS yok, `isMultipleAdvertisementSupported=true`) `LOW_POWER` + `TX MEDIUM` taşıyıcı varlık yayını başlatır; `CARRIER_BEACON_START`/`STOP` sebep kodlarıyla raporlanır.
- **G4 (`f84521f`):** `AndroidBleScanner` filtrelerine `SYNC_SERVICE_UUID` ve `RawRadioMetrics`'e `"SYNC servisi"` huni satırı eklendi. `RelayScheduler` (Ara açık veya ham akış düşükken askıya alma, eş başına 60 sn başarı / 30 sn→10 dk üstel hata beklemesi, ayrı `relayExecutor` dispatçı) + `SyncEngine` (`maxHop=1`, `ingestDirectFullPacketUnverified`, `exportServerAcks`) üçlü sahte cihaz testinde (`FakeBleAirwayRelayTest`) doğrulandı.
- **G5 (`f84521f`):** `MessageStore`, `CanBagiDatabase` (`v2`, `MIGRATION_1_2`) ve `NearbyCallsRepository` aynı `message_id` için **doğrudan > aktarılan** birleştirmesi, `source_age` tabanlı etkin yaş/TTL hesabı, C'nin kendi `sighting`'i + aktarılan `full_packet`'i yüklemesi ve sunucu ACK sonrası taşımanın durması ile güncellendi; ADR-014 (`sight:mini:`) kayıtları korundu.
- **G6 (`bc0e39a`):** `NearbyAndFollowScreens.kt` üzerinde aktarılan satırlarda `"Aktarılan · X dk önce"` metni, sinyal çubuğunun kaldırılması, kişi sayısı görünürlüğü, sıralamada aktarılanların alta inmesi, özet satırında `"+N aktarılan"`, Ara dokunuşunda `"Bu çağrı doğrudan duyulmuyor. Takip için yaklaşın."` bilgi sayfası ve Ayarlar `"Aktarım (relay)"` anahtarı (K7: debug açık, release kapalı) + 5 yeni ekran görüntüsü (`29..33`) eklendi.
- **G7 (`bc0e39a`):** `RelayEndToEndServerTest.kt` + `verify_server_contract.py` ile 10 adımlı JVM A→B→C→sunucu akışı test edildi.
- **G8 (`bc0e39a`):** `SessionRecorder.kt` (`formatText()`, `computeSummary()`, `sanitizeDetails` `latency_ms` istisnası) taşıyıcı yayın süresi/durma nedenleri, eş hash başına varlık algısı, relay oturum başarı/hata/süre/gecikme ve birleşme sayılarını ham MAC sızıntısı olmadan raporlar.
- **G9 (`bc0e39a`):** `docs/SESSION_GUIDE.md` sonuna **ALTINCI SEANS** (9 senaryo, üst-4 öncelik sırası, Firewall `8080` + `baslat_yerel.ps1`, nRF Connect `X1–X3`, `rapor_<rol>_<model>_<adim>.txt` adlandırması) eklendi.
- **G10 (Kapanış):** Temiz derleme, test envanteri, lint, yasak ifade, 16 KB, PowerShell AST, protokol bayt değişmezliği ve `10/10` mutasyon tablosu tamamlandı.

---

## 3. A→B→C JVM Uçtan Uca (`RelayEndToEndServerTest`) Adım Adım Sonuç

1. **Kayıt:** A (`victim`), B (`carrier`) ve C (`relayer`) gerçek Ktor test sunucusuna kayıt oldu (`POST /v1/devices/register`, `k_cihaz` alındı).
2. **A SOS yayını:** A gerçek imzalı SOS `FullPacket` (`seq=1`) ve mini-beacon üretti.
3. **B doğrudan yakalama (`hop=0`):** `FakeBleAirway` üzerinden B, A'yı doğrudan duyup GATT ile tam paketi aldı (`hop=0`).
4. **C menzil dışı aktarım (`hop=1`):** C, A'yı doğrudan duymadan B'nin `SYNC_SERVICE_UUID` taşıyıcı varlığını görüp özet değişimiyle (`SYNC_V1`) A'nın kaydını `hop=1` olarak aldı.
5. **C sunucuya yükleme:** C kendi gözlemi (`sighting`) + aktarılan tam paketi (`POST /v1/batches`) yükledi.
6. **Olay + imza doğrulama:** `GET /v1/incidents` çağrısında olay göründü; C'nin sighting'i ayrı kaydedildi ve kaynak imzası doğrulandı.
7. **Idempotency:** B de aynı A olayını yüklediğinde ikinci olay oluşmadı (`incidents.size == 1`, B ve C sighting'leri tek olay altında).
8. **Sahte kaynak imzası reddi:** Gövde üzerinde tek bayt değiştirilerek bozulan sahte kaynak imzalı aktarım paketi sunucudan `status="rejected"` döndü ve ACK almadı (`acks.size == 0`).
9. **Kötü niyetli taşıyıcı reddi:** `RelayGattSessionHandler` ve `SyncEngine` bozuk/sıra dışı taşıma parçasını (`ERR_BAD_CHUNK`) ve `hop >= maxHop` döngü manipülasyonunu reddetti.
10. **Tombstone kapanışı:** A `"Güvendeyim"` (tombstone) yayınladı; B üzerinden aktarımla C'ye ulaşıp C tarafından sunucuya yüklendiğinde `GET /v1/incidents` olayı kapalı duruma geçti.

---

## 4. Test Sayıları, Derleme ve Doğrulama Özeti

- **Önceki baz:** Faz 13 (`FINAL_REPORT_20`): `351 JVM + 8 Panel = 359`.
- **Faz 14 sonucu (`python tools\test_inventory.py`):** **`370 JVM + 8 Panel = 378 PASS` (`+19` yeni/güncel geçişli test; 0 başarısız, 0 atlanan).** *(Not: Docker Desktop açıkken `PostgresPostGisIntegrationTest` ile `:server` 41/41, toplam `379` olur; Docker kapalı olduğu için bu test **ORTAM** işaretlendi.)*
  - `:protocol:test`: **37/37** PASS (8 sınıf)
  - `:core:test`: **29/29** PASS (9 sınıf)
  - `:sim:test`: **10/10** PASS (2 sınıf)
  - `:app:testStandardDebugUnitTest`: **254/254** PASS (76 sınıf)
  - `:server:test` (non-Docker): **40/40** PASS (8 sınıf — `PostgresPostGisIntegrationTest` **ORTAM**, Docker daemon kapalı)
  - `/panel` (`npm run build` + `npm test`): **8/8** Vitest PASS
- **Gradle & Güvenlik Kontrolleri:**
  - `assembleStandardDebug`, `assembleNflTestDebug`, `assembleStandardRelease`: **GEÇTİ**
  - `lintStandardDebug`: **0 hata**
  - `verifyNoTestCryptoInRelease`, `verifyNoCleartextInRelease`: **GEÇTİ**
  - `tools\check_16kb.ps1` (`app-standard-debug.apk` & `app-standard-release-unsigned.apk`): **16 KB UYUMLU** (`zipalign -P 16 -c 4 exit=0`, 64-bit `.so` `p_align=16384`)
  - `tools\verify_py\verify_relay_transport.py`: **25/25 PASS** (`invalid=11`)
  - `tools\verify_py\verify_server_contract.py`: **GEÇTİ** (`PythonContractIntegrationTest`)
  - PowerShell AST taraması: **0 hata**
  - Yasak ifade taraması: `AfetMesh=0`, `Kurdish_TR=0`, `ACTION_CALL=0`, `CALL_PHONE=2` (yalnızca KDoc yasağı yorumları), UI yasağı metinleri=0 (`"Aktarım"` serbest; yalnızca eski Faz 9.3 `"Yakındaki..."` dizgileri ve iç `testTag` adları mevcut).

---

## 5. Protokol Bayt Değişmezliği Kanıtı

Komut: `git diff --stat 2854e0a~1..HEAD -- android/protocol`  
Çıktı: **Boş (0 değişen dosya)**.  
`FullPacketCodec`, `MiniBeaconCodec`, `CommandPacketCodec`, `SightingRecordCodec` ve `SyncCodec` (`SYNC_V1`) ikili çerçevelerine tek bayt dokunulmadı; taşıma parçalaması (`RelayTransportChunker`, 6 B başlık) yalnızca Bluetooth GATT taşıma zarfında kalır.

---

## 6. Mutasyon Tablosu (10/10 — Gerçek JUnit Başarısızlık Çıktıları)

| Kod | Mutasyon (dosya & değişim) | Yakalayan Tekil Test ve Konumu | Gerçek Hata Çıktısı | Kontrol Testi |
|---|---|---|---|---|
| `F14_M1` | `RelayTransportChunker.kt`: sıra kontrolü `false && hdr.chunkIndex != expectedChunkIndex` | `RelayTransportChunkerTest#g1_rejectsOutOfOrderCorruptHeaderSessionMismatchAndOversizedFrames` (`RelayTransportChunkerTest.kt:61`) | `java.lang.AssertionError: Parca 0 sonrasi sira atlayip 2 gelirse RelayTransportException atilmalidir: expected com.canbagi.app.domain.RelayTransportException to be thrown, but nothing was thrown` | Diğer 2 `RelayTransportChunkerTest` testi geçti (`2/2`) |
| `F14_M2` | `RelayGattServer.kt`: aktif eş kilidi atla (`false && activePeerHash != null`) | `RelayGattServerTest#g2_handlesSummaryReadChunkedTransferAckWriteRejectsConcurrentSecondPeerAndLogsShortHashOnly` (`RelayGattServerTest.kt:59`) | `java.lang.AssertionError: Es zamanli ikinci istemci BUSY ile reddedilmelidir` | `CarrierBeaconControllerTest` geçti (`2/2`) |
| `F14_M3` | `CarrierBeaconController.kt`: pil `%20` kontrolü devre dışı | `CarrierBeaconControllerTest#g3_enforcesAllK2ConditionsStopsOnLowBatteryEmptyRecordsOrActiveSosAndLogsEvents` (`CarrierBeaconControllerTest.kt:82`) | `java.lang.AssertionError: Pil %20 altina dusunce tasiyici yayini durmalidir` | `RelayGattServerTest` geçti (`2/2`) |
| `F14_M4` | `CarrierBeaconController.kt`: `activeSos` kontrolü devre dışı | `CarrierBeaconControllerTest#g3_enforcesAllK2ConditionsStopsOnLowBatteryEmptyRecordsOrActiveSosAndLogsEvents` (`CarrierBeaconControllerTest.kt:97`) | `java.lang.AssertionError: Aktif SOS baslayinca tek set kurali (K3) geregi tasiyici yayini durmalidir` | `SessionRecorderTest` diğer testi geçti (`1/1`) |
| `F14_M5` | `SyncEngine.kt`: `meta.hopCount < maxHop` yerine `true` | `FakeBleAirwayRelayTest#g4_threeDeviceRelayReachesCWithin15Seconds_neverReRelaysHop1AndNeverRefetchesDuplicate` (`FakeBleAirwayRelayTest.kt:234`) | `java.lang.AssertionError: hop=1 kayit C'de tekrar aktarilmamalidir (K4) expected:<0> but was:<1>` | `RelayStoreMergeAndOutboxTest` geçti (`2/2`) |
| `F14_M6` | `RelayClientAndScheduler.kt`: `isFollowScreenOpen()` engelini kaldır | `FakeBleAirwayRelayTest#g4_suspendsWhenFollowOpenOrRawFlowLowAndEnforcesCooldownAndSingleGattLock` (`FakeBleAirwayRelayTest.kt:291`) | `java.lang.AssertionError: Ara ekrani acikken relay oturumu baslamamalidir` | `RelayStoreMergeAndOutboxTest` geçti (`2/2`) |
| `F14_M7` | `NearbyCallsRepository.kt`: `val hasDirect = false` (birleştirmeyi kapat) | `RelayStoreMergeAndOutboxTest#g5_mergesRelayedAndDirectWithDirectWinning_appliesSourceAgeTtl_andKeepsAdr014Intact` (`RelayStoreMergeAndOutboxTest.kt:121`) | `java.lang.AssertionError: Birlestirme sonrasi dogrudan kazanmalidir (isRelayed=false)` | `FakeBleAirwayRelayTest` geçti (`2/2`) |
| `F14_M8` | `NearbyAndFollowScreens.kt`: `if (!item.isRelayed)` yerine `if (true)` (aktarılana çubuk göster) | `RelayNearbyUiTest#g6_relayedRowOmitsSignalBarsShowsSummaryLineBlocksFollowAndOpensInfoSheet` (`RelayNearbyUiTest.kt:100`) | `java.lang.AssertionError: Failed: assertDoesNotExist. Reason: Did not expect any node but found '1' node that satisfies: (TestTag = 'signal_bars_msg:relayed1')` | `RelayNearbyUiTest` diğer test geçti (`1/1`) |
| `F14_M9` | `UploadValidationPipeline.kt`: `FullPacketCodec.decode(..., verifier = { true })` | `RelayEndToEndServerTest#g7_tenStepRelayEndToEndFromAToBToCToServerIncludingMaliciousAndTombstoneClosure` (`RelayEndToEndServerTest.kt:251`) | `org.junit.ComparisonFailure: Sahte kaynak imzali paket sunucuda rejected olmalidir expected:<[rejected]> but was:<[duplicate]>` | `RealSosUploadEndToEndTest` (`2/2`) ve `Faz4ServerB0Test` (`14/14`) geçti; aynı `UploadValidationPipeline` doğrulaması paylaşıldığı için `ServerHttpApiTest#all70GoldenVectorsOverHttp_validAcceptedAndInvalidRejected` de `FP_INV07_BAD_SIG` üzerinde yakaladı |
| `F14_M10` | `SessionRecorder.kt`: taşıyıcı yayın süresi satırını kaldır | `RelaySessionReportTest#g8_reportsAllRelayMetricsAndSyncFunnelWithoutRawMacOrCoords` (`RelaySessionReportTest.kt:40`) | `java.lang.AssertionError: Raporda tasiyici yayin suresi (4000 ms) yer almalidir` | `SessionRecorderTest` geçti (`5/5`) |

---

## 7. Kendi Bulduğumuz Hatalar (Faz 14 Sırasında Yakalanıp Çözülen)

1. **`SessionRecorder.sanitizeDetails` (`latency_ms` süzgeci):** `lowerKey.contains("lat")` kontrolü enlem filtresi sanılarak `"latency_ms"` detayını da siliyordu; `!lowerKey.contains("latency")` istisnasıyla `RELAY_RECORD_RECEIVED` aktarım gecikmesi korundu.
2. **Self-loop eş kimliği (`MainActivity.kt`):** `onSummaryWrittenComputeTransfer` ilk yazıldığında B'nin kendi `localDeviceId`'sini `peerDeviceId` veriyordu (`SyncEngine` döngü korumasını tetiklerdi); uzak istemci için sentetik peer ID geçirildi.
3. **Boşta (`!sosOnNow`) SYNC GATT sunucusu (`MainActivity.kt`):** `sharedGattServer` yalnızca SOS aktifken açılıyordu, B boşta taşırken C bağlanamazdı; `evaluateCarrierBeaconRef()` içinde taşıyıcı yayını açıkken de `sharedGattServer` ayakta tutuluyor.
4. **3-parça sıra atlama boşluğu (`RelayTransportChunkerTest`):** İlk test yalnızca `chunkIndex != 0` (`activeSessionId == null`) dalını vuruyordu; `F14_M1` sırasında `[0, 2]` senaryosu eklenerek `chunkIndex != expectedChunkIndex` dalı da testle bağlandı.
5. **UI satır tıklama sızıntısı (`NearbyAroundMeScreen`):** Aktarılan satıra dokunulunca hem bilgi sayfası hem `onSelectCall` tetiklenebiliyordu; `onSelectCall` yalnızca doğrudan satırlara kısıtlandı.

---

## 8. Güvenmediğimiz 5 Nokta (Cihaz Testi / Riskler)

1. **Gerçek Android BLE aynı anda `BluetoothGattServer` + çoklu yayın + tarama kararlılığı:** Realme/Xiaomi/Samsung yongalarında `isMultipleAdvertisementSupported`, `SYNC_SERVICE_UUID` scan response/adv bütçesi ve GATT + Scan çakışması yalnızca `FakeBleAirway` ile test edildi (**CİHAZ TESTİ BEKLİYOR**).
2. **Xiaomi TX yavaşlığı + 6 sn GATT oturum tavanı:** Xiaomi'nin 2,02 sn katlı yakalama davranışı donanım/yonga kaynaklı çıkarsa, `MTU 247` parçalı SYNC transferi 6 sn tavanına çarpabilir (**6. Seans `X2` ve `M1..M5` sonuçları belirleyecek**).
3. **Örnek içi ACK geri yayılımı gecikmesi:** B'nin sunucuya hiç bağlanamadığı tamamen çevrimdışı alanda C'nin yüklediği çağrıya sunucu ACK'inin C→B'ye tekrar GATT ile dönmesi C'nin taşıyıcı yayını açıp B'nin C'ye bağlanmasına dayanır; pil ≥%20 ve hareket penceresinde zamanlama hassastır.
4. **Windows yerel ağ & okul Wi-Fi yalıtımı:** Hotspot veya okul ağında AP isolation açıksa telefon PC'nin `:8080` portuna doğrudan ulaşamaz (`adb reverse tcp:8080 tcp:8080` alternatifi gerekir; **ORTAM**).
5. **Room `MIGRATION_1_2` şema geçişi canlı cihazda:** Şema JSON (`2.json`) ve `AutoMigration`/manuel `MIGRATION_1_2` eklendi, ancak önceki sürüm APK'nın üzerine kurularak enstrümante yükseltme testi henüz gerçek cihazda çalıştırılmadı (**CİHAZ TESTİ BEKLİYOR**).
