package io.github.sotsuba.yotsubastp.selection

/** What a seat tap should feel like (T2.23.6). Pure: the map view turns it into a haptic effect. */
enum class TapFeedback {
    /** The seat was selected or deselected. */
    CONFIRM,

    /** The tap was refused: booked or locked seat, or no more seats allowed. */
    REJECT,

    /** Nothing to feel (the tap hit no seat). */
    NONE;

    companion object {
        /** From the result of a toggle: null = it worked; a rejection = refused, except a tap on no seat. */
        fun of(rejection: Rejection?): TapFeedback = when (rejection) {
            null -> CONFIRM
            Rejection.BOOKED, Rejection.LOCKED, Rejection.LIMIT_REACHED -> REJECT
            Rejection.UNKNOWN_SEAT -> NONE
        }
    }
}
