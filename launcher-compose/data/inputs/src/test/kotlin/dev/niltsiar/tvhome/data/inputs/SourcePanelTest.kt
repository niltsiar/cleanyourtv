package dev.niltsiar.tvhome.data.inputs

import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import de.infix.testBalloon.framework.core.testSuite
import de.infix.testBalloon.integration.robolectric.RobolectricTestSuiteContent
import de.infix.testBalloon.integration.robolectric.robolectricTestSuite
import io.kotest.matchers.booleans.shouldBeFalse
import io.kotest.matchers.booleans.shouldBeTrue
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.robolectric.RuntimeEnvironment

val SourcePanelTest by testSuite {
    robolectricTestSuite<SourcePanelTestContent>("default sdk")
}

class SourcePanelTestContent :
    RobolectricTestSuiteContent({
        test("the panel is the component with its action and one int extra") {
            val intent =
                sourcePanelIntent(
                    service = "com.coocaa.tv/.ControlCenterService",
                    action = "com.coocaa.SHOW",
                    extra = "control_center_command = 100",
                )!!

            intent.component?.packageName shouldBe "com.coocaa.tv"
            intent.action shouldBe "com.coocaa.SHOW"
            intent.getIntExtra("control_center_command", -1) shouldBe 100
        }

        test("an extra that is not a number is left out and no service means no panel") {
            val intent = sourcePanelIntent(service = "a.b/.C", action = null, extra = "key=abc")!!

            intent.hasExtra("key").shouldBeFalse()
            sourcePanelIntent(service = null, action = null, extra = null).shouldBeNull()
        }

        test("a panel service the system does not start is not opened") {
            val app = RuntimeEnvironment.getApplication()
            // startService gives null when the component is missing.
            val missing =
                object : ContextWrapper(app) {
                    override fun startService(service: Intent): ComponentName? = null
                }

            openSourcePanel(missing, "com.tcl.tv/.SourcePanelService", null, null).shouldBeFalse()
            openSourcePanel(app, "com.tcl.tv/.SourcePanelService", null, null).shouldBeTrue()
            openSourcePanel(app, null, null, null).shouldBeFalse()
        }
    })
