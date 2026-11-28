package com.canbagi.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.canbagi.app.BuildConfig
import com.canbagi.app.R
import com.canbagi.app.domain.SessionSummary
import com.canbagi.app.domain.VictimSosUiState
import com.canbagi.core.SosState
import com.canbagi.core.StoredMessageRecord

/**
 * Faz 9.1 Görev 7 — Açık ve koyu temada WCAG AA (≥4.5:1) kontrast garantili renk paleti.
 */
object CanBagiPalette {
    val sosButtonBg = Color(0xFFB71C1C)
    val sosButtonFg = Color.White

    fun statusCardBg(dark: Boolean, active: Boolean): Color = when {
        dark && active -> Color(0xFF1B3B1F)
        dark && !active -> Color(0xFF262626)
        !dark && active -> Color(0xFFE8F5E9)
        else -> Color(0xFFEEEEEE)
    }

    fun statusCardTitle(dark: Boolean, active: Boolean): Color = when {
        dark && active -> Color(0xFFC8E6C9)
        dark && !active -> Color(0xFFF5F5F5)
        !dark && active -> Color(0xFF1B5E20)
        else -> Color(0xFF212121)
    }

    fun statusCardBody(dark: Boolean): Color = if (dark) Color(0xFFEEEEEE) else Color(0xFF111111)

    fun locationAlertText(dark: Boolean, isWarning: Boolean): Color = when {
        dark && isWarning -> Color(0xFFFFB4AB)
        dark && !isWarning -> Color(0xFFA5D6A7)
        !dark && isWarning -> Color(0xFFB71C1C)
        else -> Color(0xFF1B5E20)
    }

    fun tipCardBg(dark: Boolean): Color = if (dark) Color(0xFF102A43) else Color(0xFFE3F2FD)
    fun tipCardFg(dark: Boolean): Color = if (dark) Color(0xFFBBDEFB) else Color(0xFF0D47A1)

    fun call112Text(dark: Boolean): Color = if (dark) Color(0xFFFF8A80) else Color(0xFFB71C1C)

    fun warningCardBg(dark: Boolean): Color = if (dark) Color(0xFF3E2723) else Color(0xFFFFF3E0)
    fun warningCardFg(dark: Boolean): Color = if (dark) Color(0xFFFFE0B2) else Color(0xFF4E2600)
}

@Composable
fun sosStateLabel(state: SosState): String = when (state) {
    SosState.IDLE -> stringResource(R.string.sos_state_idle)
    SosState.ACTIVE -> stringResource(R.string.sos_state_active)
    SosState.PENDING_SEND -> stringResource(R.string.sos_state_pending_send)
    SosState.CANCELLED -> stringResource(R.string.sos_state_cancelled)
    SosState.CLOSED -> stringResource(R.string.sos_state_closed)
}

/**
 * Faz 9.2 Görev 3(c) — Her zaman görünür konum durum satırı (simge + Türkçe metin).
 */
fun formatLocationStatusLine(state: VictimSosUiState): String {
    if (state.isLocationFetching && !state.hasLocation) return "… Konum alınıyor…"
    if (state.locationStatusNote.isNotBlank()) {
        val icon = when {
            state.isMockLocation || state.isLocationStale -> "⚠"
            !state.hasLocation -> "!"
            else -> "✓"
        }
        return "$icon ${state.locationStatusNote}"
    }
    if (!state.hasLocation) {
        return "! Konum alınamadı, çağrı konumsuz yayınlanıyor"
    }
    val mins = (state.locationAgeSeconds ?: 0) / 60
    val acc = state.locationAccuracyMeters
    return when {
        state.isLocationStale -> "⚠ Konum eski ($mins dk önce)"
        acc != null && mins > 0 -> "✓ Konum: alındı, yaklaşık $acc m, $mins dk önce"
        acc != null -> "✓ Konum: alındı, yaklaşık $acc m"
        else -> "✓ Konum: alındı"
    }
}

private enum class PendingStopAction { CANCEL, SAFE }

/**
 * Faz 2 B4 / Faz 9.1 G7 / Faz 9.2 G3 — Afetzede Ekranı (ham enum yok, jargonsuz Türkçe,
 * tek onay penceresi, açık + koyu tema WCAG AA kontrast, %200 yazı boyutu, TalkBack).
 */
@Composable
fun VictimSosSection(
    state: VictimSosUiState,
    onSelectPeople: (Int) -> Unit,
    onTriggerSos: () -> Unit,
    onCall112: () -> Unit,
    onCancelSos: () -> Unit = {},
    onMarkSafe: () -> Unit,
    nowMonotonicMs: Long = state.lastBroadcastMonotonicMs ?: state.sosStartedMonotonicMs ?: 0L,
    initialPendingStopDialog: Boolean = false
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var pendingStop by remember {
        mutableStateOf<PendingStopAction?>(if (initialPendingStopDialog) PendingStopAction.CANCEL else null)
    }

    if (pendingStop != null) {
        AlertDialog(
            onDismissRequest = { pendingStop = null },
            title = {
                Text(
                    text = stringResource(R.string.confirm_stop_title),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(text = stringResource(R.string.confirm_stop_body))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val act = pendingStop
                        pendingStop = null
                        if (act == PendingStopAction.CANCEL) onCancelSos() else onMarkSafe()
                    },
                    modifier = Modifier.semantics { contentDescription = "Yardım çağrısını durdurmayı onayla" }
                ) { Text(stringResource(R.string.btn_confirm_stop)) }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { pendingStop = null },
                    modifier = Modifier.semantics { contentDescription = "Durdurmaktan vazgeç" }
                ) { Text(stringResource(R.string.btn_dismiss_stop)) }
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Ana durum kartı (ham enum YOK, teknik jargon YOK)
        Card(
            colors = CardDefaults.cardColors(
                containerColor = CanBagiPalette.statusCardBg(isDark, state.protectionModeActive)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "SOS ve koruma modu durum özeti" }
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (state.protectionModeActive) {
                            stringResource(R.string.badge_protection_active)
                        } else {
                            stringResource(R.string.badge_protection_inactive)
                        },
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = CanBagiPalette.statusCardTitle(isDark, state.protectionModeActive),
                        modifier = Modifier.weight(1f)
                    )
                    if (BuildConfig.DEBUG) {
                        Text(
                            text = stringResource(R.string.badge_test_mode_small),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = CanBagiPalette.warningCardFg(isDark)
                        )
                    }
                }
                if (state.protectionModeActive) {
                    Text(
                        text = stringResource(R.string.badge_protection_active_sub),
                        fontSize = 14.sp,
                        color = CanBagiPalette.statusCardBody(isDark)
                    )
                }
                Text(
                    text = sosStateLabel(state.sosState),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = CanBagiPalette.statusCardBody(isDark)
                )
                // Konum durum satırı HER ZAMAN görünür (renk + metin + simge)
                Text(
                    text = formatLocationStatusLine(state),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = CanBagiPalette.locationAlertText(
                        isDark,
                        isWarning = !state.hasLocation || state.isLocationStale || state.isMockLocation
                    ),
                    modifier = Modifier.semantics { contentDescription = "Konum durumu" }
                )
                // Ek satırlar: Çağrı başlayalı, Son yayın, Pil
                if (state.protectionModeActive && state.sosStartedMonotonicMs != null) {
                    val elapsedMin = ((nowMonotonicMs - state.sosStartedMonotonicMs).coerceAtLeast(0L) / 60_000L).toInt()
                    val lastBroadcastSec = state.lastBroadcastMonotonicMs?.let {
                        ((nowMonotonicMs - it).coerceAtLeast(0L) / 1_000L).toInt()
                    } ?: 0
                    Text(
                        text = "${stringResource(R.string.label_sos_elapsed, elapsedMin)} · ${stringResource(R.string.label_last_broadcast, lastBroadcastSec)}",
                        fontSize = 14.sp,
                        color = CanBagiPalette.statusCardBody(isDark)
                    )
                }
                Text(
                    text = stringResource(R.string.label_battery_level, state.batteryPercent),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = CanBagiPalette.statusCardBody(isDark)
                )
            }
        }

        // Kişi sayısı hızlı seçici
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "${stringResource(R.string.label_people_count)}: ${state.peopleCount}",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(1, 2, 3, 5).forEach { count ->
                        val selected = state.peopleCount == count
                        Button(
                            onClick = { onSelectPeople(count) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (selected) Color(0xFFB71C1C) else Color(0xFF616161)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .semantics { contentDescription = "$count kişi seç" }
                        ) {
                            Text(text = "$count", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Tek büyük SOS butonu
        Button(
            onClick = onTriggerSos,
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB71C1C), contentColor = Color.White),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 68.dp)
                .semantics { contentDescription = "Enkazdayım yardım çağrısı oluştur" }
        ) {
            Text(
                text = stringResource(R.string.btn_create_sos),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        }

        if (state.sosState == SosState.ACTIVE || state.sosState == SosState.PENDING_SEND) {
            // Yanlışlıkla dokunmaya karşı SOS düğmesinden görsel ayrım
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { pendingStop = PendingStopAction.CANCEL },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .semantics { contentDescription = "SOS çağrısını iptal et" }
                ) {
                    Text(text = stringResource(R.string.btn_cancel_sos), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = { pendingStop = PendingStopAction.SAFE },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .semantics { contentDescription = "Güvendeyim yayını kapat" }
                ) {
                    Text(text = stringResource(R.string.btn_mark_safe), fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // 112'yi Ara (yalnızca ACTION_DIAL, BLE yayınından bağımsız)
        OutlinedButton(
            onClick = onCall112,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics { contentDescription = "112 acil arama ekranını aç" }
        ) {
            Text(
                text = stringResource(R.string.btn_call_112),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = CanBagiPalette.call112Text(isDark)
            )
        }

        // Güç tasarrufu önerisi
        Card(
            colors = CardDefaults.cardColors(containerColor = CanBagiPalette.tipCardBg(isDark)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.power_saving_tip),
                modifier = Modifier.padding(12.dp),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = CanBagiPalette.tipCardFg(isDark)
            )
        }
    }
}

/**
 * Faz 2 B4 — Gönüllü Ekranı (yakındaki çağrılar + iki kademeli durum rozeti + güvenlik uyarısı).
 */
@Composable
fun VolunteerNearbySection(
    records: List<StoredMessageRecord>
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.volunteer_warning),
                modifier = Modifier.padding(12.dp),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF4E2600)
            )
        }

        Text(
            text = stringResource(R.string.volunteer_nearby_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        if (records.isEmpty()) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.volunteer_empty),
                    modifier = Modifier.padding(12.dp),
                    fontSize = 15.sp
                )
            }
        } else {
            for (rec in records) {
                val badge = if (rec.uploadedToServer) {
                    stringResource(R.string.badge_uploaded_server)
                } else {
                    stringResource(R.string.badge_stored_offline)
                }
                val badgeColor = if (rec.uploadedToServer) Color(0xFF1B5E20) else Color(0xFFE65100)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Çağrı #${rec.kisaIdHex.take(6)} · Güncelleme ${rec.seq} · ${rec.sightingCount} gözlem",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = badge,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor
                        )
                    }
                }
            }
        }
    }
}

/**
 * Faz 9 C3 / 9.1 G3 — Seans Raporu ekran bileşeni (MainActivity ve ekran görüntüsü testi ortak kullanır).
 */
@Composable
fun SessionReportSection(
    deviceSummaryLine: String,
    sessionSummary: SessionSummary,
    onRefreshSummary: () -> Unit,
    onShareReport: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Seans Raporu (Tanılama — Koordinatsız)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = deviceSummaryLine,
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = sessionSummary.formatText(),
                style = MaterialTheme.typography.bodySmall
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onRefreshSummary,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { contentDescription = "Seans özetini yenile" }
                ) { Text("Özeti Yenile") }
                Button(
                    onClick = onShareReport,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { contentDescription = "Seans raporunu metin dosyası olarak paylaş" }
                ) { Text("Raporu Paylaş (.txt)") }
            }
        }
    }
}
