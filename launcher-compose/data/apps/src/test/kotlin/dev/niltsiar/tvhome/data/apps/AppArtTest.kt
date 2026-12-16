package dev.niltsiar.tvhome.data.apps

import android.app.Application
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import de.infix.testBalloon.framework.core.TestConfig
import de.infix.testBalloon.framework.core.testSuite
import de.infix.testBalloon.integration.robolectric.RobolectricTestSuiteContent
import de.infix.testBalloon.integration.robolectric.robolectric
import de.infix.testBalloon.integration.robolectric.robolectricTestSuite
import dev.niltsiar.tvhome.core.config.TvConfig
import io.kotest.assertions.withClue
import io.kotest.matchers.ints.shouldBeGreaterThan
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.robolectric.RuntimeEnvironment

val AppArtTest by testSuite {
    robolectricTestSuite<AppArtTestContent>("sdk 31", testConfig = TestConfig.robolectric { sdk = 31 })
}

class AppArtTestContent :
    RobolectricTestSuiteContent({
        testFixture {
            object {
                val app: Application = RuntimeEnvironment.getApplication()
                val provider = PackageManagerAppsProvider(app, MutableStateFlow(TvConfig()))
            }
        } asContextForEach {
            test("a tv app gets its tile art at the size asked for") {
                installTvApp(app, "com.tv.app")

                val art = runBlocking { provider.art("com.tv.app", 192, 108) }!!

                (art.width to art.height) shouldBe (192 to 108)
            }

            test("an app without a tv entry point has no art") {
                runBlocking { provider.art("com.not.installed", 192, 108) }.shouldBeNull()
            }

            test("a white icon with a thin red mark gives a red accent, not a grey one") {
                // The mark is 1/80 of the art wide, as thin as the red marks of a white Netflix or YouTube banner.
                val mark =
                    object : Drawable() {
                        private val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.RED }

                        override fun draw(canvas: Canvas) {
                            canvas.drawColor(Color.WHITE)
                            val left = bounds.exactCenterX()
                            canvas.drawRect(left, bounds.top.toFloat(), left + bounds.width() / 80f, bounds.bottom.toFloat(), red)
                        }

                        override fun setAlpha(alpha: Int) = Unit

                        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

                        @Deprecated("Deprecated in Java")
                        override fun getOpacity() = PixelFormat.OPAQUE
                    }
                val activity =
                    ActivityInfo().apply {
                        packageName = "com.mark"
                        name = "com.mark.Main"
                        applicationInfo = ApplicationInfo().apply { packageName = "com.mark" }
                    }

                val accent = TileImages(app, 192, 108).load(activity) { mark }.accent

                withClue("accent ${Integer.toHexString(accent)}") { (Color.red(accent) - Color.green(accent)) shouldBeGreaterThan 80 }
            }
        }
    })
