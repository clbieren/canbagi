# CanBağı — Otomatik Test Envanteri (`TEST_INVENTORY`)

> Bu dosya `python tools/test_inventory.py` tarafından JUnit XML çıktılarından otomatik üretilmiştir.

## `:protocol` Sayı Tutarsızlığı İncelemesi (Faz 9.2 Görev 5)
- `FINAL_REPORT_7.md` satır 53'te `:protocol:test` sayısı **27** olarak elle yazılmıştı; gerçek JUnit XML sayısı **37**'dir (`+10` fark).
- `git log --stat -- android/protocol` kanıtına göre `android/protocol` dizinine dokunan son commit **`a4a763a`** (Faz 4.2 Bölüm C: `CommandPacketCodecTest.kt` tek sorumluluklu testlere bölündü) olmuştur.
- Faz 8, Faz 9 ve Faz 9.1 boyunca `android/protocol` kaynak koduna ve testlerine **hiç dokunulmamıştır** (kapsam ihlali YOKTUR; `FINAL_REPORT_7` elle yazım kaynaklı eksik sayım yapmıştır).

## Modül Özeti
| Modül | Sınıf Sayısı | Toplam Test | Başarısız | Atlanan |
|---|---:|---:|---:|---:|
| `:protocol` | 8 | **37** | 0 | 0 |
| `:core` | 10 | **36** | 0 | 0 |
| `:server` | 9 | **41** | 0 | 0 |
| `:sim` | 3 | **12** | 0 | 0 |
| `:app` | 89 | **318** | 0 | 0 |
| **JVM/Robolectric Toplam** | 119 | **444** | 0 | 0 |
| `/panel` (Vitest) | 1 (`panel.test.tsx`) | **8** | 0 | 0 |
| **GENEL TOPLAM** | — | **452** | 0 | 0 |

## Modül: `:protocol` (37 test)
| Test Sınıfı | Test | Başarısız | Atlanan |
|---|---:|---:|---:|
| `CommandPacketCodecTest` | 9 | 0 | 0 |
| `EcdsaSignatureFormatStressTest` | 1 | 0 | 0 |
| `FullPacketCodecTest` | 5 | 0 | 0 |
| `GoldenVectorsTest` | 1 | 0 | 0 |
| `KisaIdAndSeqWrapTest` | 3 | 0 | 0 |
| `MiniBeaconCodecTest` | 10 | 0 | 0 |
| `ProtocolBranchValidationTest` | 5 | 0 | 0 |
| `SightingRecordCodecTest` | 3 | 0 | 0 |

## Modül: `:core` (36 test)
| Test Sınıfı | Test | Başarısız | Atlanan |
|---|---:|---:|---:|
| `CoreEdgeAndBranchTest` | 4 | 0 | 0 |
| `MessageStoreTest` | 3 | 0 | 0 |
| `OutboxPolicyTest` | 2 | 0 | 0 |
| `PowerStateMachineTest` | 3 | 0 | 0 |
| `SearchEngineTest` | 2 | 0 | 0 |
| `SightingAggregatorTest` | 1 | 0 | 0 |
| `SosLifecycleTest` | 3 | 0 | 0 |
| `MultiHopSyncChainTest` | 7 | 0 | 0 |
| `SyncEngineTest` | 9 | 0 | 0 |
| `AutoTriggerMachineTest` | 2 | 0 | 0 |

## Modül: `:server` (41 test)
| Test Sınıfı | Test | Başarısız | Atlanan |
|---|---:|---:|---:|
| `EndToEndDemoPipelineTest` | 1 | 0 | 0 |
| `Faz31HardeningTest` | 9 | 0 | 0 |
| `Faz4ServerB0Test` | 14 | 0 | 0 |
| `PythonContractIntegrationTest` | 1 | 0 | 0 |
| `RealSosUploadEndToEndTest` | 2 | 0 | 0 |
| `RelayEndToEndServerTest` | 1 | 0 | 0 |
| `ServerHttpApiTest` | 4 | 0 | 0 |
| `TriageNoteDtoBridgeTest` | 1 | 0 | 0 |
| `TrustAndValidationUnitTest` | 8 | 0 | 0 |

## Modül: `:sim` (12 test)
| Test Sınıfı | Test | Başarısız | Atlanan |
|---|---:|---:|---:|
| `MultiHopSimTest` | 2 | 0 | 0 |
| `SimulatorTest` | 2 | 0 | 0 |
| `SimV2Test` | 8 | 0 | 0 |

## Modül: `:app` (318 test)
| Test Sınıfı | Test | Başarısız | Atlanan |
|---|---:|---:|---:|
| `AdvertiseExperimentRunnerTest` | 2 | 0 | 0 |
| `AdvertiseFailureCodesTest` | 1 | 0 | 0 |
| `AdvertiseModePolicyTest` | 3 | 0 | 0 |
| `AdvertiserStrategyTest` | 2 | 0 | 0 |
| `BatteryAndPowerIntegrationTest` | 2 | 0 | 0 |
| `BatteryManifestAndUploadReportTest` | 2 | 0 | 0 |
| `BluetoothStateRecoveryTest` | 4 | 0 | 0 |
| `BroadcastLivenessAndRestartTest` | 5 | 0 | 0 |
| `CallDeduplicationAndFollowRenewalTest` | 3 | 0 | 0 |
| `CaptureGattIsolationTest` | 1 | 0 | 0 |
| `CarrierBeaconControllerTest` | 2 | 0 | 0 |
| `DeepSleepClockResilienceTest` | 2 | 0 | 0 |
| `DeviceHealthAndOtaTest` | 5 | 0 | 0 |
| `EmergencyFeaturesAuditTest` | 5 | 0 | 0 |
| `ErrorPathsAndMessagesTest` | 3 | 0 | 0 |
| `FakeBleAirwayRelayTest` | 2 | 0 | 0 |
| `Faz144ReviewHardeningTest` | 9 | 0 | 0 |
| `Faz145FullAuditFixesTest` | 10 | 0 | 0 |
| `FieldSessionDeneme1FixesTest` | 3 | 0 | 0 |
| `FollowSignalBandAndDetailsTest` | 2 | 0 | 0 |
| `FollowSignalResilienceTest` | 5 | 0 | 0 |
| `ForegroundScanCoordinatorTest` | 4 | 0 | 0 |
| `GattDisciplineTest` | 2 | 0 | 0 |
| `KeystoreAndStoreFallbacksTest` | 2 | 0 | 0 |
| `MiniBeaconAndGattPolicyTest` | 2 | 0 | 0 |
| `MultiHopRelayFlagAndTelemetryTest` | 4 | 0 | 0 |
| `MutationResidueGuardTest` | 3 | 0 | 0 |
| `NearbyCallsRepositoryTest` | 2 | 0 | 0 |
| `NetworkStateTrackerTest` | 2 | 0 | 0 |
| `OnboardingFlowAndErrorPriorityTest` | 1 | 0 | 0 |
| `Phase2DomainControllerTest` | 3 | 0 | 0 |
| `PowerRuntimeControllerTest` | 2 | 0 | 0 |
| `PreSession4ScannerFilterTest` | 1 | 0 | 0 |
| `RawRadioMetricsTest` | 2 | 0 | 0 |
| `RealPathScenariosTest` | 6 | 0 | 0 |
| `RelayGattServerTest` | 2 | 0 | 0 |
| `RelaySessionReportTest` | 1 | 0 | 0 |
| `RelayStoreMergeAndOutboxTest` | 2 | 0 | 0 |
| `RelayTransportChunkerTest` | 3 | 0 | 0 |
| `ScanAndGattResilienceTest` | 5 | 0 | 0 |
| `ScanBluetoothSingleSourceTest` | 1 | 0 | 0 |
| `ScanExperimentRunnerTest` | 4 | 0 | 0 |
| `ScanOrchestratorTest` | 2 | 0 | 0 |
| `ScanProfileHysteresisTest` | 1 | 0 | 0 |
| `ServerAndBatteryPolicyTest` | 4 | 0 | 0 |
| `Session4GlitchFixesTest` | 4 | 0 | 0 |
| `Session6RootCauseFixesTest` | 6 | 0 | 0 |
| `SessionPersistenceAndDiagnosticsTest` | 3 | 0 | 0 |
| `SessionRecorderTest` | 5 | 0 | 0 |
| `SessionReportAuditFixesTest` | 8 | 0 | 0 |
| `SingleAdvModeTimerTest` | 1 | 0 | 0 |
| `SosActiveScanPolicyTest` | 1 | 0 | 0 |
| `SosLocationAuditTest` | 4 | 0 | 0 |
| `SosMessageReuseTest` | 1 | 0 | 0 |
| `StaleLocationRadiusTest` | 5 | 0 | 0 |
| `TimeAwareFollowEstimatorTest` | 4 | 0 | 0 |
| `TxPowerOverrideTest` | 4 | 0 | 0 |
| `UploadAndOfflineReconnectTest` | 3 | 0 | 0 |
| `UploadSelfDiagnosticsTest` | 1 | 0 | 0 |
| `UploadTriggerTest` | 4 | 0 | 0 |
| `AndroidLocationSourceTest` | 7 | 0 | 0 |
| `HttpUploadApiTest` | 3 | 0 | 0 |
| `Phase8WiringAndMutationTest` | 6 | 0 | 0 |
| `ProtectionModeServicePermissionGuardTest` | 2 | 0 | 0 |
| `SosScreenPowerAuditTest` | 4 | 0 | 0 |
| `CanBagiSdkTest` | 1 | 0 | 0 |
| `BatteryBenchmarkRecorderTest` | 2 | 0 | 0 |
| `BleCapabilityFormatterTest` | 3 | 0 | 0 |
| `ExtendedBleHelperTest` | 1 | 0 | 0 |
| `FgsUptimeCalculatorTest` | 1 | 0 | 0 |
| `GattBenchmarkCoordinatorTest` | 4 | 0 | 0 |
| `GattStatsTrackerTest` | 2 | 0 | 0 |
| `PendingScanLogFormatterTest` | 1 | 0 | 0 |
| `PermissionMatrixTest` | 5 | 0 | 0 |
| `ScanRecordParserTest` | 3 | 0 | 0 |
| `AccessibilityAndResilienceComposeTest` | 4 | 0 | 0 |
| `AndroidScreenshotsTest` | 29 | 0 | 0 |
| `CompactScreenScreenshotsTest` | 4 | 0 | 0 |
| `EmergencyFeaturesComposeTest` | 3 | 0 | 0 |
| `InsetsAndFollowContrastTest` | 5 | 0 | 0 |
| `LocationPermissionFlowUiTest` | 2 | 0 | 0 |
| `NearbyAndFollowUiTest` | 9 | 0 | 0 |
| `OnboardingAndConsentComposeTest` | 3 | 0 | 0 |
| `PinnedActionBarLayoutTest` | 7 | 0 | 0 |
| `RelayNearbyUiTest` | 2 | 0 | 0 |
| `DesignSystemContrastTest` | 3 | 0 | 0 |
| `VictimScreenPanicUiTest` | 8 | 0 | 0 |
| `VictimSosComposeUiTest` | 2 | 0 | 0 |
| `WizardEmergencySkipComposeTest` | 4 | 0 | 0 |
