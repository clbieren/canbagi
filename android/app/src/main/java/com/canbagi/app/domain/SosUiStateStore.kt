package com.canbagi.app.domain

import android.content.Context
import com.canbagi.core.SosState

/**
 * Faz 9.1 Görev 7 — Ekran döndürme ve süreç yeniden oluşturmada SOS UI durumunu kalıcı tutan depo.
 */
data class PersistedSosUiSnapshot(
    val sosState: SosState = SosState.IDLE,
    val peopleCount: Int = 1,
    val protectionModeActive: Boolean = false,
    val statusNote: String = "Hazır",
    val locationStatusNote: String = ""
)

interface SosUiStateStore {
    fun load(): PersistedSosUiSnapshot
    fun save(state: VictimSosUiState)
}

class InMemorySosUiStateStore(
    private var snapshot: PersistedSosUiSnapshot = PersistedSosUiSnapshot()
) : SosUiStateStore {
    override fun load(): PersistedSosUiSnapshot = snapshot
    override fun save(state: VictimSosUiState) {
        snapshot = PersistedSosUiSnapshot(
            sosState = state.sosState,
            peopleCount = state.peopleCount,
            protectionModeActive = state.protectionModeActive,
            statusNote = state.statusNote,
            locationStatusNote = state.locationStatusNote
        )
    }
}

class SharedPrefsSosUiStateStore(context: Context) : SosUiStateStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): PersistedSosUiSnapshot {
        val stateName = prefs.getString(KEY_SOS_STATE, SosState.IDLE.name) ?: SosState.IDLE.name
        val parsedState = runCatching { SosState.valueOf(stateName) }.getOrDefault(SosState.IDLE)
        return PersistedSosUiSnapshot(
            sosState = parsedState,
            peopleCount = prefs.getInt(KEY_PEOPLE_COUNT, 1).coerceIn(1, 14),
            protectionModeActive = prefs.getBoolean(KEY_PROTECTION_ACTIVE, false),
            statusNote = prefs.getString(KEY_STATUS_NOTE, "Hazır") ?: "Hazır",
            locationStatusNote = prefs.getString(KEY_LOC_NOTE, "") ?: ""
        )
    }

    override fun save(state: VictimSosUiState) {
        prefs.edit()
            .putString(KEY_SOS_STATE, state.sosState.name)
            .putInt(KEY_PEOPLE_COUNT, state.peopleCount)
            .putBoolean(KEY_PROTECTION_ACTIVE, state.protectionModeActive)
            .putString(KEY_STATUS_NOTE, state.statusNote)
            .putString(KEY_LOC_NOTE, state.locationStatusNote)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "canbagi_sos_ui_state"
        private const val KEY_SOS_STATE = "sos_state"
        private const val KEY_PEOPLE_COUNT = "people_count"
        private const val KEY_PROTECTION_ACTIVE = "protection_active"
        private const val KEY_STATUS_NOTE = "status_note"
        private const val KEY_LOC_NOTE = "loc_note"
    }
}
