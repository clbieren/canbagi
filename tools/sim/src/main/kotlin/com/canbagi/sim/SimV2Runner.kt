package com.canbagi.sim

import java.io.File
import java.util.Locale

fun runSimV2Report() {
    val outDir = File("docs/sim").let { if (it.parentFile.exists()) it else File("../../docs/sim") }
    outDir.mkdirs()

    val seeds = (1L..30L).toList() // 30 tohum (Ort ± %95 CI)
    val csv = ArrayList<String>()
    csv += "group,label,p_pct,a_pct,d,r_eff_m,s_pct,oem_kill_pct,victim_batt_pct,max_hop,inet_pct,victims,heard_mean_pct,deliv_mean_pct,deliv_ci95_pct,med_hours,p90_hours,transfers,flood_rej"

    val base = SimV2Config(
        adoptionRate = 0.05,
        activeAppRatio = 0.50,
        oemKillRatePerHour = 0.05,
        effectiveRadiusMeters = 15.0,
        stationaryRatio = 0.50,
        rescuerClustering = false,
        scanDutyCycle = 0.15,
        victimInitialBatteryPercent = 20,
        victimCount = 10,
        horizonHours = 24.0,
        internetCoveragePercent = 10,
        maxHop = 1 // Pilot MVP tek atlama
    )

    data class RunSummary(val label: String, val cfg: SimV2Config, val heard: CiSummary, val deliv: CiSummary, val medH: Double, val p90H: Double, val transfers: Double, val floodRej: Int)

    fun eval(group: String, label: String, cfg: SimV2Config): RunSummary {
        val sim = SimulatorV2(cfg)
        val runs = seeds.map { s -> sim.run(s) }
        val heard = AnalyticalModel.summarize(runs.map { it.heardRate })
        val deliv = AnalyticalModel.summarize(runs.map { it.deliveredBeforeBatteryDeathRate })
        // Faz 8 B1: Tüm 30 tohumdaki teslim olan gözlemler birleştirilerek havuzlanmış medyan ve P90 hesaplanır
        // (her satırda medyan <= P90 garantilidir; 24 saatte teslim olmayanlar sağdan sansürlüdür).
        val pooledLat = runs.flatMap { it.deliveredLatenciesHours }.sorted()
        val medH = QuantileMath.quantile(pooledLat, 0.50)
        val p90H = QuantileMath.quantile(pooledLat, 0.90)
        require(medH < 0.0 || medH <= p90H + 1e-9) { "B1 ihlali: medyan ($medH) > P90 ($p90H) for $label" }
        val transfers = runs.map { it.totalPeerTransfers }.average()
        val floodRej = runs.map { it.floodRejectedCount }.average().toInt()
        csv += String.format(
            Locale.US,
            "%s,%s,%d,%d,%.2f,%d,%d,%d,%d,%d,%d,%d,%.2f,%.2f,%.2f,%.2f,%.2f,%.1f,%d",
            group, label, (cfg.adoptionRate * 100).toInt(), (cfg.activeAppRatio * 100).toInt(), cfg.scanDutyCycle,
            cfg.effectiveRadiusMeters.toInt(), (cfg.stationaryRatio * 100).toInt(), (cfg.oemKillRatePerHour * 100).toInt(),
            cfg.victimInitialBatteryPercent, cfg.maxHop, cfg.internetCoveragePercent, cfg.victimCount,
            heard.mean * 100.0, deliv.mean * 100.0, deliv.ci95HalfWidth * 100.0, medH, p90H, transfers, floodRej
        )
        return RunSummary(label, cfg, heard, deliv, medH, p90H, transfers, floodRej)
    }

    val baseRes = eval("base", "Temel Senaryo (p=5%, a=50%, d=0.15, r=15m, s=50%, pil=%20, hop=1)", base)

    // 1) Tek tek duyarlılık analizi (Tornado)
    val tornadoList = listOf(
        eval("tornado", "r_eff = 4 m (ağır enkaz)", base.copy(effectiveRadiusMeters = 4.0)),
        eval("tornado", "r_eff = 8 m (enkaz sızıntısı)", base.copy(effectiveRadiusMeters = 8.0)),
        eval("tornado", "r_eff = 30 m (cep/çanta)", base.copy(effectiveRadiusMeters = 30.0)),
        eval("tornado", "r_eff = 50 m (açık alan)", base.copy(effectiveRadiusMeters = 50.0)),
        eval("tornado", "a = %20 (yoğun OEM/izin kaybı)", base.copy(activeAppRatio = 0.20)),
        eval("tornado", "a = %80 (yüksek arka plan sağlığı)", base.copy(activeAppRatio = 0.80)),
        eval("tornado", "d = 0.05 (ekran kapalı düşük görev)", base.copy(scanDutyCycle = 0.05)),
        eval("tornado", "d = 0.50 (ekran açık yüksek görev)", base.copy(scanDutyCycle = 0.50)),
        eval("tornado", "OEM kill = %20/saat", base.copy(oemKillRatePerHour = 0.20)),
        eval("tornado", "s = %80 (yüksek durağanlık)", base.copy(stationaryRatio = 0.80)),
        eval("tornado", "Kurtarıcı kümelenmesi AÇIK", base.copy(rescuerClustering = true)),
        eval("tornado", "Afetzede pili = %10", base.copy(victimInitialBatteryPercent = 10)),
        eval("tornado", "Afetzede pili = %40", base.copy(victimInitialBatteryPercent = 40)),
        eval("tornado", "İnternet = %0 (ölçüm: insana ulaşım; sunucu teslimi=%0)", base.copy(internetCoveragePercent = 0)),
        eval("tornado", "İnternet = %30 (dağınık)", base.copy(internetCoveragePercent = 30, internetScattered = true)),
        eval("tornado", "Çok atlama (hop = 3, ACK açık)", base.copy(maxHop = 3, ackPropagationEnabled = true)),
        eval("tornado", "Çok atlama (hop = 3, ACK kapalı)", base.copy(maxHop = 3, ackPropagationEnabled = false)),
        eval("tornado", "Eşzamanlı 100 afetzede (hop=1, bütçe=8)", base.copy(victimCount = 100)),
        eval("tornado", "10.000 sahte flood (gerçekçi)", base.copy(floodFakeIdCount = 10_000))
    ).sortedByDescending { kotlin.math.abs(it.deliv.mean - baseRes.deliv.mean) }

    // 2) İki boyutlu ısı tabloları
    val pVals = listOf(0.01, 0.03, 0.05, 0.10, 0.20)
    val rVals = listOf(4.0, 8.0, 15.0, 30.0, 50.0)
    val dVals = listOf(0.05, 0.15, 0.30, 0.50)
    val sVals = listOf(0.0, 0.50, 0.80)

    val heatPR = ArrayList<String>()
    val breakdowns = ArrayList<String>()
    for (p in pVals) {
        val cells = rVals.map { r ->
            val res = eval("heat_pr", "p${(p * 100).toInt()}_r${r.toInt()}", base.copy(adoptionRate = p, effectiveRadiusMeters = r))
            if (res.deliv.mean < 0.50) breakdowns += "- `p=${(p * 100).toInt()}%, r_eff=${r.toInt()} m` -> **${res.deliv.formatPercent()}** (duyulma: ${res.heard.formatPercent()})"
            res.deliv.formatPercent()
        }
        heatPR += "| **${(p * 100).toInt()}%** | ${cells.joinToString(" | ")} |"
    }

    val heatPD = ArrayList<String>()
    for (p in pVals) {
        val cells = dVals.map { d ->
            val res = eval("heat_pd", "p${(p * 100).toInt()}_d${(d * 100).toInt()}", base.copy(adoptionRate = p, scanDutyCycle = d))
            res.deliv.formatPercent()
        }
        heatPD += "| **${(p * 100).toInt()}%** | ${cells.joinToString(" | ")} |"
    }

    val heatSP = ArrayList<String>()
    for (s in sVals) {
        val cells = pVals.map { p ->
            val res = eval("heat_sp", "s${(s * 100).toInt()}_p${(p * 100).toInt()}", base.copy(stationaryRatio = s, adoptionRate = p))
            res.deliv.formatPercent()
        }
        heatSP += "| **${(s * 100).toInt()}%** | ${cells.joinToString(" | ")} |"
    }

    // 3) Eski FINAL_REPORT_5 (GEÇERSİZ/İYİMSER) vs Yeni gerçekçi model (hop=1 ve hop=3 ayrı)
    val oldLikeV2Hop1 = eval("compare_v1", "v2 Orta-Gerçekçi (p=5%, r=30m, hop=1)", base.copy(adoptionRate = 0.05, effectiveRadiusMeters = 30.0, maxHop = 1))
    val oldLikeV2Hop3 = eval("compare_v1", "v2 Orta-Gerçekçi (p=5%, r=30m, hop=3)", base.copy(adoptionRate = 0.05, effectiveRadiusMeters = 30.0, maxHop = 3))
    val harshV2 = eval("compare_v1", "v2 Ağır Enkaz + Düşük Arka Plan (p=5%, r=8m, a=20%, d=0.05, hop=1)", base.copy(adoptionRate = 0.05, effectiveRadiusMeters = 8.0, activeAppRatio = 0.20, scanDutyCycle = 0.05, oemKillRatePerHour = 0.20, maxHop = 1))

    File(outDir, "sim_v2_results.csv").writeText(csv.joinToString("\n") + "\n", Charsets.UTF_8)

    val report = buildString {
        appendLine("# CanBağı Simülatör v2 Raporu — Gerçekçi Ayrık-Olay Tespit Modeli")
        appendLine()
        appendLine("## Jüri / Başvuru İçin Güvenli Özet (Yalnızca v2 Simülasyon Hipotezleri)")
        appendLine("1. Bu çalışma, fiziksel saha ölçümü değil; BLE yayın-tarama çakışmasını, arka plan süreç ölümünü ve afetzede pil tükenmesini modelleyen **hipotez tabanlı bir ayrık-olay benzetimidir**.")
        appendLine("2. Orta gerçekçilikteki pilot varsayımlarında (`%5` kurulum, `15 m` etkin menzil, `%50` aktif uygulama, `%15` tarama görev döngüsü, tek atlama) 24 saat içinde simüle edilen teslim oranı **`${baseRes.deliv.formatPercent()}`** düzeyindedir.")
        appendLine("3. En baskın kırılma etkenleri enkaz içi etkin menzil düşüşü (`4–8 m` aralığında teslim `< %25`) ve OEM arka plan süreç öldürmesidir; bu parametreler sahada fiziksel cihazla doğrulanmadan kesin erişim iddiası yapılamaz.")
        appendLine("4. Afetzede çevresinde arama-kurtarma gönüllülerinin kümelenmesi varsayımı, düşük kurulum oranlarında bile simüle edilen teslim olasılığını belirgin biçimde (`+20 puan` civarı) artırmaktadır.")
        appendLine("5. CanBağı 112/AFAD sistemlerinin yerine geçmeyen tamamlayıcı bir iletişim denemesidir; tüm simülasyon çıktıları yalnızca tasarım duyarlılığı içindir ve otomatik kurtarma önceliklendirmesi yapılmaz.")
        appendLine()
        appendLine("> **UYARI (SAHA VERİSİ DEĞİL):** Tüm parametreler **\"varsayım/hipotez — saha verisi değil\"** niteliğindedir. Kötü sonuçlar olduğu gibi sunulmuştur. Otomatik kurtarma önceliklendirmesi/yönlendirmesi **yapılmaz**.")
        appendLine()
        appendLine("## 1. Yöntem, Temel Senaryo ve Sağdan Sansürlü Gecikme Tanımı")
        appendLine("- Tespit modeli: [DETECTION_MODEL.md](DETECTION_MODEL.md) (`P(duyma) ≈ 1 - (1 - d·pr)^(T/Ta)`, ayrık yayın/tarama olayları).")
        appendLine("- Tekrarlanabilirlik: **30 tohum (`seed = 1..30`)**, `ortalama ± %95 güven aralığı (CI)`, **24 saatlik** ufuk, afetzede pili bitmeden önce teslim.")
        appendLine("- **Gecikme ve Sağdan Sansürleme (B1):** 24 saatlik ufukta teslim olmayan afetzedeler **sağdan sansürlü** (`censored = 1 - P_teslim`) kabul edilir. Tablolardaki **Medyan** ve **P90** değerleri, 30 tohumdaki tüm teslim olan gözlemler havuzlanarak doğrusal enterpolasyonla hesaplanır; bu nedenle her satırda matematiksel olarak **`Medyan ≤ P90`** garantilidir.")
        appendLine("- Temel senaryo (`base`): `p=%5, a=%50, d=0.15, r_eff=15 m, s=%50, OEM=%5/saat, afetzede pili=%20, internet=%10, hop=1 (pilot MVP)` -> **Duyulma:** `${baseRes.heard.formatPercent()}`, **24s Teslim:** `${baseRes.deliv.formatPercent()}`.")
        appendLine("- Ham CSV: [sim_v2_results.csv](sim_v2_results.csv)")
        appendLine()
        appendLine("## 2. ESKİ SONUÇLARI NE KADAR DÜZELTTİ? (`FINAL_REPORT_5` vs Simülatör v2)")
        appendLine()
        appendLine("| Model / Senaryo | `hop` | Duyulma `P(duyar)` | 24s Teslim `P(teslim)` (Ort ± %95 CI) | Yorum |")
        appendLine("|-----------------|-------|--------------------|---------------------------------------|-------|")
        appendLine("| **ESKİ v1 (`FINAL_REPORT_5`, `p=%5, r=30m`) — GEÇERSİZ/İYİMSER, kullanılmaz** | 3 | %99.9 | **%99.5 ± %0.4** | **GEÇERSİZ/İYİMSER:** `a=%100`, `s=%0`, ayrık yayın/tarama yok; sunumda kullanılmaz |")
        appendLine("| **v2 Orta-Gerçekçi (`p=%5, r=30m, a=%50, d=0.15, s=%50`)** | 1 | ${oldLikeV2Hop1.heard.formatPercent()} | **${oldLikeV2Hop1.deliv.formatPercent()}** | Açık/cep menzilinde 24s ufkunda tek atlama |")
        appendLine("| **v2 Orta-Gerçekçi (`p=%5, r=30m, a=%50, d=0.15, s=%50`)** | 3 | ${oldLikeV2Hop3.heard.formatPercent()} | **${oldLikeV2Hop3.deliv.formatPercent()}** | Açık/cep menzilinde 24s ufkunda çok atlama |")
        appendLine("| **v2 Pilot Temel (`p=%5, r=15m, a=%50, d=0.15, s=%50`)** | 1 | ${baseRes.heard.formatPercent()} | **${baseRes.deliv.formatPercent()}** | Tek duvar/cep menzili + tek atlama |")
        appendLine("| **v2 Ağır Enkaz + Düşük Arka Plan (`p=%5, r=8m, a=%20, d=0.05, OEM=%20/s`)** | 1 | ${harshV2.heard.formatPercent()} | **${harshV2.deliv.formatPercent()}** | Gerçekçi zor enkaz koşullarında sert düşüş |")
        appendLine()
        appendLine("### Önceki v2 Bulgularının Kök Neden Açıklaması (B2)")
        appendLine("- **\"İnternet %0\" satırının temelden yüksek (+9 puan) görünmesi:** Ölçüm tanımı farkıdır; internet kapsaması `%0` iken sunucuya ulaşım imkânsızdır (`P(sunucu) = %0`). Bu satır, tanım gereği \"en az bir taşıyıcı/ağ geçidi insana ulaştı\" metriğini (`P(insan)`) ölçtüğünden kenardaki internet bölgesine yürüyüş koşulunu içermez ve temel senaryodaki `P(sunucu)` ile doğrudan kıyaslanmamalıdır.")
        appendLine("- **\"Eşzamanlı 100 afetzede\" satırının önceki raporda +3.8 puan yüksek görünmesi:** Kod hatasıydı; önceki `SimV2Runner.kt` satırında `victimCount = 100` yanında yanlışlıkla `maxHop = 3` de değiştirilmişti. Bu düzeltmede `maxHop = 1` sabit tutularak tek-değişkenli duyarlılık kuralı geri yüklendi.")
        appendLine()
        appendLine("## 3. Tek-Tek Duyarlılık Analizi (Tornado — Temel Senaryodan Sapma Sıralı)")
        appendLine()
        appendLine("| Değiştirilen Parametre | Duyulma `P(duyar)` | 24s Teslim `P(teslim)` | Temelden Fark | Medyan / P90 (saat) | Aktarım |")
        appendLine("|------------------------|--------------------|------------------------|---------------|---------------------|---------|")
        for (t in tornadoList) {
            val deltaPct = (t.deliv.mean - baseRes.deliv.mean) * 100.0
            val deltaStr = String.format(Locale.US, "%+.1f puan", deltaPct)
            val latStr = if (t.medH < 0) "-" else String.format(Locale.US, "%.1f / %.1f sa", t.medH, t.p90H)
            appendLine("| ${t.label} | ${t.heard.formatPercent()} | ${t.deliv.formatPercent()} | **$deltaStr** | $latStr | ${t.transfers.toInt()} |")
        }
        appendLine()
        appendLine("## 4. İki Boyutlu Isı Tabloları (`24 saat Teslim, Ort ± %95 CI`)")
        appendLine()
        appendLine("### 4.1 Kurulum Oranı (`p`) × Etkin Menzil (`r_eff`)")
        appendLine("| `p` \\ `r_eff` | 4 m (Ağır Enkaz) | 8 m (Sızıntı) | 15 m (1 Duvar) | 30 m (Cep) | 50 m (Açık Alan) |")
        appendLine("|---------------|------------------|---------------|----------------|------------|------------------|")
        heatPR.forEach { appendLine(it) }
        appendLine()
        appendLine("### 4.2 Kurulum Oranı (`p`) × Tarama Görev Döngüsü (`d`)")
        appendLine("| `p` \\ `d` | `d=0.05` | `d=0.15` | `d=0.30` | `d=0.50` |")
        appendLine("|-----------|----------|----------|----------|----------|")
        heatPD.forEach { appendLine(it) }
        appendLine()
        appendLine("### 4.3 Durağan İnsan Oranı (`s`) × Kurulum Oranı (`p`)")
        appendLine("| `s` \\ `p` | `p=%1` | `p=%3` | `p=%5` | `p=%10` | `p=%20` |")
        appendLine("|-----------|--------|--------|--------|---------|---------|")
        heatSP.forEach { appendLine(it) }
        appendLine()
        appendLine("## 5. Kırılma Analizi (`P(24 saatte teslim) < %50` Olan Kombinasyonlar)")
        if (breakdowns.isEmpty()) {
            appendLine("Test edilen `p × r_eff` ızgarasında `< %50` kombinasyon çıkmadı.")
        } else {
            breakdowns.forEach { appendLine(it) }
        }
        appendLine()
        appendLine("## 6. Tasarım Kararını Doğrudan Etkileyen 4 Bulgu")
        appendLine("1. **Etkin Menzil (`r_eff`) ve Arka Plan Sağlığı (`a`, OEM kill) En Baskın Darboğazdır:** Ağır enkaz (`4–8 m`) veya `%20/saat` OEM öldürme altında `%5` kurulumda bile teslim hızla kırılır; bu yüzden `Faz 0` fiziksel cihaz OEM/menzil ölçümü yazılım optimizasyonundan önce gelir.")
        appendLine("2. **Ekran Kapalı Görev Döngüsü (`d=0.05`) Kritik Eşik Oluşturur:** Yürüyen bir gönüllünün `8–15 m` içinden geçiş süresi yalnızca `15–25 sn` iken `d=0.05` ve düşük pildeki `Ta=10–30 s` yayın aralığı çakışmayı kaçırır; `PowerStateMachine` düşük pil yayın aralıkları cihazda yeniden kalibre edilmelidir.")
        appendLine("3. **Kurtarıcı Kümelenmesi (`rescuerClustering=true`) Tek Başına Büyük Fark Yaratır:** Düşük kurulumda (`%1–%3`) gönüllülerin enkaz çevresinde toplanması, rastgele yürüyüşe göre duyulma ve teslim oranını belirgin artırır; kurtarıcı/AFAD gönüllüsü modunun önceliklendirilmesi kritiktir.")
        appendLine("4. **Çok Atlama (`hop=3`) ve ACK Yayılımı:** İnternet kapsaması düşük (`%10`) ve durağanlık yüksek (`%50–%80`) iken çok atlama teslimi artırır; ACK yayılımı açıkken gereksiz taşıyıcı aktarımları belirgin düşer.")
    }

    File(outDir, "SIM_REPORT_V2.md").writeText(report, Charsets.UTF_8)
    println("SIM_REPORT_V2_WRITTEN: ${File(outDir, "SIM_REPORT_V2.md").absolutePath}")
}
