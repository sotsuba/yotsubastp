package io.github.sotsuba.yotsubastp.data

import android.content.Context
import androidx.core.content.edit

/** Remembers the event whose seat map was shown last, so a cold start opens it again (NavRules.start). */
class LastEventStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    var eventId: String?
        get() = prefs.getString(KEY, null)
        set(value) = prefs.edit { putString(KEY, value) }

    private companion object {
        const val FILE = "navigation"
        const val KEY = "last_event_id"
    }
}
