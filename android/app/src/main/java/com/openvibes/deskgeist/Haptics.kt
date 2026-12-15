package com.openvibes.deskgeist

import android.content.Context
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.os.Build

object Haptics {
    /** A light tick: a message was sent, or something was allowed. */
    fun tick(context: Context) {
        val v = if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)
        if (v?.hasVibrator() == true) v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK))
    }
}
