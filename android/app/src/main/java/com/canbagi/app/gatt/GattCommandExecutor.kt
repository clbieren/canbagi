package com.canbagi.app.gatt

import com.canbagi.protocol.CommandPacketCodec
import com.canbagi.protocol.CommandType
import com.canbagi.protocol.CommandVerifyStatus
import com.canbagi.protocol.OfflineCommandVerifier

/**
 * Rapor 5.4 — Android GATT Kurtarici Komut Yurutme Soyutlamasi + Sahte Uygulama.
 *
 * DURUM: KODLANDI (SOYUTLAMA + SAHTE UYGULAMA) — CİHAZ TESTİ BEKLİYOR.
 * Gercek BLE GATT karakteristik yazma + hoparlor/flas/titresim yurutmeleri fiziksel cihaz gerektirir.
 */
interface GattCommandExecutor {
    fun executeVerifiedCommand(commandType: CommandType): Boolean
}

class FakeGattCommandExecutor : GattCommandExecutor {
    val executedCommands = mutableListOf<CommandType>()
    override fun executeVerifiedCommand(commandType: CommandType): Boolean {
        executedCommands += commandType
        return true
    }
}

class GattCommandHandler(
    private val verifier: OfflineCommandVerifier,
    private val executor: GattCommandExecutor
) {
    fun onIncomingGattCommand(
        certBytes: ByteArray,
        cmdBytes: ByteArray,
        nowMonoMs: Long,
        isLastBreathMode: Boolean
    ): CommandVerifyStatus {
        val status = verifier.verify(certBytes, cmdBytes, nowMonoMs, isLastBreathMode)
        if (status == CommandVerifyStatus.ACCEPTED) {
            val decoded = CommandPacketCodec.decodeCommand(cmdBytes)
            executor.executeVerifiedCommand(decoded.commandType)
        }
        return status
    }
}
