package io.github.sotsuba.yotsubastp.model

/** A seat id "section-row-number" (e.g. "101-2-5") split into its parts. Section ids may themselves contain '-' ("FL-A"). */
data class SeatParts(val section: String, val row: Int, val number: Int) {
    companion object {
        fun parse(id: SeatId): SeatParts? {
            val number = id.substringAfterLast('-', "").toIntOrNull() ?: return null
            val rest = id.substringBeforeLast('-', "")
            val row = rest.substringAfterLast('-', "").toIntOrNull() ?: return null
            val section = rest.substringBeforeLast('-', "")
            return if (section.isEmpty()) null else SeatParts(section, row, number)
        }
    }
}
