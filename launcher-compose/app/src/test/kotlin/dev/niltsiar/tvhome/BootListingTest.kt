package dev.niltsiar.tvhome

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import de.infix.testBalloon.framework.core.TestConfig
import de.infix.testBalloon.framework.core.testSuite
import de.infix.testBalloon.integration.robolectric.RobolectricTestSuiteContent
import de.infix.testBalloon.integration.robolectric.robolectric
import de.infix.testBalloon.integration.robolectric.robolectricTestSuite
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import org.robolectric.RuntimeEnvironment

val BootListingTest by testSuite {
    robolectricTestSuite<BootListingTestContent>(
        "sdk 31",
        testConfig =
            TestConfig.robolectric {
                sdk = 31
                application = TvHomeApplication::class
            },
    )
}

class BootListingTestContent :
    RobolectricTestSuiteContent({
        test("every build asks for boot completed so hisense can list the launcher") {
            val app = RuntimeEnvironment.getApplication()
            val requested = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions

            requested.orEmpty().toList() shouldContain Manifest.permission.RECEIVE_BOOT_COMPLETED
        }

        test("without the boot listing property the boot receiver is built disabled") {
            val app = RuntimeEnvironment.getApplication()
            val receiver = ComponentName(app, BootListing::class.java)

            app.packageManager
                .getReceiverInfo(receiver, PackageManager.MATCH_DISABLED_COMPONENTS)
                .enabled
                .shouldBeFalse()
            app.packageManager
                .queryBroadcastReceivers(
                    Intent(Intent.ACTION_BOOT_COMPLETED).setPackage(app.packageName),
                    PackageManager.MATCH_DISABLED_COMPONENTS,
                ).map { it.activityInfo.name } shouldBe listOf(BootListing::class.java.name)
        }
    })
