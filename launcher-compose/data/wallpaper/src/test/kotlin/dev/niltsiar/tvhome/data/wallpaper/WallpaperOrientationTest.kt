package dev.niltsiar.tvhome.data.wallpaper

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import de.infix.testBalloon.framework.core.TestConfig
import de.infix.testBalloon.framework.core.testSuite
import de.infix.testBalloon.integration.robolectric.RobolectricTestSuiteContent
import de.infix.testBalloon.integration.robolectric.robolectric
import de.infix.testBalloon.integration.robolectric.robolectricTestSuite
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import org.robolectric.RuntimeEnvironment
import java.io.File

val WallpaperOrientationTest by testSuite {
    robolectricTestSuite<WallpaperOrientationTestContent>("sdk 31", testConfig = TestConfig.robolectric { sdk = 31 })
}

/** Each photo is saved so that, turned as its tag says, it is 64x36 with a red left half and a blue right half. */
class WallpaperOrientationTestContent :
    RobolectricTestSuiteContent({
        for (
        (name, tag, degrees) in
        listOf(
            Triple("untagged", null, 0),
            Triple("rotate 90", ExifInterface.ORIENTATION_ROTATE_90, 90),
            Triple("rotate 180", ExifInterface.ORIENTATION_ROTATE_180, 180),
            Triple("rotate 270", ExifInterface.ORIENTATION_ROTATE_270, 270),
        )
        ) {
            for (dim in listOf(0, 50)) {
                test("a $name photo fills the screen upright with dim $dim") {
                    val decoded = WallpaperDecoder(64, 36, trueColor = true, dim, thumbnails = false).decode(photo(tag, degrees))

                    decoded.shouldNotBeNull().picture.halves() shouldBe "64x36 red blue"
                }
            }

            test("the thumbnail of a $name photo is upright") {
                WallpaperThumbnail.decode(photo(tag, degrees), 32, 18).shouldNotBeNull().halves() shouldBe "32x18 red blue"
            }
        }
    })

private fun photo(
    tag: Int?,
    degrees: Int,
): File {
    val sideways = degrees % 180 != 0
    val saved = Bitmap.createBitmap(if (sideways) 36 else 64, if (sideways) 64 else 36, Bitmap.Config.ARGB_8888)
    with(Canvas(saved)) {
        // The upright picture, turned back by what the tag asks for, about the centre.
        translate(saved.width / 2f, saved.height / 2f)
        rotate(-degrees.toFloat())
        drawRect(-32f, -18f, 0f, 18f, Paint().apply { color = Color.RED })
        drawRect(0f, -18f, 32f, 18f, Paint().apply { color = Color.BLUE })
    }
    val file = File(RuntimeEnvironment.getApplication().cacheDir, "photo-$degrees.jpg")
    file.outputStream().use { saved.compress(Bitmap.CompressFormat.JPEG, 100, it) }
    if (tag != null) {
        ExifInterface(file.path).run {
            setAttribute(ExifInterface.TAG_ORIENTATION, tag.toString())
            saveAttributes()
        }
    }
    return file
}

/** The size, and the stronger of red and blue in the middle of the left and the right half. */
private fun ImageBitmap.halves(): String {
    val pixels = asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
    val colours =
        listOf(width / 4, width * 3 / 4).map { x ->
            pixels.getPixel(x, height / 2).let { if (Color.red(it) > Color.blue(it)) "red" else "blue" }
        }
    return "${width}x$height ${colours.joinToString(" ")}"
}
