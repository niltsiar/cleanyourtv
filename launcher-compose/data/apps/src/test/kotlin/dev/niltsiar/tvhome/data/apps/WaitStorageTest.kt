package dev.niltsiar.tvhome.data.apps

import android.content.Intent
import android.net.Uri
import android.os.Looper
import de.infix.testBalloon.framework.core.TestConfig
import de.infix.testBalloon.framework.core.testSuite
import de.infix.testBalloon.integration.robolectric.RobolectricTestSuiteContent
import de.infix.testBalloon.integration.robolectric.robolectric
import de.infix.testBalloon.integration.robolectric.robolectricTestSuite
import dev.niltsiar.tvhome.core.config.TvConfig
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.time.Duration

val WaitStorageTest by testSuite {
    robolectricTestSuite<WaitStorageTestContent>("sdk 31", testConfig = TestConfig.robolectric { sdk = 31 })
}

class WaitStorageTestContent :
    RobolectricTestSuiteContent({
        fun context() = RuntimeEnvironment.getApplication()

        fun started(waitStorage: Boolean): PackageManagerAppsProvider {
            // The system sends MEDIA_MOUNTED, and its uid passes the not-exported receivers' permission check.
            shadowOf(context()).grantPermissions("${context().packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
            return PackageManagerAppsProvider(context(), MutableStateFlow(TvConfig(waitStorage = waitStorage))).apply { onStart() }
        }

        fun PackageManagerAppsProvider.loads() = runBlocking { changes.first() }

        fun mount() {
            context().sendBroadcast(Intent(Intent.ACTION_MEDIA_MOUNTED, Uri.parse("file:///storage/usb")))
            shadowOf(Looper.getMainLooper()).idle()
        }

        fun wait(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

        test("with wait_storage the first storage mount loads the tiles once, and nothing after it") {
            val provider = started(waitStorage = true)
            val before = provider.loads()

            mount()
            provider.loads() shouldBe before + 1
            mount()
            provider.onStop()
            provider.onStart()
            wait(10_000)
            provider.loads() shouldBe before + 1
        }

        test("with wait_storage and no mount the tiles load once 10 s after Home started") {
            val provider = started(waitStorage = true)
            val before = provider.loads()

            wait(9_900)
            provider.loads() shouldBe before
            wait(200)
            provider.loads() shouldBe before + 1
            mount()
            provider.loads() shouldBe before + 1
        }

        test("without wait_storage a storage mount and the 10 s load nothing") {
            val provider = started(waitStorage = false)
            val before = provider.loads()

            mount()
            wait(10_100)
            provider.loads() shouldBe before
        }
    })
