package dev.niltsiar.tvhome.data.apps

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.IntRect
import de.infix.testBalloon.framework.core.TestConfig
import de.infix.testBalloon.framework.core.testSuite
import de.infix.testBalloon.integration.robolectric.RobolectricTestSuiteContent
import de.infix.testBalloon.integration.robolectric.robolectric
import de.infix.testBalloon.integration.robolectric.robolectricTestSuite
import io.kotest.matchers.ints.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import org.robolectric.RuntimeEnvironment
import kotlin.math.abs

val ShapeArtTest by testSuite {
    test("the fill is the colour of a flat border") {
        borderFill(IntArray(40) { 0xFF2B4C7E.toInt() }) shouldBe 0xFF2B4C7E.toInt()
    }

    test("the fill weighs each border pixel by its alpha, so clear corners do not darken it") {
        val border = IntArray(40) { if (it < 4) 0x00000000 else 0xFFE8A33D.toInt() } + IntArray(4) { 0x80FFFFFF.toInt() }

        // 36 pixels of E8A33D at alpha 255 and 4 white ones at 128: red (36 x 255 x 232 + 4 x 128 x 255) / 9692 = 233.2,
        // green 167.9, blue 71.2.
        borderFill(border) shouldBe 0xFFE9A847.toInt()
    }

    test("a border that is all clear fills with black, as a tile shows behind clear art") {
        borderFill(IntArray(40)) shouldBe 0xFF000000.toInt()
    }

    // A 200 px square with a 160 x 90 banner at (20, 40): the fill reaches 20 px left and right, 40 px above, 70 below.
    val side = 200
    val box = IntRect(20, 40, 180, 130)

    /** The square with a banner in [box] whose pixel at ([x], [y]) inside it is [colour], clear round it. */
    fun square(colour: (x: Int, y: Int) -> Int): IntArray =
        IntArray(side * side) { i ->
            val x = i % side - box.left
            val y = i / side - box.top
            if (x in 0 until box.width && y in 0 until box.height) colour(x, y) else 0
        }

    fun grey(level: Int): Int = (0xFF shl 24) or (level shl 16) or (level shl 8) or level

    fun step(
        a: Int,
        b: Int,
    ): Int = listOf(16, 8, 0).maxOf { abs(((a shr it) and 0xFF) - ((b shr it) and 0xFF)) }

    // A horizontal ramp from black to white, and a diagonal one from black at the top left to light grey at the bottom
    // right, as Plezy's banner has; the second also has clear corner pixels, as a rounded banner does.
    val gradients =
        mapOf(
            "horizontal" to { x: Int, _: Int -> grey(x * 255 / 159) },
            "diagonal, clear corners" to { x: Int, y: Int ->
                val corner = (x == 0 || x == 159) && (y == 0 || y == 89)
                if (corner) 0 else grey((x + y) * 200 / 248)
            },
        )

    for ((name, banner) in gradients) {
        test("the fill next to a $name gradient banner continues its edge, a step of at most 2 levels") {
            val pixels = square(banner)
            fillAround(pixels, side, box)

            val pairs =
                (box.left until box.right).flatMap { x ->
                    listOf(
                        x to box.top to (x to box.top - 1),
                        x to box.bottom - 1 to (x to box.bottom),
                    )
                } +
                    (box.top until box.bottom).flatMap { y ->
                        listOf(
                            box.left to y to (box.left - 1 to y),
                            box.right - 1 to y to (box.right to y),
                        )
                    }
            val worst = pairs.maxOf { (edge, out) -> step(pixels[edge.second * side + edge.first], pixels[out.second * side + out.first]) }

            worst shouldBeLessThanOrEqual 2
            pixels.all { it ushr 24 == 0xFF } shouldBe true
        }

        test("far from a $name gradient banner, at the square's edge, the fill is the mean of its border") {
            val before = square(banner)
            val border =
                (box.left until box.right).flatMap { x -> listOf(before[box.top * side + x], before[(box.bottom - 1) * side + x]) } +
                    (box.top until box.bottom).flatMap { y -> listOf(before[y * side + box.left], before[y * side + box.right - 1]) }
            val mean = borderFill(border.toIntArray())
            val pixels = before.copyOf()
            fillAround(pixels, side, box)

            val rim = (0 until side).flatMap { i -> listOf(i to 0, i to side - 1, 0 to i, side - 1 to i) }
            rim.maxOf { (x, y) -> step(pixels[y * side + x], mean) } shouldBeLessThanOrEqual 2
        }
    }

    robolectricTestSuite<ShapeArtTestContent>("sdk 31", testConfig = TestConfig.robolectric { sdk = 31 })
}

class ShapeArtTestContent :
    RobolectricTestSuiteContent({
        val red = 0xFFC81E28.toInt()
        val blue = 0xFF1428C8.toInt()
        val green = 0xFF1EA03C.toInt()

        /** A 160 x 90 banner: a 4 px [red] frame round [blue], its four corner pixels clear. */
        fun banner(): BitmapDrawable {
            val bitmap = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888)
            for (y in 0 until 90) {
                for (x in 0 until 160) {
                    val frame = x < 4 || y < 4 || x >= 156 || y >= 86
                    bitmap.setPixel(x, y, if (frame) red else blue)
                }
            }
            for ((x, y) in listOf(0 to 0, 159 to 0, 0 to 89, 159 to 89)) bitmap.setPixel(x, y, Color.TRANSPARENT)
            return BitmapDrawable(RuntimeEnvironment.getApplication().resources, bitmap)
        }

        fun pixels(art: androidx.compose.ui.graphics.ImageBitmap): Bitmap = art.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)

        test("a banner lies whole in the box its shape gives, on its edge colour, clear corners filled too") {
            var asked = 0f
            val art =
                pixels(
                    shapeArtFrom(banner(), 200) { aspect ->
                        asked = aspect
                        IntRect(20, 40, 180, 130)
                    },
                )

            asked shouldBe 160f / 90f
            mapOf(
                "the banner's middle" to art.getPixel(100, 85),
                "its frame's left end" to art.getPixel(21, 85),
                "its frame's right end" to art.getPixel(178, 85),
                "its clear corner" to art.getPixel(20, 40),
                "the square's corner" to art.getPixel(0, 0),
                "under the banner" to art.getPixel(100, 180),
            ) shouldBe
                mapOf(
                    "the banner's middle" to blue,
                    "its frame's left end" to red,
                    "its frame's right end" to red,
                    "its clear corner" to red,
                    "the square's corner" to red,
                    "under the banner" to red,
                )
        }

        test("a banner with a flat border looks as it did on one flat fill, within 1 level") {
            val flat = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(flat)
            banner().apply { setBounds(20, 40, 180, 130) }.draw(canvas)
            canvas.drawColor(red, PorterDuff.Mode.DST_OVER)
            val art = pixels(shapeArtFrom(banner(), 200) { IntRect(20, 40, 180, 130) })

            val worst =
                (0 until 200 * 200).maxOf { i ->
                    val a = art.getPixel(i % 200, i / 200)
                    val b = flat.getPixel(i % 200, i / 200)
                    listOf(24, 16, 8, 0).maxOf { abs(((a shr it) and 0xFF) - ((b shr it) and 0xFF)) }
                }
            worst shouldBeLessThanOrEqual 1
        }

        test("an icon still covers the square, with no fill") {
            val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(green)
            bitmap.setPixel(0, 0, Color.TRANSPARENT)
            val icon = BitmapDrawable(RuntimeEnvironment.getApplication().resources, bitmap)

            val art = pixels(shapeArtFrom(icon, 200) { error("an icon asks for no box") })

            (art.getPixel(100, 100) to art.getPixel(0, 0)) shouldBe (green to Color.TRANSPARENT)
            art.getPixel(199, 199) shouldBe green
        }
    })
