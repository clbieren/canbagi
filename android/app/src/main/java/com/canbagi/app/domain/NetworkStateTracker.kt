package com.canbagi.app.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Faz 11 G5 — activeNetwork'e ASLA bakmayan, NetworkCallback doğrulamalı ağ takipçisi + 1 sn debounce.
 */
class NetworkStateTracker(
    private val clock: Clock,
    private val scheduleDelayed: (delayMs: Long, action: () -> Unit) -> Unit = { _, act -> act() },
    private val postToMain: (() -> Unit) -> Unit = { it() },
    val debounceMs: Long = 1_000L,
    private val onTransition: (Boolean) -> Unit = {}
) {
    private val lock = Any()
    private val capabilitiesById = LinkedHashMap<Long, Pair<Boolean, Boolean>>()
    private val blockedById = LinkedHashMap<Long, Boolean>()
    private val validatedNetworks = LinkedHashSet<Long>()

    private var generation = 0L
    private val _isOnline = MutableStateFlow(false)
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    fun seedInitialNetwork(networkId: Long, hasInternet: Boolean, isValidated: Boolean, isBlocked: Boolean = false) {
        synchronized(lock) {
            capabilitiesById[networkId] = hasInternet to isValidated
            blockedById[networkId] = isBlocked
            recomputeNetwork(networkId)
            val nowOnline = validatedNetworks.isNotEmpty()
            generation++
            postToMain { _isOnline.value = nowOnline }
        }
    }

    fun onAvailable(networkId: Long) {
        synchronized(lock) {
            if (!capabilitiesById.containsKey(networkId)) {
                capabilitiesById[networkId] = false to false
            }
        }
    }

    fun onCapabilitiesChanged(networkId: Long, hasInternet: Boolean, isValidated: Boolean, isBlocked: Boolean = false) {
        synchronized(lock) {
            capabilitiesById[networkId] = hasInternet to isValidated
            if (!blockedById.containsKey(networkId) || isBlocked) {
                blockedById[networkId] = isBlocked
            }
            recomputeNetwork(networkId)
            scheduleDebouncedPublish()
        }
    }

    fun onBlockedStatusChanged(networkId: Long, blocked: Boolean) {
        synchronized(lock) {
            blockedById[networkId] = blocked
            recomputeNetwork(networkId)
            scheduleDebouncedPublish()
        }
    }

    /**
     * activeNetwork'e KESİNLİKLE bakmaz; yalnızca kendi ağ kümesinden siler.
     */
    fun onLost(networkId: Long) {
        synchronized(lock) {
            validatedNetworks.remove(networkId)
            capabilitiesById.remove(networkId)
            blockedById.remove(networkId)
            scheduleDebouncedPublish()
        }
    }

    fun onUnavailable() {
        synchronized(lock) {
            validatedNetworks.clear()
            capabilitiesById.clear()
            blockedById.clear()
            scheduleDebouncedPublish()
        }
    }

    fun isOnlineNow(): Boolean = synchronized(lock) { validatedNetworks.isNotEmpty() }

    private fun recomputeNetwork(networkId: Long) {
        val (hasInternet, isValidated) = capabilitiesById[networkId] ?: (false to false)
        val blocked = blockedById[networkId] ?: false
        if (hasInternet && isValidated && !blocked) {
            validatedNetworks.add(networkId)
        } else {
            validatedNetworks.remove(networkId)
        }
    }

    private fun scheduleDebouncedPublish() {
        val rawOnline = validatedNetworks.isNotEmpty()
        val myGen = ++generation
        if (debounceMs <= 0L) {
            publishIfChanged(rawOnline)
            return
        }
        scheduleDelayed(debounceMs) {
            val stableOnline: Boolean? = synchronized(lock) {
                if (myGen == generation) validatedNetworks.isNotEmpty() else null
            }
            if (stableOnline != null) {
                publishIfChanged(stableOnline)
            }
        }
    }

    private fun publishIfChanged(nextOnline: Boolean) {
        postToMain {
            if (_isOnline.value != nextOnline) {
                _isOnline.value = nextOnline
                onTransition(nextOnline)
            }
        }
    }
}
