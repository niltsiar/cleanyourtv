package dev.niltsiar.tvhome.feature.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpace
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.unit.IntSize
import de.infix.testBalloon.framework.core.testSuite
import dev.niltsiar.tvhome.core.config.HeaderScrim
import dev.niltsiar.tvhome.core.model.SkyPalette
import dev.niltsiar.tvhome.core.model.Wallpaper
import io.kotest.assertions.withClue
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlin.math.abs
import kotlin.math.sqrt

/** The dock blur's pixel work, on images whose result can be worked out by hand. */
val DockBlurTest by testSuite {
    test("a bright line spreads 9 px each way under three radius 3 box blurs and keeps its brightness") {
        val width = 41
        val height = 3
        val pixels = IntArray(width * height) { if (it % width == 20) WHITE else BLACK }

        blur(pixels, width, height, radius = 3, rounded = true)

        val row = (0 until width).map { pixels[width + it] and 0xFF }
        withClue("row $row") {
            row[20 - 9] shouldBe 1
            row[20 + 9] shouldBe 1
            row[20 - 10] shouldBe 0
            row[20 + 10] shouldBe 0
            // Each of the 7, 13 and 19 pixels the three passes write rounds by half a level at most.
            abs(row.sum() - 255) shouldBeLessThanOrEqualTo 19
        }
    }

    test("the band keeps the rows from the dock's top less the blur's reach down to the bottom") {
        dockBandFirstRow(rows = 135, top = 0.6f, reach = 9) shouldBe 72
        dockBandFirstRow(rows = 135, top = 0.605f, reach = 9) shouldBe 72
        dockBandFirstRow(rows = 135, top = 0.05f, reach = 9) shouldBe 0
    }

    test("the box radius at an eighth of the screen comes closest to a 24 dp blur") {
        for (density in listOf(1f, 1.5f, 2f, 3f, 4f)) {
            // RenderEffect's blur of radius r has a sigma of 0.57735 r + 0.5; three box passes of radius b have a variance of b (b + 1).
            val wanted = 0.57735f * 24f * density + 0.5f

            fun sigma(radius: Int) = DOCK_BAKE_SCALE * sqrt(radius * (radius + 1f))
            val radius = dockBoxRadius(density)
            withClue("density $density gives radius $radius") {
                for (other in 1..12) abs(sigma(radius) - wanted) shouldBeLessThanOrEqualTo abs(sigma(other) - wanted)
            }
        }
        dockBoxRadius(2f) shouldBe 3
    }

    val picture = FakeImage()
    val thumbnail = FakeImage()
    val scrim = FakeImage()
    val sky = SkyPalette(top = 1, mid = 2, bottom = 3, glow = 4, sun = 0, sunX = 0.5f)
    val wallpaper = Wallpaper(picture = picture, caption = "Lake", sky = sky, thumbnail = thumbnail)
    val layout = WallpaperLayout(skyIntensity = 60)
    val screen = IntSize(1920, 1080)

    fun backdrop(
        paper: Wallpaper = wallpaper,
        wallpaperLayout: WallpaperLayout = layout,
        headerLightness: Float = 70f,
        cinematicScrim: ImageBitmap? = scrim,
        reordering: Boolean = false,
        size: IntSize = screen,
    ) = dockBackdropOf(paper, wallpaperLayout, headerLightness, cinematicScrim, reordering, size)

    test("each change of what the backdrop draws under the dock bakes the bands again") {
        val changes =
            mapOf(
                "a new picture" to backdrop(wallpaper.copy(picture = FakeImage(), thumbnail = FakeImage())),
                "a new sky" to backdrop(wallpaper.copy(sky = sky.copy(mid = 9))),
                "a brighter header under header_scrim auto" to backdrop(headerLightness = 75f),
                "the cinematic scrim" to backdrop(cinematicScrim = null),
                "reorder mode" to backdrop(reordering = true),
                "a new screen size" to backdrop(size = IntSize(1280, 720)),
            )
        for ((change, after) in changes) withClue(change) { after shouldNotBe backdrop() }
    }

    test("a change the backdrop does not draw keeps the bands") {
        backdrop(wallpaper.copy(caption = "Forest")) shouldBe backdrop()
        val off = layout.copy(headerScrim = HeaderScrim.Off)
        backdrop(wallpaperLayout = off, headerLightness = 75f) shouldBe backdrop(wallpaperLayout = off)
        val noSky = layout.copy(skyIntensity = 0)
        backdrop(wallpaper.copy(sky = sky.copy(mid = 9)), wallpaperLayout = noSky) shouldBe backdrop(wallpaperLayout = noSky)
    }

    fun band(source: CinematicTarget?) = DockBand(FakeImage(), top = 0, width = 1920, height = 360, source = source)

    test("a focus move back to a baked app finds its band, and the oldest app's band goes past the kept number") {
        val blur = DockBlur(cinematic = null)
        val a = CinematicTarget("a", null, Color.Red)
        val b = CinematicTarget("b", null, Color.Green)
        val c = CinematicTarget("c", null, Color.Blue)
        blur.reset(band(null), band(a))
        blur.holds(a).shouldBeTrue()
        blur.holds(b).shouldBeFalse()

        blur.put(band(b), keep = 2)
        blur.holds(a).shouldBeTrue()
        blur.put(band(c), keep = 2)

        blur.holds(a).shouldBeFalse()
        blur.holds(b).shouldBeTrue()
        blur.holds(c).shouldBeTrue()
        withClue("new art for an app is a new state to bake") { blur.holds(b.copy(art = FakeImage())).shouldBeFalse() }
    }
}

/** An image that only has an identity, for keys and bands that are compared and never drawn. */
private class FakeImage : ImageBitmap {
    override val width = 1
    override val height = 1
    override val colorSpace: ColorSpace = ColorSpaces.Srgb
    override val hasAlpha = false
    override val config = ImageBitmapConfig.Argb8888

    override fun readPixels(
        buffer: IntArray,
        startX: Int,
        startY: Int,
        width: Int,
        height: Int,
        bufferOffset: Int,
        stride: Int,
    ) = Unit

    override fun prepareToDraw() = Unit
}

private const val WHITE = (0xFF shl 24) or 0xFFFFFF
private const val BLACK = 0xFF shl 24
