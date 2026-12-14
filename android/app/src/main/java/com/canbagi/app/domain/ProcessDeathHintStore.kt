package com.canbagi.app.domain

import java.io.File
import java.util.Properties

enum class ProcessDeathHintCode(val labelTr: String) {
    FIRST_START("Ilk baslatma veya temiz kurulum"),
    CLEAN_STOP("Temiz kapanis"),
    BG_KILLED_NO_FGS("Arka planda FGS yokken sistem oldurdu"),
    BG_KILLED_WITH_FGS("Arka planda FGS varken sistem veya OEM oldurdu"),
    FG_SWIPE_OR_CRASH("On plandayken kaydirildi veya coktu")
}

data class PreviousProcessHint(
    val prevScreenOn: Boolean?,
    val prevInForeground: Boolean?,
    val prevFgsActive: Boolean?,
    val hintCode: ProcessDeathHintCode
) {
    fun formatLine(): String =
        "${hintCode.name} (onceki: ekran=${prevScreenOn ?: "NA"}, onPlan=${prevInForeground ?: "NA"}, fgs=${prevFgsActive ?: "NA"})"
}

/**
 * Faz 13 G4(d) — Süreç açılışında bir önceki sürecin son bilinen durumunu (ekran, ön/arka plan, FGS)
 * küçük bir kalıcı dosyadan okuyup ölüm nedeni ipucu üretir.
 */
class ProcessDeathHintStore(private val stateFile: File) {
    private val lock = Any()

    fun readPreviousHintAndMarkStarting(
        screenOn: Boolean,
        inForeground: Boolean,
        fgsActive: Boolean
    ): PreviousProcessHint = synchronized(lock) {
        val hint = readPreviousHintLocked()
        writeStateLocked(screenOn = screenOn, inForeground = inForeground, fgsActive = fgsActive, cleanStop = false)
        hint
    }

    fun updateState(screenOn: Boolean, inForeground: Boolean, fgsActive: Boolean) {
        synchronized(lock) {
            writeStateLocked(screenOn = screenOn, inForeground = inForeground, fgsActive = fgsActive, cleanStop = false)
        }
    }

    fun markCleanStop(screenOn: Boolean = false, inForeground: Boolean = false, fgsActive: Boolean = false) {
        synchronized(lock) {
            writeStateLocked(screenOn = screenOn, inForeground = inForeground, fgsActive = fgsActive, cleanStop = true)
        }
    }

    private fun readPreviousHintLocked(): PreviousProcessHint {
        if (!stateFile.exists() || stateFile.length() == 0L) {
            return PreviousProcessHint(null, null, null, ProcessDeathHintCode.FIRST_START)
        }
        val props = Properties()
        runCatching { stateFile.inputStream().use { props.load(it) } }.onFailure {
            return PreviousProcessHint(null, null, null, ProcessDeathHintCode.FIRST_START)
        }
        val prevScreen = props.getProperty("screenOn")?.toBooleanStrictOrNull()
        val prevFg = props.getProperty("inForeground")?.toBooleanStrictOrNull()
        val prevFgs = props.getProperty("fgsActive")?.toBooleanStrictOrNull()
        val clean = props.getProperty("cleanStop")?.toBooleanStrictOrNull() ?: false

        val code = when {
            clean -> ProcessDeathHintCode.CLEAN_STOP
            prevFg == true -> ProcessDeathHintCode.FG_SWIPE_OR_CRASH
            prevFgs == true -> ProcessDeathHintCode.BG_KILLED_WITH_FGS
            prevFg == false -> ProcessDeathHintCode.BG_KILLED_NO_FGS
            else -> ProcessDeathHintCode.FIRST_START
        }
        return PreviousProcessHint(prevScreen, prevFg, prevFgs, code)
    }

    private fun writeStateLocked(screenOn: Boolean, inForeground: Boolean, fgsActive: Boolean, cleanStop: Boolean) {
        runCatching {
            stateFile.parentFile?.mkdirs()
            val props = Properties()
            props["screenOn"] = screenOn.toString()
            props["inForeground"] = inForeground.toString()
            props["fgsActive"] = fgsActive.toString()
            props["cleanStop"] = cleanStop.toString()
            stateFile.outputStream().use { props.store(it, "canbagi-process-state") }
        }
    }
}

/**
 * Faz 14.5 — API 30+ ApplicationExitInfo mevcutsa sezgisel BG_KILLED_* yerine gerçek çıkış sebebini öne çıkarır.
 */
object ProcessDeathHintResolver {
    fun resolveEffectiveHint(heuristic: PreviousProcessHint, exitInfoLine: String): String {
        val ctxSuffix = "(onceki: ekran=${heuristic.prevScreenOn ?: "NA"}, onPlan=${heuristic.prevInForeground ?: "NA"}, fgs=${heuristic.prevFgsActive ?: "NA"})"
        val norm = exitInfoLine.trim()
        val authoritativeTokens = listOf("USER_REQUESTED", "CRASH", "ANR", "LOW_MEMORY", "EXCESSIVE_RESOURCE_USAGE", "FREEZER", "INITIALIZATION_FAILURE")
        val matched = authoritativeTokens.firstOrNull { norm.startsWith(it, ignoreCase = true) }
        return if (matched != null) {
            "$matched $ctxSuffix [sezgisel=${heuristic.hintCode.name}]"
        } else {
            heuristic.formatLine()
        }
    }
}
