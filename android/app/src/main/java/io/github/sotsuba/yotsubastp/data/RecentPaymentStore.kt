package io.github.sotsuba.yotsubastp.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** The id of the last payment method used for a purchase, shown first in the picker next time. */
interface RecentPaymentStore {
    fun load(): String?
    fun save(id: String)
}

/** Keeps the one recent id on the device, so it survives a restart. */
class PrefsRecentPaymentStore(private val prefs: SharedPreferences) : RecentPaymentStore {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))

    override fun load(): String? = prefs.getString(KEY, null)

    override fun save(id: String) = prefs.edit { putString(KEY, id) }

    private companion object {
        const val FILE = "payment"
        const val KEY = "recent"
    }
}
