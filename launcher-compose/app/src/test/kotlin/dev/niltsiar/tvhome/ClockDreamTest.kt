package dev.niltsiar.tvhome

import android.service.dreams.DreamService
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import de.infix.testBalloon.framework.core.TestConfig
import de.infix.testBalloon.framework.core.testSuite
import de.infix.testBalloon.integration.robolectric.RobolectricTestSuiteContent
import de.infix.testBalloon.integration.robolectric.robolectric
import de.infix.testBalloon.integration.robolectric.robolectricTestSuite
import io.kotest.matchers.shouldBe
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers

val ClockDreamTest by testSuite {
    robolectricTestSuite<ClockDreamTestContent>(
        "sdk 31",
        testConfig =
            TestConfig.robolectric {
                sdk = 31
                application = TvHomeApplication::class
            },
    )
}

class ClockDreamTestContent :
    RobolectricTestSuiteContent({
        /** A dream that is playing. The system hands the service its window, so the test lends it an activity's. */
        fun playing(): ClockDream {
            val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
            shadowOf(activity.application).grantPermissions("${activity.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
            return Robolectric.buildService(ClockDream::class.java).create().get().apply {
                ReflectionHelpers.setField(DreamService::class.java, this, "mWindow", activity.window)
                onAttachedToWindow()
                onDreamingStarted()
            }
        }

        test("a dream that stops before its window goes ends its lifecycle") {
            val dream = playing()
            dream.lifecycle.currentState shouldBe Lifecycle.State.RESUMED

            dream.onDreamingStopped()
            dream.lifecycle.currentState shouldBe Lifecycle.State.STARTED
            dream.onDetachedFromWindow()
            dream.lifecycle.currentState shouldBe Lifecycle.State.DESTROYED
        }

        test("a dream whose window goes first stops without a crash") {
            val dream = playing()

            dream.onDetachedFromWindow()
            dream.onDreamingStopped()

            dream.lifecycle.currentState shouldBe Lifecycle.State.DESTROYED
        }
    })
