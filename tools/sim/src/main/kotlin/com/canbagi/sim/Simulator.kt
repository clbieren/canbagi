package com.canbagi.sim

import com.canbagi.core.InMemoryMessageStore
import com.canbagi.core.MessageStoreConfig
import com.canbagi.core.PowerStateMachine
import com.canbagi.core.StoredMessageRecord
import com.canbagi.core.TrustLevel
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

enum class MovementModel {
    RANDOM_WAYPOINT,
    RUBBLE_CLUSTERED,
    STREET_GRID
}

/**
 * Tum varsayilan parametreler "VARSAYIM / HIPOTEZ — SAHA VERISI DEGIL" olarak isaretlidir.
 */
data class SimConfig(
    val areaMeters: Double = 1000.0,           // 1 km x 1 km
    val totalPopulation: Int = 10_000,         // N = 10.000 / km^2
    val adoptionRate: Double = 0.05,           // p in {0.01, 0.03, 0.05, 0.10, 0.20}
    val contactRadiusMeters: Double = 30.0,    // r in {15, 30, 50} m
    val victimCount: Int = 40,
    val movementModel: MovementModel = MovementModel.RANDOM_WAYPOINT,
    val maxHop: Int = 3,                       // 1 (MVP tek atlama) veya 3 (cok atlama)
    val bleFailureProb: Double = 0.20,         // Hipotez: %20 BLE temas/paket kaybi
    val processDeathProbPerHour: Double = 0.05,// Hipotez: saatlik %5 OEM surec olumu
    val durationMinutes: Int = 120,            // 2 saatlik benzetim
    val stepMinutes: Int = 5,                  // 5 dk ayrik zaman adimi
    val internetZoneCount: Int = 2,            // 2 kenar internet bolgesi (r=150m)
    val internetZoneRadiusMeters: Double = 150.0,
    val ackPropagationEnabled: Boolean = true, // Sunucu ACK yayilimi acik/kapali
    val floodFakeIdCount: Int = 0              // 10.000 sahte kimlik taskini testi icin
)

data class SimRunResult(
    val seed: Long,
    val victimsHeard: Int,
    val heardRate: Double,
    val victimsDelivered: Int,
    val totalVictims: Int,
    val deliveryRate: Double,
    val medianLatencyMinutes: Double,
    val p90LatencyMinutes: Double,
    val meanHopsOnDelivery: Double,
    val avgCarrierBatteryEnd: Double,
    val totalTransfers: Int,
    val floodRejectedCount: Int
)

data class CiSummary(
    val mean: Double,
    val ci95HalfWidth: Double,
    val n: Int
) {
    fun formatPercent(): String = "%.1f%% ± %.1f%%".format(mean * 100.0, ci95HalfWidth * 100.0)
    fun formatNumber(): String = "%.1f ± %.1f".format(mean, ci95HalfWidth)
}

object AnalyticalModel {
    /**
     * Statik Poisson uzamsal dagilimda r yaricapi icinde en az 1 aktif tasiyici bulunma olasiligi:
     * P = 1 - exp(-lambda * p * pi * r^2)
     */
    fun staticFirstContactProbability(
        populationPerKm2: Double,
        adoptionRate: Double,
        radiusMeters: Double
    ): Double {
        val areaKm2 = PI * (radiusMeters / 1000.0) * (radiusMeters / 1000.0)
        return 1.0 - exp(-populationPerKm2 * adoptionRate * areaKm2)
    }

    fun summarize(values: List<Double>): CiSummary {
        require(values.isNotEmpty())
        val n = values.size
        val mean = values.average()
        if (n == 1) return CiSummary(mean, 0.0, 1)
        val variance = values.sumOf { (it - mean) * (it - mean) } / (n - 1)
        val se = sqrt(variance / n)
        return CiSummary(mean, 1.96 * se, n)
    }
}

/**
 * Tohumlu (seeded), tekrarlanabilir ayrik olay / zaman-adimli Store-and-Forward benzetimcisi.
 * Otomatik kurtarma onceliklendirmesi veya ekip yonlendirmesi YAPMAZ.
 */
class StoreAndForwardSimulator(private val config: SimConfig) {

    /**
     * Statik ozel durum: hareket yok, pil/BLE kaybi yok, tek temas yaricapi kontrolu.
     * Analitik P = 1 - exp(-lambda * p * pi * r^2) ile dogrulama icin kullanilir.
     */
    fun runStaticAnalyticalCheck(seed: Long, sampleVictims: Int = 200): Double {
        val rng = Random(seed)
        val adopterCount = (config.totalPopulation * config.adoptionRate).toInt().coerceAtLeast(1)
        val ax = DoubleArray(adopterCount) { rng.nextDouble() * config.areaMeters }
        val ay = DoubleArray(adopterCount) { rng.nextDouble() * config.areaMeters }
        val r = config.contactRadiusMeters
        val r2 = r * r
        val L = config.areaMeters

        var covered = 0
        repeat(sampleVictims) {
            val vx = rng.nextDouble() * L
            val vy = rng.nextDouble() * L
            var hit = false
            for (i in 0 until adopterCount) {
                var dx = abs(vx - ax[i])
                var dy = abs(vy - ay[i])
                if (dx > L / 2.0) dx = L - dx
                if (dy > L / 2.0) dy = L - dy
                if (dx * dx + dy * dy <= r2) {
                    hit = true
                    break
                }
            }
            if (hit) covered++
        }
        return covered.toDouble() / sampleVictims.toDouble()
    }

    fun runDynamic(seed: Long): SimRunResult {
        val rng = Random(seed)
        val L = config.areaMeters
        val carrierCount = (config.totalPopulation * config.adoptionRate).toInt().coerceIn(10, 2500)
        val rubbleCenters = listOf(
            250.0 to 250.0,
            750.0 to 250.0,
            250.0 to 750.0,
            750.0 to 750.0
        )

        // Afetzedeler (sabit konum)
        val vx = DoubleArray(config.victimCount)
        val vy = DoubleArray(config.victimCount)
        for (i in 0 until config.victimCount) {
            if (config.movementModel == MovementModel.RUBBLE_CLUSTERED) {
                val (cx, cy) = rubbleCenters[i % rubbleCenters.size]
                vx[i] = (cx + rng.nextGaussian() * 45.0).coerceIn(10.0, L - 10.0)
                vy[i] = (cy + rng.nextGaussian() * 45.0).coerceIn(10.0, L - 10.0)
            } else {
                vx[i] = rng.nextDouble() * L
                vy[i] = rng.nextDouble() * L
            }
        }

        // Tasiyicilar (gonulluler) — gercek :core PowerStateMachine kullanir
        val cx = DoubleArray(carrierCount) { rng.nextDouble() * L }
        val cy = DoubleArray(carrierCount) { rng.nextDouble() * L }
        val heading = DoubleArray(carrierCount) { rng.nextDouble() * 2.0 * PI }
        val battery = DoubleArray(carrierCount) { 25.0 + rng.nextDouble() * 75.0 }
        val psm = Array(carrierCount) { idx -> PowerStateMachine(initialBatteryPercent = battery[idx].toInt()) }
        val alive = BooleanArray(carrierCount) { true }
        // Her tasiyicinin elindeki victimId -> hopCount
        val carried = Array(carrierCount) { HashMap<Int, Int>() }

        // Internet bolgeleri (kenarlarda)
        val izx = DoubleArray(config.internetZoneCount) { idx -> if (idx % 2 == 0) 120.0 else L - 120.0 }
        val izy = DoubleArray(config.internetZoneCount) { idx -> if (idx % 2 == 0) 120.0 else L - 120.0 }

        // Flood saldirgani testi: gercek InMemoryMessageStore eviction davranisi
        var floodRejected = 0
        if (config.floodFakeIdCount > 0) {
            val testStore = InMemoryMessageStore(MessageStoreConfig(maxRecords = 200))
            // Once gercek yuksek guvenli afetzede kayitlarini yerlestir
            for (v in 0 until config.victimCount) {
                testStore.upsert(
                    StoredMessageRecord(
                        key = "msg:real_$v",
                        messageIdHex = "real_$v",
                        kisaIdHex = "k$v",
                        seq = 0,
                        ageMinutes = 1,
                        batteryPercent = 40,
                        payloadBytes = ByteArray(140),
                        trustLevel = TrustLevel.HIGH_REGISTERED,
                        isTombstone = false,
                        firstSeenMs = 1_000L,
                        lastUpdatedMs = 1_000L
                    ),
                    nowMs = 1_000L
                )
            }
            // Ardindan floodFakeIdCount sahte dusuk guvenli kayit enjekte et
            for (f in 0 until config.floodFakeIdCount) {
                val res = testStore.upsert(
                    StoredMessageRecord(
                        key = "msg:fake_$f",
                        messageIdHex = "fake_$f",
                        kisaIdHex = "f$f",
                        seq = 0,
                        ageMinutes = 1,
                        batteryPercent = 90,
                        payloadBytes = ByteArray(140),
                        trustLevel = TrustLevel.LOW_UNREGISTERED,
                        isTombstone = false,
                        firstSeenMs = 2_000L,
                        lastUpdatedMs = 2_000L
                    ),
                    nowMs = 2_000L
                )
                if (res.name == "REJECTED_LOW_PRIORITY_FULL") floodRejected++
            }
        }

        val heardAt = IntArray(config.victimCount) { -1 }
        val deliveredAt = IntArray(config.victimCount) { -1 }
        val deliveredHops = IntArray(config.victimCount) { -1 }
        val ackedGlobally = BooleanArray(config.victimCount) { false }
        var totalTransfers = 0

        val steps = config.durationMinutes / config.stepMinutes
        val stepHours = config.stepMinutes / 60.0
        val stepDeathProb = config.processDeathProbPerHour * stepHours
        val moveDist = 1.2 * (config.stepMinutes * 60.0) // ~1.2 m/s yuruyus hizi -> 5 dk'da 360 m (hipotez)
        val r = config.contactRadiusMeters
        val r2 = r * r
        val izR2 = config.internetZoneRadiusMeters * config.internetZoneRadiusMeters

        // Uzamsal izgara (hizli komsu arama)
        val cellSize = r.coerceAtLeast(15.0)
        val gridDim = (L / cellSize).toInt() + 1

        for (step in 0 until steps) {
            val nowMin = step * config.stepMinutes

            // 1) Pil tuketimi, OEM surec olumu ve hareket
            for (i in 0 until carrierCount) {
                if (!alive[i]) continue
                if (rng.nextDouble() < stepDeathProb) {
                    alive[i] = false
                    continue
                }
                val profile = psm[i].updateBattery(battery[i].toInt())
                // Hipotez pil dususu: gorev dongusune bagli 2..6 %/saat
                val drainPerHour = 1.5 + (profile.scanDutyCyclePercent / 100.0) * 4.5
                battery[i] = (battery[i] - drainPerHour * stepHours).coerceAtLeast(0.0)
                if (battery[i] <= 0.0) {
                    alive[i] = false
                    continue
                }

                when (config.movementModel) {
                    MovementModel.RANDOM_WAYPOINT -> {
                        if (rng.nextDouble() < 0.35) heading[i] = rng.nextDouble() * 2.0 * PI
                        cx[i] = bounce(cx[i] + cos(heading[i]) * moveDist * 0.4, L)
                        cy[i] = bounce(cy[i] + sin(heading[i]) * moveDist * 0.4, L)
                    }
                    MovementModel.RUBBLE_CLUSTERED -> {
                        val (tx, ty) = rubbleCenters[i % rubbleCenters.size]
                        if (rng.nextDouble() < 0.6) {
                            val angle = kotlin.math.atan2(ty - cy[i], tx - cx[i]) + (rng.nextDouble() - 0.5) * 1.2
                            cx[i] = bounce(cx[i] + cos(angle) * moveDist * 0.35, L)
                            cy[i] = bounce(cy[i] + sin(angle) * moveDist * 0.35, L)
                        } else {
                            heading[i] = rng.nextDouble() * 2.0 * PI
                            cx[i] = bounce(cx[i] + cos(heading[i]) * moveDist * 0.5, L)
                            cy[i] = bounce(cy[i] + sin(heading[i]) * moveDist * 0.5, L)
                        }
                    }
                    MovementModel.STREET_GRID -> {
                        // 100 m'lik Manhattan sokak izgarasi
                        val dir = rng.nextInt(4)
                        val d = moveDist * 0.4
                        when (dir) {
                            0 -> cx[i] = bounce(cx[i] + d, L)
                            1 -> cx[i] = bounce(cx[i] - d, L)
                            2 -> cy[i] = bounce(cy[i] + d, L)
                            else -> cy[i] = bounce(cy[i] - d, L)
                        }
                    }
                }
            }

            // 2) Tasiyicilari uzamsal izgaraya yerlestir
            val grid = HashMap<Int, MutableList<Int>>()
            for (i in 0 until carrierCount) {
                if (!alive[i]) continue
                val prof = psm[i].currentProfile()
                if (prof.scanDutyCyclePercent <= 0) continue
                val gx = (cx[i] / cellSize).toInt().coerceIn(0, gridDim - 1)
                val gy = (cy[i] / cellSize).toInt().coerceIn(0, gridDim - 1)
                grid.computeIfAbsent(gy * gridDim + gx) { ArrayList() }.add(i)
            }

            // 3) Afetzede -> Tasiyici (hop=1) temaslari
            for (v in 0 until config.victimCount) {
                if (deliveredAt[v] >= 0) continue
                val gx = (vx[v] / cellSize).toInt().coerceIn(0, gridDim - 1)
                val gy = (vy[v] / cellSize).toInt().coerceIn(0, gridDim - 1)
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = gx + dx
                    val ny = gy + dy
                    if (nx !in 0 until gridDim || ny !in 0 until gridDim) continue
                    val list = grid[ny * gridDim + nx] ?: continue
                    for (c in list) {
                        val ddx = vx[v] - cx[c]
                        val ddy = vy[v] - cy[c]
                        if (ddx * ddx + ddy * ddy <= r2) {
                            val scanOk = rng.nextInt(100) < psm[c].currentProfile().scanDutyCyclePercent
                            if (scanOk && rng.nextDouble() >= config.bleFailureProb) {
                                if (heardAt[v] < 0) heardAt[v] = nowMin + config.stepMinutes
                                if (carried[c].putIfAbsent(v, 1) == null) totalTransfers++
                            }
                        }
                    }
                }
            }

            // 4) Tasiyici <-> Tasiyici cok atlamali aktarim (hop < maxHop)
            if (config.maxHop > 1) {
                val pendingAdds = ArrayList<Triple<Int, Int, Int>>() // targetCarrier, victimId, nextHop
                for ((cellKey, list) in grid) {
                    if (list.isEmpty()) continue
                    val gx = cellKey % gridDim
                    val gy = cellKey / gridDim
                    for (c1 in list) {
                        if (carried[c1].isEmpty() || !psm[c1].currentProfile().gattServerEnabled) continue
                        for (dy in -1..1) for (dx in -1..1) {
                            val nx = gx + dx
                            val ny = gy + dy
                            if (nx !in 0 until gridDim || ny !in 0 until gridDim) continue
                            val neighbors = grid[ny * gridDim + nx] ?: continue
                            for (c2 in neighbors) {
                                if (c2 == c1 || !psm[c2].currentProfile().gattServerEnabled) continue
                                val ddx = cx[c1] - cx[c2]
                                val ddy = cy[c1] - cy[c2]
                                if (ddx * ddx + ddy * ddy <= r2 && rng.nextDouble() >= config.bleFailureProb) {
                                    for ((vid, hop) in carried[c1]) {
                                        if (config.ackPropagationEnabled && ackedGlobally[vid]) continue
                                        if (hop < config.maxHop && !carried[c2].containsKey(vid)) {
                                            pendingAdds += Triple(c2, vid, hop + 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                for ((c2, vid, nextHop) in pendingAdds) {
                    if (!carried[c2].containsKey(vid)) totalTransfers++
                    carried[c2].merge(vid, nextHop) { a, b -> minOf(a, b) }
                }
            }

            // 5) Internet bolgesindeki tasiyicilar sunucuya yukler (ACK aciksa diger tasiyicilar gereksiz aktarimi keser)
            for (i in 0 until carrierCount) {
                if (!alive[i] || carried[i].isEmpty()) continue
                var inInternet = false
                for (z in 0 until config.internetZoneCount) {
                    val ddx = cx[i] - izx[z]
                    val ddy = cy[i] - izy[z]
                    if (ddx * ddx + ddy * ddy <= izR2) {
                        inInternet = true
                        break
                    }
                }
                if (inInternet) {
                    for ((vid, hop) in carried[i]) {
                        if (deliveredAt[vid] < 0) {
                            deliveredAt[vid] = nowMin + config.stepMinutes
                            deliveredHops[vid] = hop
                        }
                        ackedGlobally[vid] = true
                    }
                    carried[i].clear()
                }
            }
        }

        val heardCount = heardAt.count { it >= 0 }
        val deliveredLatencies = deliveredAt.filter { it >= 0 }.sorted()
        val deliveredHopList = deliveredHops.filter { it >= 0 }
        val medianLat = if (deliveredLatencies.isEmpty()) -1.0 else {
            val mid = deliveredLatencies.size / 2
            if (deliveredLatencies.size % 2 == 1) deliveredLatencies[mid].toDouble()
            else (deliveredLatencies[mid - 1] + deliveredLatencies[mid]) / 2.0
        }
        val p90Lat = if (deliveredLatencies.isEmpty()) -1.0 else {
            val idx = ((deliveredLatencies.size - 1) * 0.90).toInt().coerceIn(0, deliveredLatencies.lastIndex)
            deliveredLatencies[idx].toDouble()
        }
        return SimRunResult(
            seed = seed,
            victimsHeard = heardCount,
            heardRate = heardCount.toDouble() / config.victimCount.toDouble(),
            victimsDelivered = deliveredLatencies.size,
            totalVictims = config.victimCount,
            deliveryRate = deliveredLatencies.size.toDouble() / config.victimCount.toDouble(),
            medianLatencyMinutes = medianLat,
            p90LatencyMinutes = p90Lat,
            meanHopsOnDelivery = if (deliveredHopList.isEmpty()) 0.0 else deliveredHopList.average(),
            avgCarrierBatteryEnd = battery.average(),
            totalTransfers = totalTransfers,
            floodRejectedCount = floodRejected
        )
    }

    private fun bounce(pos: Double, limit: Double): Double = when {
        pos < 0.0 -> (-pos).coerceIn(0.0, limit)
        pos > limit -> (2.0 * limit - pos).coerceIn(0.0, limit)
        else -> pos
    }
}
