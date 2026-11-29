package com.canbagi.app.platform

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import com.canbagi.app.domain.BluetoothAdapterState
import com.canbagi.app.domain.BluetoothStateRecoveryManager

/**
 * Faz 9.5 G2 — BluetoothAdapter.ACTION_STATE_CHANGED ve uçak modu dinleyicisi (CİHAZ TESTİ BEKLİYOR).
 */
class AndroidBluetoothStateMonitor(
    private val context: Context,
    private val manager: BluetoothStateRecoveryManager
) {
    private var registered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                        BluetoothAdapter.STATE_OFF -> BluetoothAdapterState.OFF
                        BluetoothAdapter.STATE_TURNING_OFF -> BluetoothAdapterState.TURNING_OFF
                        BluetoothAdapter.STATE_ON -> BluetoothAdapterState.ON
                        BluetoothAdapter.STATE_TURNING_ON -> BluetoothAdapterState.TURNING_ON
                        else -> return
                    }
                    manager.onBluetoothStateChanged(state)
                }
                Intent.ACTION_AIRPLANE_MODE_CHANGED -> {
                    val airplaneOn = Settings.Global.getInt(
                        context.contentResolver,
                        Settings.Global.AIRPLANE_MODE_ON,
                        0
                    ) != 0
                    val btMgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                    val btOn = btMgr?.adapter?.isEnabled == true
                    manager.onAirplaneModeChanged(airplaneOn, btOn)
                }
            }
        }
    }

    fun register() {
        if (registered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
        }
        runCatching {
            context.registerReceiver(receiver, filter)
            registered = true
        }
    }

    fun unregister() {
        if (!registered) return
        registered = false
        runCatching { context.unregisterReceiver(receiver) }
    }
}
