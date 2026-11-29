package dev.niltsiar.tvhome.data.wallpaper

import android.graphics.Bitmap
import android.graphics.ColorSpace
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import de.infix.testBalloon.framework.core.TestConfig
import de.infix.testBalloon.framework.core.testSuite
import de.infix.testBalloon.integration.robolectric.RobolectricTestSuiteContent
import de.infix.testBalloon.integration.robolectric.robolectric
import de.infix.testBalloon.integration.robolectric.robolectricTestSuite
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.robolectric.RuntimeEnvironment
import java.io.File

val WallpaperDecoderTest by testSuite {
    robolectricTestSuite<WallpaperDecoderTestContent>("sdk 31", testConfig = TestConfig.robolectric { sdk = 31 })
}

class WallpaperDecoderTestContent :
    RobolectricTestSuiteContent({
        for (trueColor in listOf(true, false)) {
            test("a display p3 picture is decoded into srgb with true colour $trueColor") {
                val file = File(RuntimeEnvironment.getApplication().cacheDir, "p3.png")
                val p3 = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888, true, ColorSpace.get(ColorSpace.Named.DISPLAY_P3))
                p3.eraseColor(0xFFCC3322.toInt())
                file.outputStream().use { p3.compress(Bitmap.CompressFormat.PNG, 100, it) }

                val decoded = WallpaperDecoder(64, 36, trueColor, dim = 0, thumbnails = false).decode(file).shouldNotBeNull()

                decoded.picture.colorSpace shouldBe ColorSpaces.Srgb
            }
        }
    })
