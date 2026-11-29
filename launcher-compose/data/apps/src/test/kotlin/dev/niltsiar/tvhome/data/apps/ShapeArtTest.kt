package dev.niltsiar.tvhome.data.apps

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.IntRect
import de.infix.testBalloon.framework.core.TestConfig
import de.infix.testBalloon.framework.core.testSuite
import de.infix.testBalloon.integration.robolectric.RobolectricTestSuiteContent
import de.infix.testBalloon.integration.robolectric.robolectric
import de.infix.testBalloon.integration.robolectric.robolectricTestSuite
import io.kotest.matchers.shouldBe
import org.robolectric.RuntimeEnvironment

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
