package io.github.sotsuba.yotsubastp.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import io.github.sotsuba.yotsubastp.queue.QueueStore
import io.github.sotsuba.yotsubastp.queue.QueueTicket

/** Waiting-room places kept on the device ("the account"), so leaving, rotating or restarting the app keeps them. */
class PrefsQueueStore(private val prefs: SharedPreferences) : QueueStore {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))

    override fun load(eventId: String): QueueTicket? {
        val parts = prefs.getString(eventId, null)?.split(',') ?: return null
        val joined = parts.getOrNull(0)?.toLongOrNull() ?: return null
        val position = parts.getOrNull(1)?.toIntOrNull() ?: return null
        val total = parts.getOrNull(2)?.toIntOrNull() ?: return null
        return QueueTicket(eventId, joined, position, total)
    }

    override fun save(ticket: QueueTicket) =
        prefs.edit { putString(ticket.eventId, "${ticket.joinedAtMs},${ticket.position},${ticket.total}") }

    override fun clear(eventId: String) = prefs.edit { remove(eventId) }

    override fun clear() = prefs.edit { clear() }

    private companion object {
        const val FILE = "waiting_room"
    }
}
