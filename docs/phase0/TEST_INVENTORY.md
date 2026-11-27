# Birim Test Envanteri — CanBağı (`:protocol` + `:app`)

Her test sınıfı, test metodu ve kanıtladığı iddia aşağıda listelenmiştir.

## A) `:protocol` Modülü (Saf Kotlin JVM — 18 Test)

| Test Sınıfı | Test Adı | Neyi İddia Eder / Kanıtlar |
|-------------|----------|----------------------------|
| `MiniBeaconCodecTest` | `legacyAdvByteLimits_v11Payload20BFits31BAndOverflowFails` | v1.1 20 B yükün 3 B Flags ile 27 B (≤31 B) olduğunu; 24 B yükün 31 B ile geçtiğini, 25 B yükün 32 B ile kaldığını kanıtlar |
| `MiniBeaconCodecTest` | `accuracyLogCodec_covers1mTo10kmAndUnknown` | 1 B log ölçek doğruluğun 1 m–10 km aralığını <%3 bağıl hatayla kapsadığını, `null`/`0xFF` sentinelini ve negatif/256 reddini kanıtlar |
| `MiniBeaconCodecTest` | `encodeDecode_roundTrip_v11PeopleBattery6PctAndAccuracyLog` | `peopleCount`, %6 adımlı pil, log doğruluk, `kisa_id`, `seq`, `age`, konum ve bayrakların 20 B round-trip doğruluğunu kanıtlar |
| `MiniBeaconCodecTest` | `encodeDecode_unknownSentinelsForPeopleBatteryAccuracyAndLocation` | Tüm bilinmiyor sentinellerinin (`people=15`, `pil=15`, `acc=0xFF`, `loc=0x7FFFFF`) doğru kodlanıp çözüldüğünü kanıtlar |
| `MiniBeaconCodecTest` | `encodeDecode_extremeValidValues` | `±90°`, `±180°`, `0/0`, `people=14`, `pil=100%->84%`, `acc=10km`, `seq=255`, `age=65535` uç değerlerinin bozulmadığını kanıtlar |
| `MiniBeaconCodecTest` | `privacyMode_coarseQuantizesTo0001DegApprox110m` | `COARSE_PLAIN_PRECISE_SEALED` modunda koordinatın `0.001°` (~110 m) ızgarasına yuvarlandığını ve `isCoarseLocation=true` olduğunu kanıtlar |
| `MiniBeaconCodecTest` | `decode_rejectsWrongSizeAndEverySingleBitFlipAndWrongKey` | 19 B (sınır-1), 21 B (sınır+1), 0 B, yanlış anahtar ve 20 baytın her birinde tek bit çevrilmesinin HMAC ile reddedildiğini kanıtlar |
| `MiniBeaconCodecTest` | `decode_withoutKey_stillRejectsMalformedVersionAndSentinels` | Anahtarsız gönüllü çözümlemede bile bozuk sürüm (v2) ve tutarsız konum sentinelinin reddedildiğini kanıtlar |
| `MiniBeaconCodecTest` | `modelValidation_rejectsOutOfRangeInputs` | `±90.0001`, `±180.0001`, `NaN`, `Infinity`, `people=15/-1`, `pil=101`, `acc=-5`, `seq=256`, `age=65536` değerlerinin reddedildiğini kanıtlar |
| `FullPacketCodecTest` | `encodeDecode_roundTrip_verifiesDeviceIdHmacEcdsaAndTlvs` | `device_id` (8 B), `kisa_id`, `createdEpochSecHint`, 4 tanımlı TLV (`0x01..0x04`), HMAC ve ECDSA P-256 doğrulamasını kanıtlar |
| `FullPacketCodecTest` | `fullPacketSizeBoundary_200PassesAnd201Fails` | Tam 200 B paketin (129 B sabit + 71 B not) geçtiğini, 201 B (72 B ASCII veya 36 Türkçe `ğ`) paketin reddedildiğini kanıtlar |
| `FullPacketCodecTest` | `tlv_skipsUnknownTypesForForwardCompatibilityAndRejectsMalformedTlvs` | Bilinmeyen TLV tipinin (`0x7F`) atlandığını, bilinen TLV'nin korunduğunu, kesik başlık ve taşan uzunluklu TLV'nin reddedildiğini kanıtlar |
| `FullPacketCodecTest` | `privacyMode_coarse0001DegAndSealedKeyId_roundTripAndTamperCheck` | `0.001°` kaba konum + `sealed_key_id=7` + 36 B test AES-GCM mühür round-trip, yanlış AAD ve bozulmuş mühür reddini kanıtlar |
| `FullPacketCodecTest` | `decode_rejectsTamperedSigWrongDeviceIdWrongKeyAndBadSizes` | Yanlış açık anahtar, bozulmuş imza/HMAC, 128 B / 201 B uzunluk, uyumsuz `device_id` ve uyumsuz `kisa_id` reddini kanıtlar |
| `KisaIdAndSeqWrapTest` | `kisaId_derivationIsDeterministicAndSessionScoped` | `kisa_id` deterministikliğini, oturum/anahtar değişiminde farklılaştığını ve sabit zamanlı eşleşmeyi kanıtlar |
| `KisaIdAndSeqWrapTest` | `sightingTempKey_usesContentEqualityInMaps` | `(kisa_id, seq)` geçici anahtarının içerik tabanlı `equals`/`hashCode` ile harita anahtarı olarak çalıştığını kanıtlar |
| `KisaIdAndSeqWrapTest` | `seqWrapHelper_handlesMod256WrapAndAgeOrdering` | `seq` 255->0 taşmasını, `age_min` öncelikli yenilik sıralamasını ve 65535 doyurmasını kanıtlar |
| `EcdsaSignatureFormatStressTest` | `derAndRaw64_roundTripAndVerify_500RandomSignatures` | 500 rastgele P-256 imzada DER <-> 64 B ham `R||S` gidiş-dönüş tutarlılığını ve bozulmuş imza reddini kanıtlar |

## B) `:app` Modülü (Faz 0 Spike — 17 Test)

| Test Sınıfı | Test Adı | Neyi İddia Eder / Kanıtlar |
|-------------|----------|----------------------------|
| `BleCapabilityFormatterTest` | `csvRow_hasExactDeviceMatrixColumnCount` | Modül 1 CSV satırının `device_matrix.csv` 26 sütun şemasıyla birebir uyuştuğunu kanıtlar |
| `BleCapabilityFormatterTest` | `csvRow_escapesCommasInModelName` | Model adındaki virgüllerin RFC-4180 CSV kaçışıyla korunduğunu kanıtlar |
| `BleCapabilityFormatterTest` | `jsonOutput_containsExpectedFieldsAndNoCoordinates` | JSON çıktısında temel alanların bulunduğunu ve `lat`/`lon` bulunmadığını kanıtlar |
| `ScanRecordParserTest` | `parse_detectsAuto3ByteFlagsAnd26ByteMiniBeaconFrame` | Ham `ScanRecord.bytes` içinden 3 B `Flags`, 27 B aktif uzunluk ve v1.1 20 B Mini-Beacon çözümlemesini kanıtlar |
| `ScanRecordParserTest` | `parse_handlesMissingFlagsAndTruncatedAdGracefully` | Kesik/bozuk AD yapısında çökmeden `malformedTruncated=true` dönüldüğünü kanıtlar |
| `ScanRecordParserTest` | `parse_emptyOrAllZeroBytesReturnsEmpty` | Tamamı sıfır 31 B dizide aktif uzunluğun 0 döndüğünü kanıtlar |
| `ExtendedBleHelperTest` | `canUseMode_rejectsWhenHardwareLacksSupportOrLength` | Extended Adv / Coded PHY donanım eksikliğinde veya `maxAdvDataLen` aşımında reddi kanıtlar |
| `FgsUptimeCalculatorTest` | `tracker_recordsNormalHeartbeatsAndDetectsOemDozeStall` | Normal 30 s nabız ile >60 s OEM Doze duraklamasının ayrıştırıldığını kanıtlar |
| `PendingScanLogFormatterTest` | `formatHit_producesDeterministicSummaryWithAndWithoutNulls` | Modül 5 `PendingIntent` log biçiminin deterministik ve null-güvenli olduğunu kanıtlar |
| `GattStatsTrackerTest` | `tracker_computesSuccessRateError133Status8AndAvgMs` | GATT başarı %, Hata 133, Status 8 ve ortalama süre hesabını kanıtlar |
| `GattStatsTrackerTest` | `backoffDelay_growsExponentiallyAndCapsAt5000Ms` | Üstel geri çekilmenin 300->400->800->1600->3200->5000 ms tavanına oturduğunu kanıtlar |
| `GattBenchmarkCoordinatorTest` | `duplicateCallbacksAndLateDisconnect_areIgnoredForSameAttempt` | Aynı denemede çift başarı + geç kopma + timeout çağrılarının yalnızca 1 kez kaydedildiğini kanıtlar |
| `GattBenchmarkCoordinatorTest` | `disconnectError133_recordsFailureAndAppliesBackoffBeforeNextAttempt` | Hata 133 sonrası 400 ms üstel geri çekilme ile sonraki denemeye geçildiğini kanıtlar |
| `GattBenchmarkCoordinatorTest` | `stopMidAttempt_cancelsTimeoutAndIgnoresLateCallbacks` | Orta-denemede `stop()` çağrısının zaman aşımını iptal edip geç callback'leri yok saydığını kanıtlar |
| `GattBenchmarkCoordinatorTest` | `multithreadedRace_timeoutAndCallbackSimultaneously_recordedExactlyOnceAcross50Runs` | 50 gerçek çok-threadli timeout+callback yarışında her zaman tam 1 kayıt alındığını kanıtlar |
| `BatteryBenchmarkRecorderTest` | `compute_calculatesExactOneHourDropRateAndCleanNote` | 60 dk pil düşüşü `%/saat` oranını ve CSV not biçimini kanıtlar |
| `BatteryBenchmarkRecorderTest` | `compute_flagsShortSessionAndChargingWarning` | Şarj takılı, <55 dk ve pil artışı durumlarında uyarı bayraklarını kanıtlar |

## C) `:app` Modülü — Faz 2 & Faz 3 Eklenen Testler (7 Yeni Test -> Toplam 24 Test)

| Test Sınıfı | Test Adı | Neyi İddia Eder / Kanıtlar |
|-------------|----------|----------------------------|
| `VictimSosControllerTest` | `triggerSos_startsBleAnd112DialerDoesNotStopBroadcast` | SOS başlatınca BLE yayınının açıldığını, 112 `ACTION_DIAL` çağrısının BLE yayınını durdurmadığını kanıtlar |
| `VictimSosControllerTest` | `markSafe_producesSignedTombstoneAndStopsAdvertising` | "Güvendeyim" eyleminin imzalı tombstone üretip yayını kapattığını kanıtlar |
| `VictimSosControllerTest` | `outboxUploader_uploadsPendingRecordsAndRecordsAck` | `OutboxUploader` çevrimdışı kayıtları yükleyip ACK işaretlediğini kanıtlar |
| `VictimSosComposeUiTest` | `sosButtonStartsFakeAdvertiser_and112FiresActionDialWithoutStoppingBroadcast` | (Robolectric + Compose UI) SOS tıklaması fake `BleAdvertiser` başlatır; 112 tıklaması `ACTION_DIAL` (`tel:112`) niyeti açar ve BLE yayını DURMAZ |
| `VictimSosComposeUiTest` | `cancelAndMarkSafeButtonsBothProduceSignedTombstones` | (Robolectric + Compose UI) "İptal Et" (`TOMBSTONE:CANCELLED`) ve "Güvendeyim" (`TOMBSTONE:SAFE`) butonlarının ikisinin de `seq=1` imzalı tombstone ürettiğini kanıtlar |
| `HttpUploadApiTest` | `rejectsPlainHttpWhenTestFlagDisabled` | `allowInsecureHttpForTest=false` iken düz `http://` adresinin reddedildiğini (TLS zorunluluğu) kanıtlar |
| `HttpUploadApiTest` | `gzipUploadWithExponentialBackoffRetriesAndOutboxIntegration` | Gerçek `ServerSocket` sahte HTTP sunucusunda gzip sıkıştırma, 503 hatalarında üstel geri çekilme (`100ms, 200ms`) ve `OutboxUploader` entegrasyonunu kanıtlar |

## D) `:server` Modülü — Faz 3 & Faz 3.1 (25 Test)

| Test Sınıfı | Test Adı | Neyi İddia Eder / Kanıtlar |
|-------------|----------|----------------------------|
| `TrustAndValidationUnitTest` | `trustScoreEngine_allFactorsAndLevelsAndCaps` | Tüm güven faktörleri, azalan getiri, 0–100 kırpma ve 4 güven seviyesini kanıtlar |
| `TrustAndValidationUnitTest` | `pipeline_timeReconstructionIgnoresSkewedDeviceClock_andTtlRejectsExpired` | Sunucunun cihaz saatine güvenmeyip `ALIM_ZAMANI - age` kurduğunu ve TTL aşan kaydı `ERR_TTL_EXPIRED` ile reddettiğini kanıtlar |
| `TrustAndValidationUnitTest` | `pipeline_unregisteredDeviceWithTlv05AcceptedAsLowTrust_andWithoutTlv05Rejected` | TLV `0x05` olmadan kayıtsız cihazın reddedildiğini, TLV `0x05` ile `"kayıtsız/düşük güven"` olarak kabul edildiğini kanıtlar |
| `TrustAndValidationUnitTest` | `observerConsistencyFlag_flagsFarObserverOver250m_andNotNullLocationObserver` | >250 m uzaktaki gözlemcide `"tutarsız"` bayrağı, konumsuz gözlemcide bayrak olmadığını kanıtlar |
| `TrustAndValidationUnitTest` | `tombstoneWithHigherSeq_closesRecordAndIncidentMembership` | Daha yüksek `seq`'li imzalı tombstone kaydının olayı kapatıp aktif cihaz sayısını düşürdüğünü kanıtlar |
| `TrustAndValidationUnitTest` | `deviceRateLimit_rejectsRequestsBeyondPerMinuteLimit` | Cihaz başı dakikalık hız sınırı aşılınca `ERR_RATE_LIMITED` döndüğünü kanıtlar |
| `TrustAndValidationUnitTest` | `pipeline_10kFakeIdentityFloodRejectedWithoutCrash` | 10.000 sahte kimlik taşkınının (flood) çökmeden reddedildiğini kanıtlar |
| `TrustAndValidationUnitTest` | `pipeline_coversAllValidationEdgeCasesAndBranches` | Bozuk base64, 0/201 B sınır, bilinmeyen kind, bozuk TLV `0x05`, `ERR_ID_MISMATCH`, mock bayrağı ve gözlemci hız sınırını kanıtlar |
| `ServerHttpApiTest` | `all70GoldenVectorsOverHttp_validAcceptedAndInvalidRejected` | 70/70 altın vektörün HTTP `POST /v1/uploads` üzerinden beklenen kabul/red sonuçlarını verdiğini kanıtlar |
| `ServerHttpApiTest` | `registerDevice_tlsGuardAndCompressed33BKey` | 33 B sıkıştırılmış P-256 kaydı, TLS zorunluluğu (`403`/`201`) ve uyumsuz `device_id` reddini (`400`) kanıtlar |
| `ServerHttpApiTest` | `gzipUpload_idempotency3x_gzipBomb413_malformedJsonAndSqlInjection` | Gzip yükleme, 3x idempotency, imzalı `/v1/acks` doğrulaması, gzip bombası (`413`), bozuk JSON (`400`) ve SQL/kontrol karakterli not güvenliğini kanıtlar |
| `ServerHttpApiTest` | `incidentsRbac_viewerForbiddenOnMutation_operatorSucceeds_andAuditLogRecorded` | JWT+RBAC (`401`/`403`/`200`), cihaz/kişi sayısı ayrımı, denetim izi ve yanıtta koordinat sızmadığını kanıtlar |
| `Faz31HardeningTest` | `a3_recentRegistrationScoresLowerThanMature24hRegistration` | <24 saat kayıtlı cihazın güven skorunun ≥24 saat kayıtlı cihazdan düşük olduğunu kanıtlar |
| `Faz31HardeningTest` | `a3_registrationBurst1000Requests_rateLimitedAndEmitsBurstWarningAudit` | 1000 kayıt patlamasının hız sınırıyla kesildiğini ve `REGISTRATION_BURST_WARNING` kaydı ürettiğini kanıtlar |
| `Faz31HardeningTest` | `a4_fakeBeaconOnlyFlood10000_neverRaisesTrustAndCreatesZeroIncidents` | 10.000 sahte mini-beacon taşkınının güveni yükseltmediğini (`0`) ve olay oluşturmadığını kanıtlar |
| `Faz31HardeningTest` | `a4_twoIndependentObserversCreateCandidate_sameObserverNotCounted_fullPacketResolves_wrongKisaDoesNotMatch` | ADR-014: 2 bağımsız gözlemci adayı, aynı gözlemci tekrarı reddi, tam paketle çözümleme ve yanlış `kisa_id` eşleşmemesini kanıtlar |
| `Faz31HardeningTest` | `a5_prodEnvRefusesEmptyWeakSecretOrInsecureHttp` | `APP_ENV=prod` profilinde boş/zayıf sır veya `ALLOW_INSECURE_HTTP_TEST=true` durumunda sunucunun başlamadığını kanıtlar |
| `Faz31HardeningTest` | `a5_jwtRejectsExpiredToken_futureNbf_andAlgNone` | Süresi dolmuş `exp`, gelecekte `nbf` ve `alg:none` JWT'lerin `401` ile reddedildiğini kanıtlar |
| `Faz31HardeningTest` | `a5_rejectedRecordReceivesNoAck_andServerLogsContainNoCoordinates` | Reddedilen kayda ACK dönülmediğini ve gerçek Logback çıktısında koordinat bulunmadığını kanıtlar |
| `Faz31HardeningTest` | `a1_sameObserverReportedTwiceInSameTarget_neverDoubleCountedInTrustScore` | Aynı gözlemcinin iki farklı zaman penceresinde bildirim yapsa da güven skorunda çift sayılmadığını kanıtlar |
| `Faz31HardeningTest` | `a2_deviceClockYearsAheadAndBehind_bothReconstructedFromServerTimeMinusAge` | Cihaz saati yıllarca geri (2000) veya ileri (2100) olsa da sunucunun `ALIM_ZAMANI - age` kurduğunu kanıtlar |
| `PostgresPostGisIntegrationTest` | `flywayFreshInstall_andAllPostgresRepositoriesRoundTrip` | (Gerçek Docker PostGIS) Flyway V1+V2+V3 sıfırdan kurulum, tüm depolar, `audit_log` DB append-only trigger (`UPDATE`/`DELETE` reddi) ve `unresolved_sightings` |
| `PostgresPostGisIntegrationTest` | `flywayUpgradeFromV1ToV2_preservesExistingDataAndAddsV2Schema` | (Gerçek Docker PostGIS) Flyway V1->V2->V3 yükseltmede mevcut verinin korunduğunu kanıtlar |
| `PostgresPostGisIntegrationTest` | `postgisStClusterDbscan_matchesPureKotlinDbscanEquivalence` | (Gerçek Docker PostGIS) `ST_ClusterDBSCAN` ile saf Kotlin DBSCAN küme bölümlemesinin %100 aynı olduğunu kanıtlar |
| `PythonContractIntegrationTest` | `independentPythonContractVerifier_passesAll70GoldenVectorsOverLiveHttp` | Canlı Ktor/Netty sunucusuna karşı bağımsız Python HTTP sözleşme testinin 70/70 geçtiğini kanıtlar |

## E) Faz 3 B7 Senaryo Eşleştirme Tablosu (A2)

| Faz 3 B7 İstenen Senaryo | Karşılayan Test(ler) | Durum |
|--------------------------|----------------------|-------|
| 10.000'lik flood | `pipeline_10kFakeIdentityFloodRejectedWithoutCrash`, `a4_fakeBeaconOnlyFlood10000_neverRaisesTrustAndCreatesZeroIncidents` | GEÇTİ |
| Gzip bombası | `gzipUpload_idempotency3x_gzipBomb413_malformedJsonAndSqlInjection` (413) | GEÇTİ |
| Replay / Idempotency x3 | `gzipUpload_idempotency3x_gzipBomb413_malformedJsonAndSqlInjection`, `tombstoneWithHigherSeq_closesRecordAndIncidentMembership` | GEÇTİ |
| Kayıtsız cihaz (TLV `0x05` / yok) | `pipeline_unregisteredDeviceWithTlv05AcceptedAsLowTrust_andWithoutTlv05Rejected` | GEÇTİ |
| Bozuk JSON / Base64 | `gzipUpload_idempotency3x...`, `pipeline_coversAllValidationEdgeCasesAndBranches` | GEÇTİ |
| Çok büyük zarf | `gzipUpload_idempotency3x...` (413), `pipeline_coversAllValidationEdgeCasesAndBranches` (201 B) | GEÇTİ |
| SQL / kontrol karakterli alanlar | `gzipUpload_idempotency3x_gzipBomb413_malformedJsonAndSqlInjection` (`'; DROP TABLE...\u0000`) | GEÇTİ |
| Yanlış cihaz saati (yıllarca ileri/geri) | `a2_deviceClockYearsAheadAndBehind_bothReconstructedFromServerTimeMinusAge` (2000 & 2100) | GEÇTİ |
| RBAC (`viewer`/`operator`/`admin`) | `incidentsRbac_viewerForbiddenOnMutation_operatorSucceeds_andAuditLogRecorded` | GEÇTİ |
| Log'da koordinat yok | `a5_rejectedRecordReceivesNoAck_andServerLogsContainNoCoordinates` (Logback `ListAppender`) | GEÇTİ |
| Hız sınırı (cihaz, gözlemci, register) | `deviceRateLimit_...`, `pipeline_coversAllValidationEdgeCasesAndBranches`, `a3_registrationBurst1000Requests_...` | GEÇTİ |
