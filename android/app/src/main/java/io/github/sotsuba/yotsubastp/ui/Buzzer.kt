package io.github.sotsuba.yotsubastp.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RequiresApi

/**
 * T2.23.2: vibration for alerts that decide whether the user can buy (their turn, a hold running out). Played as an
 * alarm vibration at full strength, so it is felt in a pocket and not scaled down like touch feedback. Silent when the
 * device has no vibrator or the phone is set to silent (no sound, no vibration); in vibrate-only and normal mode it
 * buzzes. Needs the normal VIBRATE permission.
 */
class Buzzer(context: Context) {
    private val app = context.applicationContext

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        app.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    /** [pattern] = off/on durations in ms, starting with a pause (Android's waveform format); "on" parts at full strength. */
    fun buzz(pattern: LongArray) {
        val v = vibrator?.takeIf { it.hasVibrator() } ?: return
        val audio = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audio?.ringerMode == AudioManager.RINGER_MODE_SILENT) return
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                v.vibrate(effect(v, pattern), VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> {
                @Suppress("DEPRECATION")
                v.vibrate(effect(v, pattern), ALARM)
            }
            else -> {
                @Suppress("DEPRECATION")
                v.vibrate(pattern, NO_REPEAT, ALARM)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun effect(v: Vibrator, pattern: LongArray): VibrationEffect =
        if (v.hasAmplitudeControl()) {
            // Even indexes are pauses, odd ones pulses: pulses at the motor's maximum.
            VibrationEffect.createWaveform(pattern, IntArray(pattern.size) { if (it % 2 == 1) MAX_AMPLITUDE else 0 }, NO_REPEAT)
        } else {
            VibrationEffect.createWaveform(pattern, NO_REPEAT)
        }

    companion object {
        private const val NO_REPEAT = -1
        private const val MAX_AMPLITUDE = 255
        private val ALARM = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()

        /** "It's your turn" (user: it decides whether they can buy, so hard to miss): 3 long pulses, ~2.3 s. */
        val TURN = longArrayOf(0, 500, 150, 500, 150, 1000)

        /** The hold has 1 minute left: two long pulses, unlike the turn's three. */
        val LAST_MINUTE = longArrayOf(0, 700, 250, 700)

        /** A seat you held or selected was taken: two short hard pulses, felt with the message. */
        val SEAT_TAKEN = longArrayOf(0, 350, 150, 350)
    }
}
