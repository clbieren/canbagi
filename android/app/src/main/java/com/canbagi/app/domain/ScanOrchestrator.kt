package com.canbagi.app.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

enum class ScanTrigger {
    APP_LAUNCH,
    ON_RESUME,
    CONSENT_GRANTED,
    PERMISSION_GRANTED,
    BLUETOOTH_ON,
    LOCATION_ON
}

enum class ScanBlockReason(val codePrefix: String, val shortTr: String) {
    NONE("NONE", ""),
    NO_CONSENT("RIZA_YOK", "İzin verilmedi"),
    MISSING_PERMISSION("EKSIK_IZIN", "İzin gerekli"),
    BLUETOOTH_OFF("BT_KAPALI", "Bluetooth kapalı"),
    LOCATION_OFF("KONUM_SERVISI_KAPALI", "Konum kapalı"),
    GUARD_WAITING("GUARD_BEKLEMESI", "Kısa süre bekletiliyor"),
    OTHER("DIGER", "Tarama başlatılamadı")
}

data class ScanPrerequisites(
    val consentAccepted: Boolean,
    val missingPermissions: List<String>,
    val bluetoothEnabled: Boolean,
    val locationEnabled: Boolean,
    val locationRequiredForBle: Boolean = true
)

/**
 * Faz 12.1 G1 — Tarama/yayın kararlarında Bluetooth durumunu YALNIZCA canlı adaptörden çözer;
 * önbelleğe alınmış `capabilities.bluetoothEnabled` kararda KULLANILMAZ (yalnızca raporlamada kullanılır).
 */
object ScanPrerequisitesResolver {
    fun resolve(
        consentAccepted: Boolean,
        missingPermissions: List<String>,
        liveBluetoothEnabled: Boolean,
        locationEnabled: Boolean,
        locationRequiredForBle: Boolean = true,
        @Suppress("UNUSED_PARAMETER") cachedCapabilitiesBtForReportOnly: Boolean = true
    ): ScanPrerequisites = ScanPrerequisites(
        consentAccepted = consentAccepted,
        missingPermissions = missingPermissions,
        bluetoothEnabled = liveBluetoothEnabled,
        locationEnabled = locationEnabled,
        locationRequiredForBle = locationRequiredForBle
    )
}

/**
 * Faz 12.1 G8(b) + Faz 13 G4(c) — İlk açılış akışı adımlarını (rıza -> izin -> BT -> ilk tarama)
 * tekil, kalıcı ve damgalı kaydeder (süreç yeniden başlayınca tekrar basmaz).
 */
class OnboardingFlowTracker(
    private val clock: Clock,
    private val sessionRecorder: SessionRecorder? = null,
    private val persistenceFile: File? = null
) {
    private val recordedSteps = LinkedHashSet<String>()

    init {
        loadFromDisk()
    }

    @Synchronized
    fun markConsentAccepted() {
        recordStep("CONSENT_ACCEPTED")
    }

    @Synchronized
    fun markPermissionsGranted() {
        recordStep("PERMISSIONS_GRANTED")
    }

    @Synchronized
    fun markBluetoothEnabled() {
        recordStep("BLUETOOTH_ENABLED")
    }

    @Synchronized
    fun markFirstScanStarted() {
        recordStep("FIRST_SCAN_STARTED")
    }

    @Synchronized
    fun reset() {
        recordedSteps.clear()
        runCatching {
            if (persistenceFile?.exists() == true) persistenceFile.delete()
        }
    }

    private fun recordStep(step: String) {
        if (!recordedSteps.add(step)) return
        saveToDisk()
        sessionRecorder?.record(
            clock.monotonicMs(),
            SessionEventType.PREREQ_CHANGE,
            "step" to step
        )
    }

    private fun loadFromDisk() {
        val f = persistenceFile ?: return
        if (!f.exists() || f.length() == 0L) return
        runCatching {
            f.readLines(Charsets.UTF_8)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { recordedSteps.add(it) }
        }
    }

    private fun saveToDisk() {
        val f = persistenceFile ?: return
        runCatching {
            f.parentFile?.mkdirs()
            f.writeText(recordedSteps.joinToString("\n"), Charsets.UTF_8)
        }
    }
}

data class ApiPermissionReportRow(
    val permission: String,
    val applicable: Boolean,
    val granted: Boolean
) {
    fun formatLine(): String = "$permission: applicable=$applicable, granted=$granted"
}

object PermissionSnapshotBuilder {
    fun forApi(apiLevel: Int, grantedPermissions: Set<String>): List<ApiPermissionReportRow> {
        val scanConnectAdvApplicable = apiLevel >= 31
        val notifApplicable = apiLevel >= 33
        val defs = listOf(
            "BLUETOOTH_SCAN" to ("android.permission.BLUETOOTH_SCAN" to scanConnectAdvApplicable),
            "BLUETOOTH_ADVERTISE" to ("android.permission.BLUETOOTH_ADVERTISE" to scanConnectAdvApplicable),
            "BLUETOOTH_CONNECT" to ("android.permission.BLUETOOTH_CONNECT" to scanConnectAdvApplicable),
            "ACCESS_FINE_LOCATION" to ("android.permission.ACCESS_FINE_LOCATION" to true),
            "POST_NOTIFICATIONS" to ("android.permission.POST_NOTIFICATIONS" to notifApplicable)
        )
        return defs.map { (shortName, pair) ->
            val (fullName, applicable) = pair
            ApiPermissionReportRow(
                permission = shortName,
                applicable = applicable,
                granted = if (applicable) grantedPermissions.contains(fullName) else true
            )
        }
    }

    fun formatForReport(apiLevel: Int, grantedPermissions: Set<String>): String =
        forApi(apiLevel, grantedPermissions).joinToString(" | ") { row ->
            val st = if (!row.applicable) "NA" else if (row.granted) "VAR" else "YOK"
            "${row.permission}=$st"
        }
}

data class ScanListeningUiState(
    val isGreenListening: Boolean = false,
    val blockReason: ScanBlockReason = ScanBlockReason.NONE,
    val shortReasonTr: String = ""
)

/**
 * Faz 12 G4 — Taramayı tüm önkoşullar + yaşam döngüsü olaylarında tek karar noktasından başlatır;
 * başarısızlık sebeplerini loglar ve Çevremde yeşil "Dinleniyor" göstergesini 15 sn canlılıkla doğrular.
 */
class ScanOrchestrator(
    private val scanCoordinator: ForegroundScanCoordinator,
    private val clock: Clock,
    private val sessionRecorder: SessionRecorder? = null,
    val greenFreshnessWindowMs: Long = 15_000L,
    private val onboardingFlowTracker: OnboardingFlowTracker? = null
) {
    @Volatile
    var isExperimentRunning: Boolean = false

    @Volatile
    private var lastRawActivityOrStartConfirmMs: Long? = null

    @Volatile
    private var firstScanRecorded: Boolean = false
    @Volatile
    private var lastBlockedReasonCode: String? = null
    private val _listeningUi = MutableStateFlow(ScanListeningUiState())
    val listeningUi: StateFlow<ScanListeningUiState> = _listeningUi.asStateFlow()

    fun onRawScanActivity(nowMs: Long = clock.monotonicMs()) {
        lastRawActivityOrStartConfirmMs = nowMs
    }

    fun evaluateAndEnsureScanning(
        trigger: ScanTrigger,
        prereqs: ScanPrerequisites
    ): ScanListeningUiState {
        if (isExperimentRunning) return _listeningUi.value
        val nowMs = clock.monotonicMs()
        if (!prereqs.consentAccepted) {
            scanCoordinator.setConsentAccepted(false)
            return recordBlocked(ScanBlockReason.NO_CONSENT, ScanBlockReason.NO_CONSENT.codePrefix, ScanBlockReason.NO_CONSENT.shortTr, trigger, prereqs, nowMs)
        }
        if (prereqs.missingPermissions.isNotEmpty()) {
            val missingCode = "${ScanBlockReason.MISSING_PERMISSION.codePrefix}:${prereqs.missingPermissions.joinToString(",")}"
            return recordBlocked(ScanBlockReason.MISSING_PERMISSION, missingCode, ScanBlockReason.MISSING_PERMISSION.shortTr, trigger, prereqs, nowMs)
        }
        if (!prereqs.bluetoothEnabled) {
            return recordBlocked(ScanBlockReason.BLUETOOTH_OFF, ScanBlockReason.BLUETOOTH_OFF.codePrefix, ScanBlockReason.BLUETOOTH_OFF.shortTr, trigger, prereqs, nowMs)
        }
        if (prereqs.locationRequiredForBle && !prereqs.locationEnabled) {
            return recordBlocked(ScanBlockReason.LOCATION_OFF, ScanBlockReason.LOCATION_OFF.codePrefix, ScanBlockReason.LOCATION_OFF.shortTr, trigger, prereqs, nowMs)
        }

        val wasActive = scanCoordinator.isScanActive()
        scanCoordinator.onAppForegroundChanged(true)
        val startedOrKept = scanCoordinator.setConsentAndEnsureReturn(true)
        val uiSt = scanCoordinator.uiStatus.value
        return when {
            uiSt.isRateLimited && !scanCoordinator.isScanActive() -> {
                recordBlocked(ScanBlockReason.GUARD_WAITING, ScanBlockReason.GUARD_WAITING.codePrefix, ScanBlockReason.GUARD_WAITING.shortTr, trigger, prereqs, nowMs)
            }
            startedOrKept || scanCoordinator.isScanActive() -> {
                lastBlockedReasonCode = null
                if (onboardingFlowTracker != null) {
                    onboardingFlowTracker.markFirstScanStarted()
                } else if (!firstScanRecorded) {
                    firstScanRecorded = true
                    sessionRecorder?.record(
                        nowMs,
                        SessionEventType.PREREQ_CHANGE,
                        "step" to "FIRST_SCAN_STARTED"
                    )
                }
                if (!wasActive || lastRawActivityOrStartConfirmMs == null) {
                    lastRawActivityOrStartConfirmMs = nowMs
                }
                currentListeningState(prereqs, nowMs)
            }
            else -> {
                recordBlocked(ScanBlockReason.OTHER, ScanBlockReason.OTHER.codePrefix, ScanBlockReason.OTHER.shortTr, trigger, prereqs, nowMs)
            }
        }
    }

    fun currentListeningState(
        prereqs: ScanPrerequisites,
        nowMs: Long = clock.monotonicMs()
    ): ScanListeningUiState {
        val next = when {
            !prereqs.consentAccepted -> ScanListeningUiState(false, ScanBlockReason.NO_CONSENT, ScanBlockReason.NO_CONSENT.shortTr)
            prereqs.missingPermissions.isNotEmpty() -> ScanListeningUiState(false, ScanBlockReason.MISSING_PERMISSION, ScanBlockReason.MISSING_PERMISSION.shortTr)
            !prereqs.bluetoothEnabled -> ScanListeningUiState(false, ScanBlockReason.BLUETOOTH_OFF, ScanBlockReason.BLUETOOTH_OFF.shortTr)
            prereqs.locationRequiredForBle && !prereqs.locationEnabled -> ScanListeningUiState(false, ScanBlockReason.LOCATION_OFF, ScanBlockReason.LOCATION_OFF.shortTr)
            scanCoordinator.uiStatus.value.isRateLimited && !scanCoordinator.isScanActive() ->
                ScanListeningUiState(false, ScanBlockReason.GUARD_WAITING, ScanBlockReason.GUARD_WAITING.shortTr)
            !scanCoordinator.isScanActive() ->
                ScanListeningUiState(false, ScanBlockReason.OTHER, ScanBlockReason.OTHER.shortTr)
            else -> {
                val lastConfirm = lastRawActivityOrStartConfirmMs
                val fresh = lastConfirm != null && (nowMs - lastConfirm) <= greenFreshnessWindowMs
                if (fresh) {
                    ScanListeningUiState(isGreenListening = true, blockReason = ScanBlockReason.NONE, shortReasonTr = "")
                } else {
                    ScanListeningUiState(isGreenListening = false, blockReason = ScanBlockReason.OTHER, shortReasonTr = "Henüz sonuç yok")
                }
            }
        }
        _listeningUi.value = next
        return next
    }

    private fun recordBlocked(
        reason: ScanBlockReason,
        reasonCode: String,
        shortTr: String,
        trigger: ScanTrigger,
        prereqs: ScanPrerequisites,
        nowMs: Long
    ): ScanListeningUiState {
        if (lastBlockedReasonCode != reasonCode) {
            lastBlockedReasonCode = reasonCode
            sessionRecorder?.record(
                nowMs,
                SessionEventType.SCAN_START_BLOCKED,
                "reason" to reasonCode,
                "trigger" to trigger.name,
                "bt" to prereqs.bluetoothEnabled,
                "loc" to prereqs.locationEnabled,
                "missing_perms" to prereqs.missingPermissions.size,
                "consent" to prereqs.consentAccepted
            )
        }
        val st = ScanListeningUiState(
            isGreenListening = false,
            blockReason = reason,
            shortReasonTr = shortTr
        )
        _listeningUi.value = st
        return st
    }
}
