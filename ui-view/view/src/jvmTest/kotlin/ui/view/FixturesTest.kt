package ui.view

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The golden fixtures every renderer draws (`sdk/ui/fixtures`): each one drawn with the seed's
 * bundle, light and dark, compared with its golden image in `src/jvmTest/goldens`. With
 * `-Dui.record=true` (`./gradlew :view:jvmTest -Pui.record`) the goldens are written again.
 */
class FixturesTest {
    private val fixtures = File(System.getProperty("ui.fixtures"))
    private val shots = File(System.getProperty("ui.screenshots")).apply { mkdirs() }
    private val goldens = File(System.getProperty("ui.goldens"))
    private val record = System.getProperty("ui.record") == "true"
    private val bundle = Bundle.parse(fixtures.resolve("bundle.json").readText())

    private fun fixture(file: File): Pair<String, ViewNode> {
        val json = ViewJson.parseToJsonElement(file.readText()).jsonObject
        return json["lang"]!!.jsonPrimitive.content to ViewJson.decodeFromJsonElement(ViewNode.serializer(), json["view"] as JsonObject)
    }

    private val names = fixtures.resolve("views").listFiles()!!.filter { it.extension == "json" }.sortedBy { it.name }

    @Test
    fun theFixturesCoverEverySeedSlotInEnglishAndArabic() {
        val slots = names.map { ViewJson.parseToJsonElement(it.readText()).jsonObject["slot"]!!.jsonPrimitive.content }.toSet()
        // Every seed slot: the bundle's templates are the seed's own.
        val seeded = ViewJson.parseToJsonElement(fixtures.resolve("bundle.json").readText()).jsonObject["templates"]!!.jsonObject.keys
        assertEquals(seeded, slots)
        assertEquals(names.size / 2, names.count { it.name.endsWith(".ar.json") })
    }

    @Test
    fun everyFixtureDrawsAsItsGolden() {
        val drift = mutableListOf<String>()
        for (file in names) {
            val (lang, view) = fixture(file)
            for (mode in Mode.entries) {
                val name = "${file.nameWithoutExtension}.${mode.key}"
                val image = draw(view, lang, mode)
                ImageIO.write(image, "png", shots.resolve("$name.png"))
                val golden = goldens.resolve("$name.png")
                if (record || !golden.exists()) {
                    goldens.mkdirs()
                    ImageIO.write(image, "png", golden)
                    continue
                }
                val off = difference(ImageIO.read(golden), image)
                if (off > TOLERANCE) drift += "$name: ${"%.2f".format(off * 100)}% of pixels differ"
            }
        }
        if (drift.isNotEmpty()) fail("drawn unlike the goldens (see build/screenshots):\n" + drift.joinToString("\n"))
    }

    private fun draw(view: ViewNode, lang: String, mode: Mode): BufferedImage {
        var out: BufferedImage? = null
        runComposeUiTest {
            setContent {
                val ground = Tokens.of(bundle, mode).colorAt("color.background")!!
                Box(Modifier.testTag("~frame").width(380.dp).background(ground).padding(12.dp)) {
                    UiView(view, bundle = bundle, mode = mode, locale = lang)
                }
            }
            out = onNodeWithTag("~frame").captureToImage().toAwtImage()
        }
        return out!!
    }

    /** The share of pixels that differ by more than a rounding's worth; a size change is all of them. */
    private fun difference(a: BufferedImage, b: BufferedImage): Double {
        if (a.width != b.width || a.height != b.height) return 1.0
        var off = 0L
        for (y in 0 until a.height) {
            for (x in 0 until a.width) {
                val p = a.getRGB(x, y)
                val q = b.getRGB(x, y)
                if (p == q) continue
                val d = maxOf(abs((p shr 16 and 255) - (q shr 16 and 255)), abs((p shr 8 and 255) - (q shr 8 and 255)), abs((p and 255) - (q and 255)))
                if (d > CHANNEL) off += 1
            }
        }
        return off.toDouble() / (a.width.toLong() * a.height)
    }

    @Test
    fun aDifferentDrawingIsCaught() {
        val a = BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB)
        val b = BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, 0xFFFF0000.toInt()) }
        assertTrue(difference(a, b) > TOLERANCE)
        assertEquals(1.0, difference(a, BufferedImage(4, 5, BufferedImage.TYPE_INT_ARGB)))
    }

    private companion object {
        const val TOLERANCE = 0.002
        const val CHANNEL = 24
    }
}
