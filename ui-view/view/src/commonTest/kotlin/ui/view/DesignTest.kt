package ui.view

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesignTest {
    private fun bundle(version: String) =
        """{"version":"$version","catalog":"1","tokens":{"light":{"color.primary":"#0f766e"},"dark":{"color.primary":"#5eead4"}},"components":{"button":{}},"templates":{}}"""

    /** A device's storage for one key. */
    private class Device : BundleShelf {
        var saved: String? = null
        var broken = false

        override fun load(): String? = saved

        override fun save(value: String) {
            if (broken) error("no storage")
            saved = value
        }
    }

    @Test
    fun theBundleIsKeptAndAskedAgainWithItsEtag() = runTest {
        val asked = mutableListOf<String?>()
        val answers = ArrayDeque(listOf(BundleAnswer(200, bundle("v1"), "\"e1\""), BundleAnswer(304, "", "\"e1\""), BundleAnswer(503, "{}", null)))
        val keeper = DesignKeeper({ etag ->
            asked += etag
            answers.removeFirst()
        }, this)
        keeper.refresh()
        assertEquals("v1", keeper.state.value.bundle?.version)
        // Unchanged: what is held stays.
        keeper.refresh()
        assertEquals(listOf(null, "\"e1\""), asked)
        assertEquals(DesignState(keeper.state.value.bundle, failed = false), keeper.state.value)
        // Design can't be read now: the surfaces hear it; what is held stays held meanwhile.
        keeper.refresh()
        assertEquals("v1", keeper.state.value.bundle?.version)
        assertTrue(keeper.state.value.failed)
    }

    @Test
    fun noBundleHeldIsAFailureTheSurfacesSay() = runTest {
        val keeper = DesignKeeper({ error("offline") }, this)
        keeper.refresh()
        assertEquals(DesignState(null, failed = true), keeper.state.value)
    }

    @Test
    fun aBundleReadIsSavedAsSentAndALaterKeeperHoldsItOfflineAskingWithItsEtag() = runTest {
        val device = Device()
        val body = bundle("v1")
        DesignKeeper({ BundleAnswer(200, body, "\"v1\"") }, this, shelf = device).refresh()
        assertEquals("""{"etag":"\"v1\"","bundle":$body}""", device.saved)

        val asked = mutableListOf<String?>()
        val offline = DesignKeeper({ etag ->
            asked += etag
            error("offline")
        }, this, shelf = device)
        offline.refresh()
        assertEquals("v1", offline.state.value.bundle?.version)
        assertTrue(offline.state.value.failed)
        assertEquals(listOf<String?>("\"v1\""), asked)
    }

    @Test
    fun nothingUsableSavedHoldsNothing() {
        val device = Device().apply { saved = """{"etag":"x","bundle":{"version":"v1"}}""" }
        val keeper = DesignKeeper({ error("offline") }, CoroutineScope(Job()), shelf = device)
        keeper.restore()
        assertNull(keeper.state.value.bundle)
    }

    @Test
    fun storageThatCantSaveNeverFailsAGoodRead() = runTest {
        val device = Device().apply { broken = true }
        val keeper = DesignKeeper({ BundleAnswer(200, bundle("v2"), null) }, this, shelf = device)
        keeper.refresh()
        assertEquals("v2", keeper.state.value.bundle?.version)
        assertEquals(false, keeper.state.value.failed)
    }

    @Test
    fun aNewVersionSeenIsAskedAboutOnce() = runTest {
        var reads = 0
        val keeper = DesignKeeper({
            reads += 1
            BundleAnswer(200, bundle("v1"), null)
        }, this)
        keeper.refresh()
        keeper.seen("v2")
        keeper.seen("v2")
        keeper.seen("v1")
        testScheduler.advanceUntilIdle()
        assertEquals(2, reads)
    }
}
