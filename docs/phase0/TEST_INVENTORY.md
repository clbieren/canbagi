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
