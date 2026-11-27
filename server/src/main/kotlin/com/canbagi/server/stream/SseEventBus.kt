package com.canbagi.server.stream

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@Serializable
data class IncidentStreamEvent(
    @SerialName("event_type") val eventType: String, // incident_created | incident_updated | incident_closed
    @SerialName("incident_id") val incidentId: String,
    val status: String,
    @SerialName("timestamp_epoch_sec") val timestampEpochSec: Long,
    @SerialName("approx_lat") val approxLat: Double? = null,
    @SerialName("approx_lon") val approxLon: Double? = null
) {
    /**
     * Faz 4.1 A1: viewer rolü SSE akışında koordinat ALMAZ; yalnızca operator/admin alır.
     */
    fun redactForRole(role: com.canbagi.server.model.OperatorRole): IncidentStreamEvent =
        if (role == com.canbagi.server.model.OperatorRole.VIEWER) {
            copy(approxLat = null, approxLon = null)
        } else {
            this
        }
}

/**
 * Faz 4 B0 — SSE olay akışı (GET /v1/stream).
 * Son olayları bellekte tutarak kopma sonrası ?since= ile kaçırılan değişiklikleri iletir.
 */
class SseEventBus(private val maxHistory: Int = 500) {
    private val history = CopyOnWriteArrayList<IncidentStreamEvent>()
    private val _flow = MutableSharedFlow<IncidentStreamEvent>(extraBufferCapacity = 256)
    val flow: SharedFlow<IncidentStreamEvent> = _flow.asSharedFlow()
    private val activeClients = AtomicInteger(0)

    fun publish(event: IncidentStreamEvent) {
        history.add(event)
        while (history.size > maxHistory) {
            history.removeAt(0)
        }
        _flow.tryEmit(event)
    }

    fun eventsSince(sinceEpochSec: Long): List<IncidentStreamEvent> =
        history.filter { it.timestampEpochSec >= sinceEpochSec }

    fun onClientConnected(): Int = activeClients.incrementAndGet()
    fun onClientDisconnected(): Int = activeClients.decrementAndGet().coerceAtLeast(0)
    fun activeClientCount(): Int = activeClients.get()
}
