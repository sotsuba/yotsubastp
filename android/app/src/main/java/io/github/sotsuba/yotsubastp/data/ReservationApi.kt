package io.github.sotsuba.yotsubastp.data

import io.github.sotsuba.yotsubastp.booking.HoldAction
import io.github.sotsuba.yotsubastp.booking.HoldOutcome
import io.github.sotsuba.yotsubastp.booking.Iso8601
import io.github.sotsuba.yotsubastp.booking.ReservedSeat
import io.github.sotsuba.yotsubastp.booking.ServerReservation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** The server's hold endpoint, behind an interface so view models run against a fake in JVM tests. */
interface ReservationApi {
    /** Sends [action] (its key and seats) with [accessToken]; never throws for network or server failures. */
    suspend fun create(action: HoldAction, accessToken: String): HoldOutcome
}

/**
 * `POST /api/v1/reservations` with OkHttp and explicit parsing (ADR 043). Only a 201 that parses completely is
 * [HoldOutcome.Held]; a lost connection, a timeout, a 5xx or an unreadable body is [HoldOutcome.Retryable], because
 * the server may have committed the hold: the caller retries with the same key and gets the same reservation.
 */
class HttpReservationApi(
    private val baseUrl: String,
    private val client: OkHttpClient = defaultClient(),
    private val nowMs: () -> Long = System::currentTimeMillis,
) : ReservationApi {

    override suspend fun create(action: HoldAction, accessToken: String): HoldOutcome = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("eventId", action.eventId)
            .put("seatIds", JSONArray(action.seatIds))
            .toString()
            .toRequestBody(JSON)
        val request = Request.Builder()
            .url(baseUrl.trimEnd('/') + "/api/v1/reservations")
            .header("Authorization", "Bearer $accessToken")
            .header("Idempotency-Key", action.key)
            .post(body)
            .build()
        try {
            client.newCall(request).execute().use(::outcome)
        } catch (_: IOException) {
            HoldOutcome.Retryable(null)
        }
    }

    private fun outcome(response: Response): HoldOutcome {
        val text = response.body?.string().orEmpty() // IOException while reading: the caller treats it as lost
        val retryAfter = response.header("Retry-After")?.toIntOrNull()
        return when (response.code) {
            201 -> parseHeld(text, response.headers.getDate("Date")?.time ?: nowMs()) ?: HoldOutcome.Retryable(null)
            429, in 500..599 -> HoldOutcome.Retryable(retryAfter)
            else -> {
                val error = runCatching { JSONObject(text) }.getOrNull()
                val code = error?.optString("code").orEmpty()
                when {
                    response.code == 409 && code == "SEAT_UNAVAILABLE" -> HoldOutcome.SeatsTaken(
                        error?.optJSONObject("details")?.optJSONArray("seatIds")?.strings().orEmpty(),
                    )
                    response.code == 409 && (code == "REQUEST_IN_PROGRESS" || code == "QUOTA_BUSY") -> HoldOutcome.Retryable(retryAfter)
                    else -> HoldOutcome.Rejected(response.code, code)
                }
            }
        }
    }

    private fun parseHeld(text: String, serverNowMs: Long): HoldOutcome.Held? = try {
        val json = JSONObject(text)
        val items = json.getJSONArray("items")
        val reservation = ServerReservation(
            reservationId = json.getString("reservationId"),
            eventId = json.getString("eventId"),
            status = json.getString("status"),
            expiresAtMs = Iso8601.parseMs(json.getString("expiresAt")) ?: throw JSONException("expiresAt"),
            totalVnd = json.getInt("totalVnd"),
            items = List(items.length()) { i -> items.getJSONObject(i).let { ReservedSeat(it.getString("seatId"), it.getInt("priceVnd")) } },
        )
        HoldOutcome.Held(reservation, serverNowMs)
    } catch (_: JSONException) {
        null
    }

    private fun JSONArray.strings(): List<String> = List(length()) { getString(it) }

    companion object {
        private val JSON = "application/json".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }
}
