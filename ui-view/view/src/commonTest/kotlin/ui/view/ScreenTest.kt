package ui.view

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reads a screen and a region's look as `sdk/ui/fixtures/regions.json` says every platform does. */
class ScreenTest {
    private val bundle = Bundle.parse(
        """{"version":"v","tokens":{"light":{"color.surface":"#101010","radius.base":12},"dark":{"color.surface":"#000000","radius.base":12}},
        "components":{"composer":{"style":{"background":"{color.surface}","radius":"{radius.base}","width":250}}},
        "screens":{"a.one":{"id":"a.one","root":{"id":"r","type":"chat_shell","children":[
          {"id":"h","type":"chat_header"},{"id":"c","type":"composer","props":{"attach":false}}]}}},
        "start":"a.one"}""",
    )

    @Test fun findsTheStartAndKeepsTheOrder() {
        val nodes = bundle.screen()?.root?.flattened().orEmpty().map { it.type }
        assertEquals(listOf("chat_shell", "chat_header", "composer"), nodes)
    }

    @Test fun aRegionIsOnUnlessTheDesignSaysOtherwise() {
        val nodes = bundle.screen()?.root?.flattened().orEmpty()
        assertFalse(nodes.first { it.type == "composer" }.on("attach"))
        assertTrue(nodes.first { it.type == "composer" }.on("voice"))
    }

    @Test fun readsTheLookInTheMode() {
        assertEquals(12f, bundle.region("composer", Mode.Light).length("radius"))
        assertEquals(250f, bundle.region("composer", Mode.Light).length("width"))
        assertEquals(parseColor("#000000"), bundle.region("composer", Mode.Dark).color("background"))
    }

    @Test fun aBundleWithoutScreensHasNone() {
        assertNull(Bundle.parse("""{"version":"v"}""").screen())
    }
}
