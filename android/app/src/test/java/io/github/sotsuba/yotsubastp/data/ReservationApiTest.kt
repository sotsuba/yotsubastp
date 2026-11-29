package io.github.sotsuba.yotsubastp.data

import androidx.lifecycle.SavedStateHandle
import io.github.sotsuba.yotsubastp.booking.HoldAction
import io.github.sotsuba.yotsubastp.booking.HoldOutcome
import io.github.sotsuba.yotsubastp.booking.Iso8601
import io.github.sotsuba.yotsubastp.ui.map.ServerHoldUi
import io.github.sotsuba.yotsubastp.ui.map.ServerHoldViewModel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The hold request against a MockWebServer: lost response, explicit retry with the same key, a new selection. */
class ReservationApiTest {
    private val server = MockWebServer()
    private lateinit var api: HttpReservationApi
    private var keyCount = 0
    private val tokens = io.github.sotsuba.yotsubastp.booking.AccessTokenProvider { "tok" }

    @Before fun setUp() {
        server.start()
        api = HttpReservationApi(server.url("/").toString(), nowMs = { 1_000L })
    }

    @After fun tearDown() = server.shutdown()

    private fun viewModel(saved: SavedStateHandle = SavedStateHandle()) =
        ServerHoldViewModel(saved, api, tokens, newKey = { "key-${++keyCount}" })

    private fun held(total: Int = 3_000_000) = MockResponse().setResponseCode(201).setBody(
        """{"reservationId":"res_01jdx8w3k2e5r9t0b6n4c7m1qa","eventId":"evt_1","status":"HELD",
           "expiresAt":"2026-11-29T10:05:00.500Z","totalVnd":$total,
           "items":[{"seatId":"A-1-1","priceVnd":1000000},{"seatId":"A-1-2","priceVnd":2000000}]}""",
    )

    @Test fun `201 gives the server reservation with its total and expiry`() = runBlocking {
        server.enqueue(held())
        val out = api.create(HoldAction("k", "evt_1", listOf("A-1-1", "A-1-2")), "tok") as HoldOutcome.Held
        assertEquals("res_01jdx8w3k2e5r9t0b6n4c7m1qa", out.reservation.reservationId)
        assertEquals(3_000_000, out.reservation.totalVnd)
        assertEquals(Iso8601.parseMs("2026-11-29T10:05:00.500Z"), out.reservation.expiresAtMs)
        val sent = server.takeRequest()
        assertEquals("k", sent.getHeader("Idempotency-Key"))
        assertEquals("Bearer tok", sent.getHeader("Authorization"))
        assertEquals(listOf("A-1-1", "A-1-2"), JSONObject(sent.body.readUtf8()).getJSONArray("seatIds").let { a -> List(a.length()) { a.getString(it) } })
    }

    @Test fun `lost response then retry with the same key returns the same reservation`() = runBlocking {
        server.enqueue(held().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST)) // committed, answer lost
        server.enqueue(held()) // replay of the stored success
        val vm = viewModel()
        vm.hold("evt_1", listOf("A-1-2", "A-1-1"))
        assertTrue(vm.ui.value is ServerHoldUi.Uncertain)
        assertEquals("key-1", vm.pending?.key)
        vm.hold("evt_1", listOf("A-1-1", "A-1-2")) // explicit retry, same selection
        val done = (vm.ui.value as ServerHoldUi.Done).outcome as HoldOutcome.Held
        assertEquals("res_01jdx8w3k2e5r9t0b6n4c7m1qa", done.reservation.reservationId)
        assertEquals(server.takeRequest().getHeader("Idempotency-Key"), server.takeRequest().getHeader("Idempotency-Key"))
        assertEquals(1, keyCount)
        assertNull(vm.pending)
    }

    @Test fun `key survives recreation of the view model through saved state`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "2"))
        server.enqueue(held())
        val saved = SavedStateHandle()
        val first = viewModel(saved)
        first.hold("evt_1", listOf("A-1-1"))
        assertEquals(ServerHoldUi.Uncertain(2), first.ui.value)
        val recreated = viewModel(saved) // new Activity, same SavedStateHandle
        recreated.hold("evt_1", listOf("A-1-1"))
        assertTrue((recreated.ui.value as ServerHoldUi.Done).outcome is HoldOutcome.Held)
        assertEquals(server.takeRequest().getHeader("Idempotency-Key"), server.takeRequest().getHeader("Idempotency-Key"))
        assertEquals(1, keyCount)
    }

    @Test fun `changing the selection starts a new action with a new key`() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
        server.enqueue(held())
        val vm = viewModel()
        vm.hold("evt_1", listOf("A-1-1"))
        vm.hold("evt_1", listOf("A-1-1", "A-1-2"))
        assertNotEquals(server.takeRequest().getHeader("Idempotency-Key"), server.takeRequest().getHeader("Idempotency-Key"))
        assertEquals(2, keyCount)
    }

    @Test fun `seat conflict is definitive and the next tap is a new action`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(409)
                .setBody("""{"code":"SEAT_UNAVAILABLE","message":"x","requestId":"r","details":{"seatIds":["A-1-1"]}}"""),
        )
        val vm = viewModel()
        vm.hold("evt_1", listOf("A-1-1"))
        assertEquals(ServerHoldUi.Done(HoldOutcome.SeatsTaken(listOf("A-1-1"))), vm.ui.value)
        assertNull(vm.pending)
    }

    @Test fun `in progress, rate limit and a broken 201 body are retryable`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(409).setHeader("Retry-After", "1").setBody("""{"code":"REQUEST_IN_PROGRESS","message":"x","requestId":"r"}"""))
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "3"))
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"reservationId":"res_x"}"""))
        val action = HoldAction("k", "evt_1", listOf("A-1-1"))
        assertEquals(HoldOutcome.Retryable(1), api.create(action, "tok"))
        assertEquals(HoldOutcome.Retryable(3), api.create(action, "tok"))
        assertEquals(HoldOutcome.Retryable(null), api.create(action, "tok"))
    }

    @Test fun `no session sends nothing`() = runBlocking {
        val vm = ServerHoldViewModel(SavedStateHandle(), api, { null }, newKey = { "k" })
        vm.hold("evt_1", listOf("A-1-1"))
        assertEquals(ServerHoldUi.Done(HoldOutcome.Rejected(401, "UNAUTHENTICATED")), vm.ui.value)
        assertEquals(0, server.requestCount)
    }

    @Test fun `hold maps server expiry onto the elapsed clock`() {
        val r = io.github.sotsuba.yotsubastp.booking.ServerReservation(
            "res_1", "evt_1", "HELD", 301_000L, 100, listOf(io.github.sotsuba.yotsubastp.booking.ReservedSeat("A-1-1", 100)),
        )
        assertEquals(10_000L + 300_000L, r.toHold(serverNowMs = 1_000L, elapsedNowMs = 10_000L).expiresAtMs)
    }

    @Test fun `iso parser handles offsets and fractions`() {
        assertEquals(Iso8601.parseMs("2026-11-29T10:00:00Z"), Iso8601.parseMs("2026-11-29T17:00:00.000000+07:00"))
        assertNull(Iso8601.parseMs("yesterday"))
    }
}
