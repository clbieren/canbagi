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
import kotlin.math.pow
import kotlin.math.sin

/**
 * Simülatör v2 — Gerçekçi Ayrık-Olay BLE Tespit Modeli (docs/sim/DETECTION_MODEL.md).
 * Tüm parametreler "VARSAYIM / HİPOTEZ — SAHA VERİSİ DEĞİL" niteliğindedir.
 */
object DiscreteBleDetector {
    /**
     * Analitik / yarı-analitik yaklaşım:
     * P(duyma | T, Ta, d, pr) ≈ 1 - (1 - d * pr)^(T / Ta)
     */
    fun analyticalDetectionProb(
        contactDurationSec: Double,
        advIntervalSec: Double,
        dutyCycle: Double,
        rxSuccessProb: Double
    ): Double {
        if (contactDurationSec <= 0.0 || advIntervalSec <= 0.0 || dutyCycle <= 0.0 || rxSuccessProb <= 0.0) return 0.0
        val q = (dutyCycle * rxSuccessProb).coerceIn(0.0, 1.0)
        if (q >= 1.0) return 1.0
        val expectedAdvs = contactDurationSec / advIntervalSec
        return (1.0 - (1.0 - q).pow(expectedAdvs)).coerceIn(0.0, 1.0)
    }

    /**
     * Ayrık olay yayın-tarama çakışma benzetimi:
     * Afetzede Ta (±%10 jitter) ile yayın yapar; gönüllü Ts aralığında Tw = d * Ts penceresi açar.
     */
    fun simulateContactHeard(
        contactDurationSec: Double,
        advIntervalSec: Double,
        scanIntervalSec: Double,
        dutyCycle: Double,
        rxSuccessProb: Double,
        rng: Random
    ): Boolean {
        if (contactDurationSec <= 0.0 || advIntervalSec <= 0.0 || dutyCycle <= 0.0 || rxSuccessProb <= 0.0) {
            return false
        }
        val d = dutyCycle.coerceIn(0.0, 1.0)
        val scanWindowSec = d * scanIntervalSec
        val scanPhase = rng.nextDouble() * scanIntervalSec

        var t = rng.nextDouble() * advIntervalSec
        while (t <= contactDurationSec) {
            val posInScanCycle = (t + scanPhase) % scanIntervalSec
            if (posInScanCycle < scanWindowSec) {
                if (rng.nextDouble() < rxSuccessProb) {
                    return true
                }
            }
            val jitter = 0.90 + rng.nextDouble() * 0.20 // ±%10 jitter
            t += advIntervalSec * jitter
        }
        return false
    }
}

/**
 * Simülatör v2 Yapılandırması — Tüm değerler "HİPOTEZ / VARSAYIM" etiketlidir.
 */
data class SimV2Config(
    val areaMeters: Double = 1000.0,
    val totalPopulation: Int = 10_000,
    val adoptionRate: Double = 0.05,              // p in {0.01, 0.03, 0.05, 0.10, 0.20}
    val activeAppRatio: Double = 0.50,            // a in {0.20, 0.50, 0.80}
    val oemKillRatePerHour: Double = 0.05,        // {0.0, 0.05, 0.20}/saat
    val effectiveRadiusMeters: Double = 15.0,     // r_eff in {50, 30, 15, 8, 4} m
    val stationaryRatio: Double = 0.50,           // s in {0.0, 0.50, 0.80}
    val rescuerClustering: Boolean = false,       // kurtarıcı kümelenmesi vs dağınık
    val scanDutyCycle: Double = 0.15,             // d in {0.05, 0.15, 0.30, 0.50} (ekran kapalı/açık)
    val scanIntervalSec: Double = 10.0,           // Ts = 10 s
    val rxSuccessProb: Double = 0.75,             // radyo + çarpışma sonrası paket alım olasılığı
    val victimInitialBatteryPercent: Int = 20,    // {40, 20, 10}%
    val victimCount: Int = 10,                    // {1, 10, 100}
    val horizonHours: Double = 24.0,              // 24 saatlik zaman ufku
    val stepMinutes: Int = 10,                    // 10 dk ayrık adım
    val internetCoveragePercent: Int = 10,        // {0, 10, 30}%
    val internetScattered: Boolean = false,       // kenar vs dağınık
    val maxHop: Int = 1,                          // MVP pilot=1, çok atlama=3
    val ackPropagationEnabled: Boolean = true,
    val maxRecordsPerContact: Int = 8,            // temas başı aktarım bütçesi
    val floodFakeIdCount: Int = 0                 // 10.000 sahte kimlik taşkını
)

data class SimV2Result(
    val seed: Long,
    val heardRate: Double,
    val deliveredBeforeBatteryDeathRate: Double,
    val deliveredLatenciesHours: List<Double>,
    val medianLatencyHours: Double,
    val p90LatencyHours: Double,
    val victimBatteryDeadAtEndRate: Double,
    val totalPeerTransfers: Int,
    val floodRejectedCount: Int
)

object QuantileMath {
    /**
     * Doğrusal enterpolasyonlu yüzdelik hesabı (q in [0, 1]).
     * Her sorted.size >= 1 için quantile(sorted, 0.50) <= quantile(sorted, 0.90) garantilidir.
     */
    fun quantile(sortedAsc: List<Double>, q: Double): Double {
        if (sortedAsc.isEmpty()) return -1.0
        if (sortedAsc.size == 1) return sortedAsc[0]
        val pos = q.coerceIn(0.0, 1.0) * (sortedAsc.size - 1)
        val lo = pos.toInt()
        val hi = (lo + 1).coerceAtMost(sortedAsc.lastIndex)
        val frac = pos - lo
        return sortedAsc[lo] + frac * (sortedAsc[hi] - sortedAsc[lo])
    }
}

class SimulatorV2(private val config: SimV2Config) {

    fun run(seed: Long): SimV2Result {
        val rng = Random(seed)
        val L = config.areaMeters

        // Kurulu ve etkin gönüllü sayısı: N * p * a
        val installedCount = (config.totalPopulation * config.adoptionRate).toInt().coerceAtLeast(1)
        val activeCarrierCount = (installedCount * config.activeAppRatio).toInt().coerceIn(0, 2000)

        // Afetzedeler (sabit konum, gerçek :core PowerStateMachine ile pil ve Ta yönetimi)
        val rubbleCenters = listOf(250.0 to 250.0, 750.0 to 250.0, 250.0 to 750.0, 750.0 to 750.0)
        val vx = DoubleArray(config.victimCount)
        val vy = DoubleArray(config.victimCount)
        val vBattery = DoubleArray(config.victimCount) { config.victimInitialBatteryPercent.toDouble() }
        val vPsm = Array(config.victimCount) { PowerStateMachine(initialBatteryPercent = config.victimInitialBatteryPercent) }
        val vDeadAtStep = IntArray(config.victimCount) { -1 }

        for (v in 0 until config.victimCount) {
            if (config.rescuerClustering) {
                val (rx, ry) = rubbleCenters[v % rubbleCenters.size]
                vx[v] = (rx + rng.nextGaussian() * 40.0).coerceIn(10.0, L - 10.0)
                vy[v] = (ry + rng.nextGaussian() * 40.0).coerceIn(10.0, L - 10.0)
            } else {
                vx[v] = rng.nextDouble() * L
                vy[v] = rng.nextDouble() * L
            }
        }

        // Gönüllü taşıyıcılar
        val cx = DoubleArray(activeCarrierCount) { rng.nextDouble() * L }
        val cy = DoubleArray(activeCarrierCount) { rng.nextDouble() * L }
        val isStationary = BooleanArray(activeCarrierCount) { rng.nextDouble() < config.stationaryRatio }
        val alive = BooleanArray(activeCarrierCount) { true }
        val cBattery = DoubleArray(activeCarrierCount) { 30.0 + rng.nextDouble() * 70.0 }
        val cPsm = Array(activeCarrierCount) { idx -> PowerStateMachine(initialBatteryPercent = cBattery[idx].toInt()) }
        val carried = Array(activeCarrierCount) { HashMap<Int, Int>() } // victimId -> hop

        // İnternet bölgeleri (alan yüzdesine göre daire yarıçapı)
        val zoneCount = if (config.internetCoveragePercent <= 0) 0 else if (config.internetScattered) 4 else 2
        val targetArea = (config.internetCoveragePercent / 100.0) * L * L
        val zoneRadius = if (zoneCount == 0) 0.0 else kotlin.math.sqrt(targetArea / (zoneCount * PI))
        val zoneR2 = zoneRadius * zoneRadius
        val izx = DoubleArray(zoneCount) { idx ->
            if (config.internetScattered) listOf(220.0, 780.0, 220.0, 780.0)[idx] else if (idx == 0) 80.0 else L - 80.0
        }
        val izy = DoubleArray(zoneCount) { idx ->
            if (config.internetScattered) listOf(220.0, 220.0, 780.0, 780.0)[idx] else if (idx == 0) 500.0 else 500.0
        }

        // Sahte flood testi (gerçek :core InMemoryMessageStore ile)
        var floodRejected = 0
        if (config.floodFakeIdCount > 0) {
            val store = InMemoryMessageStore(MessageStoreConfig(maxRecords = 200))
            for (v in 0 until minOf(config.victimCount, 100)) {
                store.upsert(
                    StoredMessageRecord("msg:v$v", "v$v", "k$v", 0, 1, config.victimInitialBatteryPercent, ByteArray(140), TrustLevel.HIGH_REGISTERED, false, 1000L, 1000L),
                    1000L
                )
            }
            for (f in 0 until config.floodFakeIdCount) {
                val res = store.upsert(
                    StoredMessageRecord("msg:f$f", "f$f", "fk$f", 0, 1, 90, ByteArray(140), TrustLevel.LOW_UNREGISTERED, false, 2000L, 2000L),
                    2000L
                )
                if (res.name == "REJECTED_LOW_PRIORITY_FULL") floodRejected++
            }
        }

        val heardAtMin = IntArray(config.victimCount) { -1 }
        val deliveredAtMin = IntArray(config.victimCount) { -1 }
        val ackedGlobally = BooleanArray(config.victimCount) { false }
        var totalPeerTransfers = 0

        val totalSteps = ((config.horizonHours * 60.0) / config.stepMinutes).toInt().coerceAtLeast(1)
        val stepHours = config.stepMinutes / 60.0
        val stepOemKillProb = 1.0 - (1.0 - config.oemKillRatePerHour.coerceIn(0.0, 0.99)).pow(stepHours)
        val r = config.effectiveRadiusMeters
        val r2 = r * r
        val walkSpeedMps = 1.1 // sokak yürüyüş hızı (hipotez)
        val moveDistPerStep = walkSpeedMps * config.stepMinutes * 60.0 * 0.35 // sokak ağı etkin yer değiştirme
        val cellSize = r.coerceAtLeast(15.0)
        val gridDim = (L / cellSize).toInt() + 1

        for (step in 0 until totalSteps) {
            val nowMin = step * config.stepMinutes

            // 1) Afetzede pil tüketimi (PowerStateMachine — pil 0 olunca yayın durur!)
            for (v in 0 until config.victimCount) {
                if (vBattery[v] <= 0.0) {
                    if (vDeadAtStep[v] < 0) vDeadAtStep[v] = step
                    continue
                }
                val prof = vPsm[v].updateBattery(vBattery[v].toInt())
                // Hipotez afetzede pil düşüşü: yayın sıklığına göre ~0.8..2.2 %/saat
                val advRateFactor = 1000.0 / prof.advIntervalMs.toDouble()
                val drainPerHour = 0.7 + advRateFactor * 1.5
                vBattery[v] = (vBattery[v] - drainPerHour * stepHours).coerceAtLeast(0.0)
                if (vBattery[v] <= 0.0 && vDeadAtStep[v] < 0) {
                    vDeadAtStep[v] = step
                }
            }

            // 2) Taşıyıcı OEM süreç ölümü, pil ve hareket (durağan olanlar hareket etmez!)
            for (i in 0 until activeCarrierCount) {
                if (!alive[i]) continue
                if (rng.nextDouble() < stepOemKillProb) {
                    alive[i] = false
                    continue
                }
                cPsm[i].updateBattery(cBattery[i].toInt())
                cBattery[i] = (cBattery[i] - (1.2 + config.scanDutyCycle * 3.0) * stepHours).coerceAtLeast(0.0)
                if (cBattery[i] <= 0.0) {
                    alive[i] = false
                    continue
                }
                if (!isStationary[i]) {
                    if (config.rescuerClustering && rng.nextDouble() < 0.55) {
                        val (tx, ty) = rubbleCenters[i % rubbleCenters.size]
                        val ang = kotlin.math.atan2(ty - cy[i], tx - cx[i]) + (rng.nextDouble() - 0.5) * 1.0
                        cx[i] = bounce(cx[i] + cos(ang) * moveDistPerStep, L)
                        cy[i] = bounce(cy[i] + sin(ang) * moveDistPerStep, L)
                    } else {
                        // Sokak yol ağı (Manhattan eksenleri)
                        when (rng.nextInt(4)) {
                            0 -> cx[i] = bounce(cx[i] + moveDistPerStep, L)
                            1 -> cx[i] = bounce(cx[i] - moveDistPerStep, L)
                            2 -> cy[i] = bounce(cy[i] + moveDistPerStep, L)
                            else -> cy[i] = bounce(cy[i] - moveDistPerStep, L)
                        }
                    }
                }
            }

            // 3) Uzamsal ızgara
            val grid = HashMap<Int, MutableList<Int>>()
            for (i in 0 until activeCarrierCount) {
                if (!alive[i]) continue
                val gx = (cx[i] / cellSize).toInt().coerceIn(0, gridDim - 1)
                val gy = (cy[i] / cellSize).toInt().coerceIn(0, gridDim - 1)
                grid.computeIfAbsent(gy * gridDim + gx) { ArrayList() }.add(i)
            }

            // 4) Afetzede -> Taşıyıcı ayrık-olay BLE tespiti (pil > 0 ise!)
            for (v in 0 until config.victimCount) {
                if (vBattery[v] <= 0.0) continue
                val advIntervalSec = vPsm[v].currentProfile().advIntervalMs / 1000.0
                val gx = (vx[v] / cellSize).toInt().coerceIn(0, gridDim - 1)
                val gy = (vy[v] / cellSize).toInt().coerceIn(0, gridDim - 1)
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = gx + dx; val ny = gy + dy
                    if (nx !in 0 until gridDim || ny !in 0 until gridDim) continue
                    val list = grid[ny * gridDim + nx] ?: continue
                    for (c in list) {
                        if (carried[c].containsKey(v)) continue
                        val ddx = vx[v] - cx[c]; val ddy = vy[v] - cy[c]
                        if (ddx * ddx + ddy * ddy <= r2) {
                            // Temas süresi: durağan ise adımın önemli kısmı, yürüyen ise ~2r / yürüyüş hızı
                            val contactSec = if (isStationary[c]) (config.stepMinutes * 30.0) else ((2.0 * r) / walkSpeedMps).coerceAtLeast(3.0)
                            val heard = DiscreteBleDetector.simulateContactHeard(
                                contactDurationSec = contactSec,
                                advIntervalSec = advIntervalSec,
                                scanIntervalSec = config.scanIntervalSec,
                                dutyCycle = config.scanDutyCycle,
                                rxSuccessProb = config.rxSuccessProb,
                                rng = rng
                            )
                            if (heard) {
                                if (heardAtMin[v] < 0) heardAtMin[v] = nowMin + config.stepMinutes
                                carried[c][v] = 1
                                // İnternet yoksa "ağ geçidi/insana ulaştı" teslim tanımı
                                if (config.internetCoveragePercent == 0 && deliveredAtMin[v] < 0) {
                                    deliveredAtMin[v] = nowMin + config.stepMinutes
                                }
                            }
                        }
                    }
                }
            }

            // 5) Taşıyıcı <-> Taşıyıcı çok atlamalı aktarım (temas başı aktarım bütçesi ile!)
            if (config.maxHop > 1) {
                val pending = ArrayList<Triple<Int, Int, Int>>()
                for ((cellKey, list) in grid) {
                    val gx = cellKey % gridDim; val gy = cellKey / gridDim
                    for (c1 in list) {
                        if (carried[c1].isEmpty() || !cPsm[c1].currentProfile().gattServerEnabled) continue
                        for (dy in -1..1) for (dx in -1..1) {
                            val nx = gx + dx; val ny = gy + dy
                            if (nx !in 0 until gridDim || ny !in 0 until gridDim) continue
                            val peers = grid[ny * gridDim + nx] ?: continue
                            for (c2 in peers) {
                                if (c2 == c1 || !cPsm[c2].currentProfile().gattServerEnabled) continue
                                val ddx = cx[c1] - cx[c2]; val ddy = cy[c1] - cy[c2]
                                if (ddx * ddx + ddy * ddy <= r2 && rng.nextDouble() < config.rxSuccessProb) {
                                    var sentInContact = 0
                                    for ((vid, hop) in carried[c1]) {
                                        if (sentInContact >= config.maxRecordsPerContact) break
                                        if (config.ackPropagationEnabled && ackedGlobally[vid]) continue
                                        if (hop < config.maxHop && !carried[c2].containsKey(vid)) {
                                            pending += Triple(c2, vid, hop + 1)
                                            sentInContact++
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                for ((c2, vid, nextHop) in pending) {
                    if (!carried[c2].containsKey(vid)) totalPeerTransfers++
                    carried[c2].merge(vid, nextHop) { a, b -> minOf(a, b) }
                }
            }

            // 6) İnternet bölgeleri (sunucuya yükleme)
            if (zoneCount > 0) {
                for (i in 0 until activeCarrierCount) {
                    if (!alive[i] || carried[i].isEmpty()) continue
                    var inZone = false
                    for (z in 0 until zoneCount) {
                        val ddx = cx[i] - izx[z]; val ddy = cy[i] - izy[z]
                        if (ddx * ddx + ddy * ddy <= zoneR2) { inZone = true; break }
                    }
                    if (inZone) {
                        for ((vid, _) in carried[i]) {
                            if (deliveredAtMin[vid] < 0) {
                                deliveredAtMin[vid] = nowMin + config.stepMinutes
                            }
                            ackedGlobally[vid] = true
                        }
                        carried[i].clear()
                    }
                }
            }
        }

        val heardCount = heardAtMin.count { it >= 0 }
        val deliveredHours = deliveredAtMin.filter { it >= 0 }.map { it / 60.0 }.sorted()
        val medHours = QuantileMath.quantile(deliveredHours, 0.50)
        val p90Hours = QuantileMath.quantile(deliveredHours, 0.90)
        val deadCount = vBattery.count { it <= 0.0 }

        return SimV2Result(
            seed = seed,
            heardRate = heardCount.toDouble() / config.victimCount,
            deliveredBeforeBatteryDeathRate = deliveredHours.size.toDouble() / config.victimCount,
            deliveredLatenciesHours = deliveredHours,
            medianLatencyHours = medHours,
            p90LatencyHours = p90Hours,
            victimBatteryDeadAtEndRate = deadCount.toDouble() / config.victimCount,
            totalPeerTransfers = totalPeerTransfers,
            floodRejectedCount = floodRejected
        )
    }

    private fun bounce(pos: Double, limit: Double): Double = when {
        pos < 0.0 -> (-pos).coerceIn(0.0, limit)
        pos > limit -> (2.0 * limit - pos).coerceIn(0.0, limit)
        else -> pos
    }
}
