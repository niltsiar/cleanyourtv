package dev.niltsiar.tvhome.data.apps

import de.infix.testBalloon.framework.core.TestConfig
import de.infix.testBalloon.framework.core.testSuite
import de.infix.testBalloon.integration.robolectric.RobolectricTestSuiteContent
import de.infix.testBalloon.integration.robolectric.robolectric
import de.infix.testBalloon.integration.robolectric.robolectricTestSuite
import dev.niltsiar.tvhome.core.config.TvConfig
import dev.niltsiar.tvhome.core.model.AppList
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.robolectric.RuntimeEnvironment

val AppstoreTileTest by testSuite {
    robolectricTestSuite<AppstoreTileTestContent>("sdk 31", testConfig = TestConfig.robolectric { sdk = 31 })
}

class AppstoreTileTestContent :
    RobolectricTestSuiteContent({
        test("the Fire TV Appstore gets a tv tile from its FIND_LAUNCH activity though it has no leanback activity") {
            val context = RuntimeEnvironment.getApplication()
            installTvApp(context, "a.tv")
            installAppstore(context)
            val provider = PackageManagerAppsProvider(context, MutableStateFlow(TvConfig()))

            val tiles: AppList = runBlocking { withTimeout(30_000) { provider.apps.first() } }

            tiles.apps.map { it.key to it.leanback } shouldBe listOf("a.tv/.Main" to true, APPSTORE_KEY to true)
        }
    })
