package com.canbagi.server.clustering

import com.canbagi.protocol.FullPacketCodec
import com.canbagi.protocol.SeqWrapHelper
import com.canbagi.server.config.ClusteringConfig
import com.canbagi.server.model.IncidentDetailResponse
import com.canbagi.server.model.IncidentMemberSummaryDto
import com.canbagi.server.model.IncidentSummaryDto
import com.canbagi.server.model.StoredSighting
import com.canbagi.server.model.StoredSosMessage
import com.canbagi.server.model.TriageNoteParser
import com.canbagi.server.model.UnresolvedSighting
import com.canbagi.server.model.UnverifiedSignalCandidateDto
import com.canbagi.server.storage.IncidentStatusRepository
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class GeoClusterPoint(
    val id: String,
    val latitude: Double,
    val longitude: Double
)

/**
 * Kümeleme arayüzü: hem saf Kotlin DBSCAN hem PostGIS ST_ClusterDBSCAN aynı sözleşmeyi uygular.
 * Dönen eşleme: point.id -> küme kimliği (gürültü noktası için null).
 */
interface PointClusterer {
    fun cluster(points: List<GeoClusterPoint>, epsMeters: Double, minPoints: Int): Map<String, Int?>
}

object GeoDistance {
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_METERS * c
    }
}

/**
 * Faz 3 B5 — Saf Kotlin DBSCAN kümeleyici (Haversine metre mesafesi).
 * PostGIS ST_ClusterDBSCAN ile birebir aynı küme bölümlemesini üretmek üzere tasarlanmıştır.
 */
class PureKotlinDbscanClusterer : PointClusterer {
    override fun cluster(points: List<GeoClusterPoint>, epsMeters: Double, minPoints: Int): Map<String, Int?> {
        val sorted = points.sortedBy { it.id }
        val visited = HashSet<String>()
        val labels = HashMap<String, Int?>()
        var nextClusterId = 0

        fun regionQuery(p: GeoClusterPoint): List<GeoClusterPoint> =
            sorted.filter { q -> GeoDistance.haversineMeters(p.latitude, p.longitude, q.latitude, q.longitude) <= epsMeters }

        for (p in sorted) {
            if (!visited.add(p.id)) continue
            val neighbors = regionQuery(p)
            if (neighbors.size < minPoints) {
                labels[p.id] = null
                continue
            }
            val cid = nextClusterId++
            labels[p.id] = cid
            val queue = ArrayDeque(neighbors)
            while (queue.isNotEmpty()) {
                val q = queue.removeFirst()
                if (visited.add(q.id)) {
                    val qNeighbors = regionQuery(q)
                    if (qNeighbors.size >= minPoints) {
                        for (n in qNeighbors) {
                            if (n.id !in visited) queue.addLast(n)
                        }
                    }
                }
                if (labels[q.id] == null) {
                    labels[q.id] = cid
                }
            }
        }
        return labels
    }
}

/**
 * Olay kümeleme ve olay kartı üretici (B5).
 * - Aynı cihazdan farklı seq = güncelleme (yeni üye değil)
 * - Farklı cihazlar = ayrı üyeler
 * - İmzalı daha yüksek seq'li tombstone kaydı kapatır ve olay üyeliğini günceller
 * - Cihaz sayısı ve kişi sayısı KESİNLİKLE ayrı tutulur
 * - OSM bina ayak izi KULLANILMAZ
 */
class IncidentAggregator(
    private val clusterer: PointClusterer = PureKotlinDbscanClusterer(),
    private val config: ClusteringConfig = ClusteringConfig()
) {
    fun buildIncidents(
        messages: List<StoredSosMessage>,
        sightings: List<StoredSighting>,
        statusRepo: IncidentStatusRepository
    ): List<IncidentDetailResponse> {
        // ADR-014: Yalnızca Tam Paket kayıtları olay (incident) oluşturabilir;
        // çözülmemiş Mini-Beacon kayıtları tek başına olay oluşturmaz.
        val fullMessages = messages.filter { it.kind == "full_packet" }
        if (fullMessages.isEmpty()) return emptyList()

        // 1) Aynı cihaz/mesaj zincirindeki farklı seq'leri tek güncel kayda indirge.
        // Faz 4.1 E3: Önceden aktif bir SOS mesajı olmayan tekil (orphan) tombstone yeni olay OLUŞTURMAZ!
        val byDevice = fullMessages.groupBy { it.deviceIdHex.lowercase() }
        val latestPerDevice = LinkedHashMap<String, StoredSosMessage>()
        val historicalGeoByDevice = HashMap<String, Pair<Double, Double>>()
        val historicalPeopleByDevice = HashMap<String, Int>()
        for ((devKey, list) in byDevice) {
            val nonTombstones = list.filter { !it.isTombstone }
            // Öncesinde hiç aktif SOS mesajı olmayan tekil tombstone'u olay listesine alma (E3)
            if (nonTombstones.isEmpty()) continue

            val latest = list.reduce { best, cand ->
                when {
                    cand.messageIdHex == best.messageIdHex && cand.seq != best.seq ->
                        if (SeqWrapHelper.compareFreshness(best.seq, 0, cand.seq, 0) > 0) cand else best
                    cand.reconstructedEpochSec != best.reconstructedEpochSec ->
                        if (cand.reconstructedEpochSec > best.reconstructedEpochSec) cand else best
                    else ->
                        if (cand.receivedAtEpochSec >= best.receivedAtEpochSec) cand else best
                }
            }
            latestPerDevice[devKey] = latest
            // Kapanmış cihazın önceki geçerli konum/kişi bilgisini koru (mevcut kümesine eşleşsin)
            val lastWithGeo = nonTombstones.lastOrNull { it.latitude != null && it.longitude != null }
            if (lastWithGeo != null) {
                historicalGeoByDevice[devKey] = lastWithGeo.latitude!! to lastWithGeo.longitude!!
            }
            val lastWithPeople = nonTombstones.lastOrNull { it.peopleCount != null }
            if (lastWithPeople != null) {
                historicalPeopleByDevice[devKey] = lastWithPeople.peopleCount!!
            }
        }
        if (latestPerDevice.isEmpty()) return emptyList()

        // Konumlu tüm üyeleri (tombstone dahil, son bilinen konumuyla) kümele ki tombstone kendi olayını kapatsın!
        val withGeo = latestPerDevice.values.filter { msg ->
            (msg.latitude != null && msg.longitude != null) || historicalGeoByDevice.containsKey(msg.deviceIdHex.lowercase())
        }
        val withoutGeo = latestPerDevice.values.filter { msg ->
            msg.latitude == null && msg.longitude == null && !historicalGeoByDevice.containsKey(msg.deviceIdHex.lowercase())
        }

        val clusterPoints = withGeo.map { msg ->
            val (lat, lon) = if (msg.latitude != null && msg.longitude != null) {
                msg.latitude to msg.longitude
            } else {
                historicalGeoByDevice.getValue(msg.deviceIdHex.lowercase())
            }
            GeoClusterPoint(msg.deviceIdHex, lat, lon)
        }
        val assignments = clusterer.cluster(clusterPoints, config.dbscanEpsMeters, config.dbscanMinPoints)

        // Küme gruplarını oluştur
        val groups = LinkedHashMap<String, MutableList<StoredSosMessage>>()
        for (msg in withGeo.sortedBy { it.deviceIdHex }) {
            val cid = assignments[msg.deviceIdHex]
            val groupMembersKey = if (cid != null) "geo-$cid" else "single-${msg.deviceIdHex}"
            groups.computeIfAbsent(groupMembersKey) { mutableListOf() }.add(msg)
        }
        for (msg in withoutGeo.sortedBy { it.deviceIdHex }) {
            groups.computeIfAbsent("single-${msg.deviceIdHex}") { mutableListOf() }.add(msg)
        }

        val result = mutableListOf<IncidentDetailResponse>()
        for ((_, groupLatestMsgs) in groups) {
            if (groupLatestMsgs.isEmpty()) continue
            val sortedMembers = groupLatestMsgs.sortedBy { it.deviceIdHex }
            val incidentId = "inc-${sortedMembers.first().deviceIdHex}"

            // Bu kümedeki tüm ham mesaj geçmişi (en eski/en yeni sinyal için)
            val memberDeviceIds = sortedMembers.map { it.deviceIdHex.lowercase() }.toSet()
            val allGroupMessages = fullMessages.filter { it.deviceIdHex.lowercase() in memberDeviceIds }
            val activeMembers = sortedMembers.filter { !it.isTombstone }

            // Bağımsız gözlemciler (kümedeki herhangi bir hedefi gören benzersiz observerDeviceIdHex)
            val targetMsgIds = allGroupMessages.map { it.messageIdHex.lowercase() }.toSet()
            val targetKisaIds = allGroupMessages.map { it.kisaIdHex.lowercase() }.toSet()
            val groupSightings = sightings.filter { s ->
                (s.targetMessageIdHex != null && s.targetMessageIdHex.lowercase() in targetMsgIds) ||
                    (s.targetKisaIdHex != null && s.targetKisaIdHex.lowercase() in targetKisaIds)
            }
            val independentObservers = groupSightings.map { it.observerDeviceIdHex.lowercase() }.toSet()

            // Faz 4.1 E3 & E4:
            // - Cihaz sayısı ve kişi sayısı KESİNLİKLE AYRI tutulur (açık üyeler varsa aktiflerden, tümü kapandıysa üyelerden)
            // - Pil değeri HER ZAMAN ilgili üyelerin bilinen pil değerlerinin EN DÜŞÜĞÜDÜR (hiçbirinde yoksa null -> "Bilinmiyor")
            val summaryMembers = activeMembers.ifEmpty { sortedMembers }
            val deviceCount = summaryMembers.size
            val peopleCount = summaryMembers.mapNotNull { m ->
                m.peopleCount ?: historicalPeopleByDevice[m.deviceIdHex.lowercase()]
            }.sum()
            val minBattery = summaryMembers.mapNotNull { it.batteryPercent }.minOrNull()
            val oldestSignal = allGroupMessages.minOf { it.reconstructedEpochSec }
            val newestSignal = allGroupMessages.maxOf { it.reconstructedEpochSec }

            val representative = summaryMembers.maxBy { it.trustScore }
            val anyInconsistent = sortedMembers.any { it.hasInconsistentSighting }
            val anyUnregistered = sortedMembers.any { it.isUnregistered }
            val anyAuto = sortedMembers.any { it.isAutoTriggered }
            val geoCoords = summaryMembers.mapNotNull { m ->
                if (m.latitude != null && m.longitude != null) m.latitude to m.longitude
                else historicalGeoByDevice[m.deviceIdHex.lowercase()]
            }
            val approxLat = if (geoCoords.isNotEmpty()) geoCoords.map { it.first }.average() else null
            val approxLon = if (geoCoords.isNotEmpty()) geoCoords.map { it.second }.average() else null
            val accRadius = summaryMembers.mapNotNull { it.accuracyMeters }.maxOrNull() ?: 50

            // Tüm üyeler tombstone ile kapandıysa ve operatör elle değiştirmediyse durum "kapatıldı" olur
            val storedStatus = statusRepo.getStatus(incidentId)
            val effectiveStatus = if (activeMembers.isEmpty() && storedStatus == "aranıyor") {
                "kapatıldı"
            } else {
                storedStatus
            }

            val memberTriageByDev = sortedMembers.associate { m ->
                val note = runCatching {
                    FullPacketCodec.decode(m.rawBytes, deviceKey = null, verifier = null, publicKeyX509 = null).note
                }.getOrNull().orEmpty()
                m.deviceIdHex.lowercase() to TriageNoteParser.parseCodes(note)
            }
            val incidentTriageSet = summaryMembers.flatMap { m ->
                memberTriageByDev[m.deviceIdHex.lowercase()].orEmpty()
            }.toSet()
            val incidentTriageTags = TriageNoteParser.CANONICAL_CODES.filter { it in incidentTriageSet }

            val lowTrustCount = summaryMembers.count { it.trustLevel == "Düşük" || it.trustLevel == "Doğrulanmamış" }
            val summary = IncidentSummaryDto(
                incidentId = incidentId,
                status = effectiveStatus,
                deviceCount = deviceCount,
                peopleCount = peopleCount,
                minBatteryPercent = minBattery,
                oldestSignalEpochSec = oldestSignal,
                newestSignalEpochSec = newestSignal,
                independentObserverCount = independentObservers.size,
                trustScore = representative.trustScore,
                trustLevel = representative.trustLevel,
                trustReasons = representative.trustReasons,
                inconsistentSighting = anyInconsistent,
                unregisteredDevice = anyUnregistered,
                isAutoTriggered = anyAuto,
                approxLat = approxLat,
                approxLon = approxLon,
                accuracyRadiusMeters = accRadius,
                statusHistory = statusRepo.getHistory(incidentId),
                lowTrustMemberCount = lowTrustCount,
                triageTags = incidentTriageTags
            )
            val msgIdToDev = allGroupMessages.associate { it.messageIdHex.lowercase() to it.deviceIdHex }
            val kisaToDev = allGroupMessages.associate { it.kisaIdHex.lowercase() to it.deviceIdHex }
            val memberDtos = sortedMembers.map { m ->
                val mMsgIds = allGroupMessages.filter { it.deviceIdHex.equals(m.deviceIdHex, ignoreCase = true) }
                    .map { it.messageIdHex.lowercase() }.toSet()
                val mKisaIds = allGroupMessages.filter { it.deviceIdHex.equals(m.deviceIdHex, ignoreCase = true) }
                    .map { it.kisaIdHex.lowercase() }.toSet()
                val memberObsCount = groupSightings.filter { s ->
                    (s.targetMessageIdHex != null && s.targetMessageIdHex.lowercase() in mMsgIds) ||
                        (s.targetKisaIdHex != null && s.targetKisaIdHex.lowercase() in mKisaIds)
                }.map { it.observerDeviceIdHex.lowercase() }.toSet().size
                IncidentMemberSummaryDto(
                    deviceIdHex = m.deviceIdHex,
                    messageIdHex = m.messageIdHex,
                    seq = m.seq,
                    active = !m.isTombstone,
                    peopleCount = m.peopleCount,
                    batteryPercent = m.batteryPercent,
                    reconstructedEpochSec = m.reconstructedEpochSec,
                    trustScore = m.trustScore,
                    trustLevel = m.trustLevel,
                    observerCount = memberObsCount,
                    trustReasons = m.trustReasons,
                    triageTags = memberTriageByDev[m.deviceIdHex.lowercase()].orEmpty()
                )
            }
            val sightingDtos = groupSightings.sortedByDescending { it.reconstructedEpochSec }.map { s ->
                val targetDev = s.targetMessageIdHex?.lowercase()?.let { msgIdToDev[it] }
                    ?: s.targetKisaIdHex?.lowercase()?.let { kisaToDev[it] }
                com.canbagi.server.model.SightingTimelineItemDto(
                    observerDeviceIdPrefix = s.observerDeviceIdHex.take(6),
                    rssiAvgDbm = s.rssiAvgDbm,
                    sampleCount = s.sampleCount,
                    reconstructedEpochSec = s.reconstructedEpochSec,
                    inconsistent = s.inconsistentWithTarget,
                    targetDeviceIdPrefix = targetDev?.take(6)
                )
            }
            result.add(IncidentDetailResponse(incident = summary, members = memberDtos, sightings = sightingDtos))
        }
        return result.sortedBy { it.incident.incidentId }
    }
}

/**
 * Faz 3.1 A4 (ADR-014): Çözülmemiş Mini-Beacon sighting'lerinden "Doğrulanmamış Sinyal" adayları üretir.
 * - Aynı (kisa_id, seq) için yapılandırılabilir bölge yarıçapı ve zaman aralığında EN AZ 2 BAĞIMSIZ gözlemci gerekir.
 * - Aynı gözlemcinin tekrarı sayılmaz.
 * - Hiçbir zaman Düşük veya üstü güven almaz; her zaman "Doğrulanmamış Sinyal" etiketi taşır.
 */
class UnverifiedSignalAggregator(
    private val config: ClusteringConfig = ClusteringConfig()
) {
    fun buildCandidates(unresolved: List<UnresolvedSighting>): List<UnverifiedSignalCandidateDto> {
        if (unresolved.isEmpty()) return emptyList()
        val grouped = unresolved.groupBy { "${it.targetKisaIdHex.lowercase()}:${it.targetSeq}" }
        val candidates = mutableListOf<UnverifiedSignalCandidateDto>()

        for ((key, items) in grouped) {
            // Aynı gözlemciyi tekilleştir (en yeni gözlemini tut)
            val byObserver = items.groupBy { it.observerDeviceIdHex.lowercase() }
                .mapValues { (_, list) -> list.maxBy { it.reconstructedEpochSec } }
                .values
                .toList()
            if (byObserver.size < config.unresolvedCandidateMinObservers) continue

            // Bölge yarıçapı ve zaman penceresi içinde birbirine uyumlu en büyük alt kümeyi bul
            var bestCluster: List<UnresolvedSighting> = emptyList()
            for (anchor in byObserver) {
                val compatible = byObserver.filter { cand ->
                    val timeOk = kotlin.math.abs(cand.reconstructedEpochSec - anchor.reconstructedEpochSec) <=
                        config.unresolvedCandidateWindowSeconds
                    val geoOk = if (anchor.observerLat != null && anchor.observerLon != null &&
                        cand.observerLat != null && cand.observerLon != null
                    ) {
                        GeoDistance.haversineMeters(
                            anchor.observerLat, anchor.observerLon,
                            cand.observerLat, cand.observerLon
                        ) <= config.unresolvedCandidateRadiusMeters
                    } else {
                        true
                    }
                    timeOk && geoOk
                }
                if (compatible.size > bestCluster.size) {
                    bestCluster = compatible
                }
            }

            if (bestCluster.size >= config.unresolvedCandidateMinObservers) {
                val first = bestCluster.first()
                val claimedLat = bestCluster.firstNotNullOfOrNull { it.claimedLat }
                val claimedLon = bestCluster.firstNotNullOfOrNull { it.claimedLon }
                candidates.add(
                    UnverifiedSignalCandidateDto(
                        signalId = "unv-$key",
                        label = "Doğrulanmamış Sinyal",
                        kisaIdHex = first.targetKisaIdHex.lowercase(),
                        seq = first.targetSeq,
                        independentObserverCount = bestCluster.size,
                        claimedLat = claimedLat,
                        claimedLon = claimedLon,
                        firstSeenEpochSec = bestCluster.minOf { it.reconstructedEpochSec },
                        lastSeenEpochSec = bestCluster.maxOf { it.reconstructedEpochSec },
                        trustLevel = "Doğrulanmamış"
                    )
                )
            }
        }
        return candidates.sortedBy { it.signalId }
    }
}
