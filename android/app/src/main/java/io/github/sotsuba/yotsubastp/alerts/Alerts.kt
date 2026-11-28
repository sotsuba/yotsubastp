package io.github.sotsuba.yotsubastp.alerts

/** Moments worth a vibration (M2.23): few, so they stay noticeable. */
enum class AlertKind { TURN, HOLD_LAST_MINUTE, SEAT_TAKEN }

/** Which alerts already fired, kept outside the screen so rotation, recreation and coming back do not repeat them. */
interface AlertMarks {
    fun has(key: String): Boolean
    fun add(key: String)

    /** Forgets every fired alert (demo reset, T2.27.4). */
    fun clear()
}

/**
 * T2.23.1, pure: an alert fires once per subject ([subjectId]: a waiting-room place, a hold, a seat), the first time
 * that subject is seen in the alert's state. Asking again (next tick, rotation, a new screen) returns false.
 */
class Alerts(private val marks: AlertMarks) {
    /** True exactly once for ([kind], [subjectId]) while [inState]; marks it as fired at that moment. */
    fun shouldFire(kind: AlertKind, subjectId: String, inState: Boolean): Boolean {
        if (!inState) return false
        val key = "${kind.name}:$subjectId"
        if (marks.has(key)) return false
        marks.add(key)
        return true
    }
}
