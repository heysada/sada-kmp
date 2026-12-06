package com.heysada.athar

import com.heysada.core.MemoryStore
import io.sentry.Hint
import io.sentry.ITransportFactory
import io.sentry.RequestDetails
import io.sentry.Sentry
import io.sentry.SentryEnvelope
import io.sentry.SentryOptions
import io.sentry.transport.ITransport
import io.sentry.transport.RateLimiter
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The real Sentry Java SDK with a recording transport: what reaches the wire and where, and that
 * consent holds everything back (sessions included) until it is given.
 */
class ErrorsTest {
    private class Item(
        val type: String,
        val json: String,
    )

    private class Recorder : ITransportFactory {
        val items = mutableListOf<Item>()
        var details: RequestDetails? = null

        fun of(type: String): List<String> = synchronized(items) { items.filter { it.type == type }.map { it.json } }

        override fun create(
            options: SentryOptions,
            requestDetails: RequestDetails,
        ): ITransport {
            details = requestDetails
            return object : ITransport {
                override fun send(
                    envelope: SentryEnvelope,
                    hint: Hint,
                ) {
                    synchronized(items) {
                        envelope.items.forEach { items += Item(it.header.type.itemType, String(it.data)) }
                    }
                }

                override fun flush(timeoutMillis: Long) = Unit // sent as they come

                override fun getRateLimiter(): RateLimiter? = null

                override fun close(isRestarting: Boolean) = Unit

                override fun close() = Unit
            }
        }
    }

    private val dsn = "https://ik_abc@in.example.test/ingest/7"

    @AfterTest
    fun tearDown() {
        Errors.close()
    }

    @Test
    fun anErrorAndASessionGoToTheDsnsEnvelopeUrlUnderTheInstallsId() =
        runTest {
            val rec = Recorder()
            val store = MemoryStore()
            Errors.setUp(JvmBackend(rec), store, ErrorsOptions(dsn, release = "shop@4.2.0+42"))
            assertTrue(Errors.isCollecting)
            val id = Errors.captureException(IllegalStateException("cart is empty"))
            assertNotNull(id)
            Sentry.flush(2_000)

            val details = assertNotNull(rec.details)
            assertEquals("https://in.example.test/ingest/api/7/envelope/", details.url.toString())
            assertTrue(details.headers.getValue("X-Sentry-Auth").contains("sentry_key=ik_abc"))

            val event = rec.of("event").single()
            assertTrue(event.contains("\"type\":\"IllegalStateException\""), event)
            assertTrue(event.contains("\"value\":\"cart is empty\""), event)
            assertTrue(event.contains("\"release\":\"shop@4.2.0+42\""), event)
            val install = assertNotNull(store.data["errors.install"])
            assertTrue(event.contains("\"user\":{\"id\":\"$install\"}"), event)
            // no host name, no IP
            assertFalse(event.contains("server_name"), event)
            assertFalse(event.contains("ip_address"), event)

            val session = rec.of("session").first()
            assertTrue(session.contains("\"did\":\"$install\""), session)
            assertTrue(session.contains("\"release\":\"shop@4.2.0+42\""), session)
        }

    @Test
    fun nothingIsSentSessionsIncludedUntilConsentAndNothingAfterRevoke() =
        runTest {
            val rec = Recorder()
            val store = MemoryStore()
            val options = ErrorsOptions(dsn, release = "shop@4.2.0+42", requireConsent = true)
            Errors.setUp(JvmBackend(rec), store, options)
            assertFalse(Errors.isCollecting)
            assertNull(Errors.captureException(IllegalStateException("before consent")))
            Errors.addBreadcrumb("tapped pay")
            assertEquals(emptyList(), rec.items)
            assertNull(rec.details) // the SDK was never started

            Errors.grant()
            assertTrue(Errors.isCollecting)
            Errors.captureException(IllegalStateException("after consent"))
            Sentry.flush(2_000)
            assertEquals(1, rec.of("event").size)
            assertTrue(rec.of("session").isNotEmpty())

            Errors.revoke()
            assertFalse(Errors.isCollecting)
            val count = rec.items.size
            assertNull(Errors.captureException(IllegalStateException("after revoke")))
            // the next launch remembers: still nothing without a new grant
            Errors.setUp(JvmBackend(rec), store, options)
            assertFalse(Errors.isCollecting)
            assertEquals(count, rec.items.size)
        }

    @Test
    fun theHostsUserIsKeptAcrossLaunchesAndFeedbackLandsOnItsError() =
        runTest {
            val rec = Recorder()
            val store = MemoryStore()
            Errors.setUp(JvmBackend(rec), store, ErrorsOptions(dsn, release = "shop@4.2.0+42"))
            Errors.identify("u-42")
            val id = assertNotNull(Errors.captureException(IllegalStateException("paid twice")))
            Errors.sendFeedback("It charged me twice", id)
            Sentry.flush(2_000)
            assertTrue(rec.of("event").single().contains("\"user\":{\"id\":\"u-42\"}"))
            val feedback = rec.of("feedback").single()
            assertTrue(feedback.contains("\"message\":\"It charged me twice\""), feedback)
            assertTrue(feedback.contains("\"associated_event_id\":\"$id\""), feedback)

            val next = Recorder()
            Errors.setUp(JvmBackend(next), store, ErrorsOptions(dsn, release = "shop@4.2.0+42"))
            Errors.captureMessage("checkout opened")
            Sentry.flush(2_000)
            assertTrue(next.of("event").single().contains("\"user\":{\"id\":\"u-42\"}"))
        }

    @Test
    fun anOptedOutInstallStaysOut() =
        runTest {
            val store = MemoryStore()
            Errors.setUp(JvmBackend(Recorder()), store, ErrorsOptions(dsn))
            Errors.setEnabled(false)
            assertFalse(Errors.isCollecting)
            Errors.setUp(JvmBackend(Recorder()), store, ErrorsOptions(dsn))
            assertFalse(Errors.isCollecting)
            Errors.setEnabled(true)
            assertTrue(Errors.isCollecting)
        }

    @Test
    fun aBadDsnNeverThrowsIntoTheApp() =
        runTest {
            Errors.setUp(JvmBackend(Recorder()), MemoryStore(), ErrorsOptions("not a dsn"))
            assertFalse(Errors.isCollecting)
            assertNull(Errors.captureException(IllegalStateException("x")))
        }
}
