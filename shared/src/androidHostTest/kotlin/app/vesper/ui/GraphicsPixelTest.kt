package app.vesper.ui

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Golden hashes for the pixel renderers in Moons and Screens (sigil).
 * Expected values were captured from the pre-port android.graphics code (M2 part 2).
 * 2.5.14: sigilBack changed on purpose: the back button's ring dots (and its press ring) are purple only, no pink.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GraphicsPixelTest {

    private val mismatches = mutableListOf<String>()
    @After fun noMismatches() = assertTrue(mismatches.joinToString("\n"), mismatches.isEmpty())

    private fun px(b: ImageBitmap): IntArray = IntArray(b.width * b.height).also { b.readPixels(it) }
    private fun px(pix: Pix) = px(pix.bmp)

    private fun check(name: String, px: IntArray, expected: Int?) {
        val distinct = px.toSet().size
        println("GraphicsPixelTest $name hash=${px.contentHashCode()} distinct=$distinct")
        assertTrue("$name drew almost nothing ($distinct colours); native graphics off?", distinct > 1)
        if (px.contentHashCode() != expected) mismatches += "$name: expected $expected, got ${px.contentHashCode()}"
    }

    @Test fun moons() {
        val d1 = LocalDate.of(2026, 11, 3)
        val d2 = LocalDate.of(2026, 11, 20)
        val d3 = LocalDate.of(2025, 1, 1)
        for ((i, d) in listOf(d1, d2, d3).withIndex()) {
            for (n in listOf(11, 12, 56)) check("moon$i/$n", px(dayMoon(d, n)), E["moon$i/$n"])
        }
        check("moonViolet", px(moonBitmap(d1, 12, 0xC99AFF, 0xE6D0FF, 0x935AD4)), E["moonViolet"])
        check("cloud1", px(cloudBitmap(44, 14, 1)), E["cloud1"])
        check("cloud2", px(cloudBitmap(60, 18, 2)), E["cloud2"])
        check("cloud3", px(cloudBitmap(50, 15, 3)), E["cloud3"])
    }

    @Test fun moonsBackdrop() {
        val moon = dayMoon(LocalDate.of(2026, 11, 3), 56)
        val clouds = arrayOf(cloudBitmap(44, 14, 1), cloudBitmap(60, 18, 2), cloudBitmap(50, 15, 3))
        val pix = Pix(1, 1)
        drawMoonsBackdrop(pix, 0f, 90, 160, moon, clouds)
        check("backdrop0", px(pix), E["backdrop0"])
        drawMoonsBackdrop(pix, 7.3f, 90, 160, moon, clouds)
        check("backdrop1", px(pix), E["backdrop1"])
    }

    @Test fun sigil() {
        val p = Pix(41, 41)
        drawSigil(p, 1.7f, 0f, -10f, back = false, quill = false); check("sigilPlus", px(p), E["sigilPlus"])
        drawSigil(p, 2.4f, 1f, 2.3f, back = false, quill = false); check("sigilPressed", px(p), E["sigilPressed"])
        drawSigil(p, 0.6f, 0f, -10f, back = true, quill = false); check("sigilBack", px(p), E["sigilBack"])
        drawSigil(p, 3.1f, 0.3f, -10f, back = false, quill = true); check("sigilQuill", px(p), E["sigilQuill"])
    }

    /** Sigil blitted to a size that is not a multiple of 41, as on a phone with density 2.625. */
    @Test fun sigilScaledBlit() {
        val p = Pix(41, 41)
        drawSigil(p, 1.7f, 0f, -10f, back = false, quill = false)
        check("sigilBlit215", blitScaled(p, 215), E["sigilBlit215"])
    }

    // ---- target-surface helpers: the only part that differs between the android.graphics and Compose versions ----

    private fun blitScaled(p: Pix, size: Int): IntArray {
        val img = ImageBitmap(size, size)
        p.blitTo(Canvas(img), 0, 0, size, size)
        return px(img)
    }


    companion object {
        // Recorded on the old android.graphics code.
        val E: Map<String, Int> = mapOf(
            "backdrop0" to -337964521,
            "backdrop1" to 2010799375,
            "cloud1" to 1931935413,
            "cloud2" to 1416066433,
            "cloud3" to 1847094619,
            "moon0/11" to -134767279,
            "moon0/12" to -1806243044,
            "moon0/56" to 707868866,
            "moon1/11" to -1752360323,
            "moon1/12" to -1821640471,
            "moon1/56" to -214365041,
            "moon2/11" to 111693233,
            "moon2/12" to 1244981953,
            "moon2/56" to 1348461459,
            "moonViolet" to 1069679648,
            "sigilBack" to -870467572,
            "sigilBlit215" to 1652359648,
            "sigilPlus" to 2112567514,
            "sigilPressed" to 903550798,
            "sigilQuill" to -1933208703,
        )
    }
}
