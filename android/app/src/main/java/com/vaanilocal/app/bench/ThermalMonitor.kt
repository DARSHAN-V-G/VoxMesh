package com.vaanilocal.app.bench

import android.content.Context
import android.os.Build
import android.os.PowerManager

class ThermalMonitor(context: Context) {
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager

    fun currentStatus(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            powerManager.currentThermalStatus
        } else {
            0
        }
    }

    /**
     * At THERMAL_STATUS_MODERATE (2) or higher, drop partial NMT translation
     * to prevent hard CPU throttling mid-call.
     */
    fun isThrottled(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            powerManager.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE
        } else {
            false
        }
    }
}
