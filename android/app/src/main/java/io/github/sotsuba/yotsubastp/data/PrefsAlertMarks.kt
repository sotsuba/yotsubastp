package io.github.sotsuba.yotsubastp.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.sotsuba.yotsubastp.alerts.AlertMarks

/** Fired alerts, kept on the device like the waiting-room place they belong to, so a restart does not repeat them. */
class PrefsAlertMarks(private val prefs: SharedPreferences) : AlertMarks {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))

    override fun has(key: String) = prefs.getBoolean(key, false)

    override fun add(key: String) = prefs.edit { putBoolean(key, true) }

    override fun clear() = prefs.edit { clear() }

    private companion object {
        const val FILE = "alerts"
    }
}
