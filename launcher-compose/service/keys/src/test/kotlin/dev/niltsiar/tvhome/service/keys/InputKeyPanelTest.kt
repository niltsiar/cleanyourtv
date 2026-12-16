package dev.niltsiar.tvhome.service.keys

import android.content.ComponentName
import android.content.Intent
import android.view.KeyEvent
import de.infix.testBalloon.framework.core.TestConfig
import de.infix.testBalloon.framework.core.testSuite
import de.infix.testBalloon.integration.robolectric.RobolectricTestSuiteContent
import de.infix.testBalloon.integration.robolectric.robolectric
import de.infix.testBalloon.integration.robolectric.robolectricTestSuite
import dev.niltsiar.tvhome.core.config.TvConfig
import dev.niltsiar.tvhome.core.model.LauncherIntents
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.shouldBe
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowContextImpl

/** startService gives null, as Android does for a component that is not installed. */
@Implements(className = "android.app.ContextImpl")
class ShadowServiceNotStarted : ShadowContextImpl() {
    @Implementation
    public override fun startService(service: Intent): ComponentName? = null
}

/** The shadow above must not reach the suites that share the default sandbox. */
private object InputKeyPanelSandbox

val InputKeyPanelTest by testSuite {
    robolectricTestSuite<InputKeyPanelTestContent>(
        "sdk 31",
        testConfig =
            TestConfig.robolectric {
                sdk = 31
                application = ConfigApplication::class
                shadows += ShadowServiceNotStarted::class
                portableClasses += InputKeyPanelSandbox::class
            },
    )
}

class InputKeyPanelTestContent :
    RobolectricTestSuiteContent({
        test("a source panel the system does not start leaves the input key to the stock switcher") {
            val app = RuntimeEnvironment.getApplication()
            SharedPresses.reset()
            val service = Robolectric.setupService(KeyService::class.java)
            try {
                service.start(TvConfig(inputKeyKeycodes = listOf(4100), sourcePanelService = "com.tcl.tv/.SourcePanelService"))

                service.handleKey(KeyEvent(1_000, 1_000, KeyEvent.ACTION_DOWN, 4100, 0)).shouldBeTrue()
                service.handleKey(KeyEvent(1_000, 1_100, KeyEvent.ACTION_UP, 4100, 0)).shouldBeTrue()

                shadowOf(app).nextStartedActivity?.action shouldBe LauncherIntents.VIEW_INPUTS
            } finally {
                service.onDestroy()
            }
        }
    })
