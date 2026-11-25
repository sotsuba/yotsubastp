package io.github.sotsuba.yotsubastp.model

/** Ticket type of a listing, as in the catalog (the prototype colors seats by it). */
enum class TicketType { STANDARD, RESALE, VIP, ACCESSIBLE }

enum class SectionTier { FLOOR, LOWER, UPPER }

data class Category(val id: String, val label: String)

/** Entrance gate at [angleDeg] around the venue center (same angle convention as [SectionOutline.ArcBand]). */
data class Gate(val id: String, val angleDeg: Float)

/** A block of seats. [rowSeats] holds the seat count of each row (row 1 first); seats are numbered from 1 in each row. */
sealed interface Section {
    val id: String
    val tier: SectionTier
    val label: String
    val rowSeats: List<Int>
}

/** Straight rows centered on [x] + [width] / 2, one row every [gap], seats [gap] apart; first row at [y]. */
data class GridSection(
    override val id: String,
    override val tier: SectionTier,
    override val label: String,
    override val rowSeats: List<Int>,
    val x: Float,
    val y: Float,
    val width: Float,
    val gap: Float,
) : Section

/** Rows on circles around the venue center: row r has radius [innerRadius] + (r - 1) * [rowGap], seats [seatGap] apart. */
data class ArcSection(
    override val id: String,
    override val tier: SectionTier,
    override val label: String,
    override val rowSeats: List<Int>,
    val startDeg: Float,
    val endDeg: Float,
    val innerRadius: Float,
    val rowGap: Float,
    val seatGap: Float,
) : Section

data class Venue(
    val id: String,
    val name: String,
    val center: WorldPoint,
    val seatRadius: Float,
    val gateRadius: Float,
    val gates: List<Gate>,
    val stage: Stage?,
    val bounds: WorldRect,
    val sections: List<Section>,
)

/** A run of seats ([start] until [start] + [count]) in one row of one section, sold at one price. */
data class Listing(
    val id: String,
    val sectionId: String,
    val row: Int,
    val start: Int,
    val count: Int,
    val priceVnd: Int,
    val type: TicketType,
)

data class Event(
    val id: String,
    val title: String,
    val subtitle: String,
    val categoryId: String,
    val date: String, // ISO yyyy-MM-dd
    val time: String, // HH:mm
    val venueId: String,
    val venueName: String,
    val city: String,
    val colors: List<String>,
    val description: String,
    val hot: Boolean,
    val queueSize: Int,
    val purchaseLimit: Int,
    val priceFromVnd: Int,
    val listings: List<Listing>,
)

data class Catalog(
    val currency: String,
    val serviceFeeRate: Float,
    val holdMinutes: Int,
    val purchaseLimit: Int,
    val doorsOpenMinutes: Int,
    val featuredEventId: String,
    val categories: List<Category>,
    val venues: List<Venue>,
    val events: List<Event>,
) {
    fun event(id: String): Event = events.firstOrNull { it.id == id } ?: throw IllegalArgumentException("Unknown event: $id")

    fun venue(id: String): Venue = venues.firstOrNull { it.id == id } ?: throw IllegalArgumentException("Unknown venue: $id")
}
