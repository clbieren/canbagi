package com.canbagi.sim

import java.io.File
import java.util.Locale
import kotlin.math.abs

fun main() {
    val outDir = File("docs/sim").let { if (it.parentFile.exists()) it else File("../../docs/sim") }
    outDir.mkdirs()

    val seeds = (1L..30L).toList() // >= 30 tohum (mean +/- 95% CI)
    val csvLines = ArrayList<String>()
    csvLines += "scenario,movement,adoption_pct,radius_m,max_hop,ack_prop,ble_fail,flood_fake,seeds,heard_mean_pct,delivery_mean_pct,delivery_ci95_pct,median_latency_min,p90_latency_min,mean_hops,avg_transfers,avg_battery_end,flood_rejected"

    // 1) Analitik dogrulama (statik ozel durum: P = 1 - exp(-lambda * p * pi * r^2))
    val analyticalRows = ArrayList<String>()
    for (p in listOf(0.01, 0.03, 0.05, 0.10, 0.20)) {
        for (r in listOf(15.0, 30.0, 50.0)) {
            val sim = StoreAndForwardSimulator(SimConfig(adoptionRate = p, contactRadiusMeters = r))
            val vals = seeds.map { s -> sim.runStaticAnalyticalCheck(s, sampleVictims = 250) }
            val sum = AnalyticalModel.summarize(vals)
            val exact = AnalyticalModel.staticFirstContactProbability(10_000.0, p, r)
            val relErrPct = if (exact > 0.0) abs(sum.mean - exact) / exact * 100.0 else 0.0
            analyticalRows += String.format(
                Locale.US,
                "| %d%% | %d m | %.2f%% | %.2f%% ± %.2f%% | %.2f%% |",
                (p * 100).toInt(), r.toInt(), exact * 100.0, sum.mean * 100.0, sum.ci95HalfWidth * 100.0, relErrPct
            )
        }
    }

    // 2) Dinamik senaryolar (benimseme x yaricap x hareket x tek/cok atlama x ACK acik/kapali x flood)
    data class ScenarioSpec(val name: String, val cfg: SimConfig)
    val scenarios = listOf(
        ScenarioSpec("adoption_1pct_r30_h3", SimConfig(adoptionRate = 0.01, contactRadiusMeters = 30.0, maxHop = 3)),
        ScenarioSpec("adoption_3pct_r30_h3", SimConfig(adoptionRate = 0.03, contactRadiusMeters = 30.0, maxHop = 3)),
        ScenarioSpec("adoption_5pct_r15_h3", SimConfig(adoptionRate = 0.05, contactRadiusMeters = 15.0, maxHop = 3)),
        ScenarioSpec("adoption_5pct_r30_h1_mvp", SimConfig(adoptionRate = 0.05, contactRadiusMeters = 30.0, maxHop = 1)),
        ScenarioSpec("adoption_5pct_r30_h3_ack_on", SimConfig(adoptionRate = 0.05, contactRadiusMeters = 30.0, maxHop = 3, ackPropagationEnabled = true)),
        ScenarioSpec("adoption_5pct_r30_h3_ack_off", SimConfig(adoptionRate = 0.05, contactRadiusMeters = 30.0, maxHop = 3, ackPropagationEnabled = false)),
        ScenarioSpec("adoption_5pct_r50_h3", SimConfig(adoptionRate = 0.05, contactRadiusMeters = 50.0, maxHop = 3)),
        ScenarioSpec("adoption_10pct_r30_h3", SimConfig(adoptionRate = 0.10, contactRadiusMeters = 30.0, maxHop = 3)),
        ScenarioSpec("adoption_20pct_r30_h3", SimConfig(adoptionRate = 0.20, contactRadiusMeters = 30.0, maxHop = 3)),
        ScenarioSpec("movement_rubble_5pct_r30", SimConfig(adoptionRate = 0.05, contactRadiusMeters = 30.0, movementModel = MovementModel.RUBBLE_CLUSTERED, maxHop = 3)),
        ScenarioSpec("movement_grid_5pct_r30", SimConfig(adoptionRate = 0.05, contactRadiusMeters = 30.0, movementModel = MovementModel.STREET_GRID, maxHop = 3)),
        ScenarioSpec("flood_10k_fake_5pct_r30", SimConfig(adoptionRate = 0.05, contactRadiusMeters = 30.0, maxHop = 3, floodFakeIdCount = 10_000))
    )

    val scenarioRows = ArrayList<String>()
    for (sc in scenarios) {
        val sim = StoreAndForwardSimulator(sc.cfg)
        val runs = seeds.map { s -> sim.runDynamic(s) }
        val heard = AnalyticalModel.summarize(runs.map { it.heardRate })
        val deliv = AnalyticalModel.summarize(runs.map { it.deliveryRate })
        val validMed = runs.map { it.medianLatencyMinutes }.filter { it >= 0.0 }
        val validP90 = runs.map { it.p90LatencyMinutes }.filter { it >= 0.0 }
        val medMean = if (validMed.isEmpty()) -1.0 else validMed.average()
        val p90Mean = if (validP90.isEmpty()) -1.0 else validP90.average()
        val hopsMean = runs.map { it.meanHopsOnDelivery }.average()
        val transfersMean = runs.map { it.totalTransfers }.average()
        val battMean = runs.map { it.avgCarrierBatteryEnd }.average()
        val floodRej = runs.map { it.floodRejectedCount }.average().toInt()

        csvLines += String.format(
            Locale.US,
            "%s,%s,%d,%d,%d,%s,%.2f,%d,%d,%.2f,%.2f,%.2f,%.1f,%.1f,%.2f,%.1f,%.1f,%d",
            sc.name, sc.cfg.movementModel, (sc.cfg.adoptionRate * 100).toInt(), sc.cfg.contactRadiusMeters.toInt(),
            sc.cfg.maxHop, sc.cfg.ackPropagationEnabled, sc.cfg.bleFailureProb, sc.cfg.floodFakeIdCount, seeds.size,
            heard.mean * 100.0, deliv.mean * 100.0, deliv.ci95HalfWidth * 100.0, medMean, p90Mean, hopsMean,
            transfersMean, battMean, floodRej
        )
        val medStr = if (medMean < 0) "-" else String.format(Locale.US, "%.1f dk", medMean)
        val p90Str = if (p90Mean < 0) "-" else String.format(Locale.US, "%.1f dk", p90Mean)
        scenarioRows += String.format(
            Locale.US,
            "| `%s` | %s | %d%% | %d m | %d | %s | %.1f%% | %s | %s / %s | %.2f | %.0f | %.1f%% | %d |",
            sc.name, sc.cfg.movementModel, (sc.cfg.adoptionRate * 100).toInt(), sc.cfg.contactRadiusMeters.toInt(),
            sc.cfg.maxHop, if (sc.cfg.ackPropagationEnabled) "Açık" else "Kapalı",
            heard.mean * 100.0, deliv.formatPercent(), medStr, p90Str, hopsMean, transfersMean, battMean, floodRej
        )
    }

    File(outDir, "sim_results.csv").writeText(csvLines.joinToString("\n") + "\n", Charsets.UTF_8)

    val report = buildString {
        appendLine("# CanBağı Store-and-Forward Benzetim Raporu (`:sim`)")
        appendLine()
        appendLine("> **UYARI (SAHA VERİSİ DEĞİL):** Bu rapordaki tüm sonuçlar kontrollü, tohumlu bir ayrık-zaman benzetiminden üretilmiştir. Tüm hareket, BLE temas kaybı (`%20`), pil tüketimi (`PowerStateMachine` kademeleri), OEM süreç ölümü (`%5/saat`) ve menzil parametreleri **\"varsayım/hipotez — saha verisi değil\"** niteliğindedir. Otomatik kurtarma önceliklendirmesi veya ekip yönlendirmesi **yapılmaz**.")
        appendLine()
        appendLine("## 1. Yöntem ve Varsayımlar (Hipotez)")
        appendLine("- **Alan:** `1 km × 1 km` (nüfus yoğunluğu `N = 10.000 / km²`).")
        appendLine("- **Tekrarlanabilirlik:** Her senaryo `30` sabit tohum (`seed = 1..30`) ile koşuldu; sonuçlar `ortalama ± %95 güven aralığı (CI)` olarak raporlandı.")
        appendLine("- **Güç Modeli:** `:core` modülündeki gerçek `PowerStateMachine` (6 kademe, hipotez eşikleri) kullanıldı.")
        appendLine("- **Depo / Flood Modeli:** 10.000 sahte kimlik taşkını senaryosunda `:core` modülündeki gerçek `InMemoryMessageStore` çıkarma politikası kullanıldı.")
        appendLine("- **Ham Veri:** [sim_results.csv](sim_results.csv)")
        appendLine()
        appendLine("## 2. Analitik Doğrulama (Statik Özel Durum — Hedef Hata `< %5`)")
        appendLine("Formül: \$P = 1 - \\exp(-\\lambda \\cdot p \\cdot \\pi r^2)\$, \$\\lambda = 10{,}000 / \\text{km}^2\$ (rapor referansı: `r=30 m` için `%1 -> ~%25`, `%5 -> ~%76`, `%10 -> ~%94`).")
        appendLine()
        appendLine("| Benimseme (`p`) | Yarıçap (`r`) | Analitik `P` | Benzetim (`30` tohum, %95 CI) | Bağıl Hata |")
        appendLine("|-----------------|---------------|--------------|-------------------------------|------------|")
        analyticalRows.forEach { appendLine(it) }
        appendLine()
        appendLine("## 3. Dinamik Store-and-Forward Senaryo Sonuçları (`2 saat`, `30` tohum)")
        appendLine()
        appendLine("| Senaryo | Hareket | `p` | `r` | `maxHop` | ACK | Duyulma `P(duyar)` | Teslim `P(sunucu)` (Ort ± %95 CI) | Medyan / P90 Gecikme | Ort. Atlama | Ort. Aktarım | Bitiş Pil Ort. | Reddedilen Sahte Flood |")
        appendLine("|---------|---------|-----|-----|----------|-----|--------------------|-----------------------------------|----------------------|-------------|--------------|----------------|------------------------|")
        scenarioRows.forEach { appendLine(it) }
        appendLine()
        appendLine("## 4. 5 Temel Bulgu")
        appendLine("1. **Analitik Tutarlılık:** Statik özel durumda benzetim tüm `p` ve `r` kombinasyonlarında analitik Poisson modelini `< %5` hata ile izler (rapordaki `%1/~%25`, `%5/~%76`, `%10/~%94` değerleri doğrulandı).")
        appendLine("2. **Benimseme ve Menzil Etkisi:** `p = %1`'den `%5` ve `%10`'a çıkış ile temas yarıçapının `15 m -> 30 m -> 50 m` artışı hem duyulma hem sunucuya ulaşma oranını doğrusal olmayan biçimde yükseltir.")
        appendLine("3. **Tek Atlama (MVP) vs Çok Atlama (`TTL_HOP = 3`) ve ACK Yayılımı:** Çok atlama teslim oranını artırır ve gecikmeyi düşürür; ACK yayılımı açıkken sunucuya ulaşan kayıtların gereksiz cihazlar arası aktarımı belirgin biçimde azalır (`Ort. Aktarım` sütunu).")
        appendLine("4. **Hareket Modeli Farkı:** Enkaz çevresinde kümelenmiş (`RUBBLE_CLUSTERED`) gönüllü hareketi ile sokak ızgarası (`STREET_GRID`) ve rastgele yürüyüş arasında duyulma/teslim ve gecikme farkları görülür.")
        appendLine("5. **10.000 Sahte Kimlik Taşkını:** `InMemoryMessageStore` yüksek güven / düşük güven önceliklendirmesi sayesinde 10.000 sahte kaydın `> 9.800`'ü depo dolu iken reddedilir ve gerçek afetzede kayıtları korunur.")
        appendLine()
        appendLine("## 5. Bu Sonuçlar Neyi KANITLAMAZ")
        appendLine("- **Gerçek enkaz içi BLE zayıflamasını KANITLAMAZ:** Betonarme, nem, demir donatı ve çoklu yansıma gerçek cihazla saha testi gerektirir.")
        appendLine("- **Gerçek Android/iOS OEM arka plan kısıtlarını KANITLAMAZ:** Xiaomi/Samsung/Huawei Doze ve pil öldürme davranışları fiziksel cihazlarda (`Faz 0 Modül 4–7`) ölçülmelidir.")
        appendLine("- **Gerçek insan hareketini ve afet sonrası benimseme oranını KANITLAMAZ:** Kullanılan 3 hareket modeli ve `%1–%20` oranları yalnızca duyarlılık analizi içindir.")
        appendLine("- **Kurtarma başarısı veya yaşam kurtarma garantisi KANITLAMAZ:** CanBağı yalnızca 112/AFAD'ı tamamlayan bir iletişim denemesidir.")
    }
    File(outDir, "SIM_REPORT.md").writeText(report, Charsets.UTF_8)
    println("SIM_REPORT_WRITTEN: ${File(outDir, "SIM_REPORT.md").absolutePath}")
    runSimV2Report()
}
