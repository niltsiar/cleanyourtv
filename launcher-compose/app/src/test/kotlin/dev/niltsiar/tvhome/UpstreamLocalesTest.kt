package dev.niltsiar.tvhome

import android.app.Application
import android.content.res.Configuration
import de.infix.testBalloon.framework.core.TestConfig
import de.infix.testBalloon.framework.core.testSuite
import de.infix.testBalloon.integration.robolectric.RobolectricTestSuiteContent
import de.infix.testBalloon.integration.robolectric.robolectric
import de.infix.testBalloon.integration.robolectric.robolectricTestSuite
import io.kotest.assertions.withClue
import io.kotest.matchers.shouldBe
import org.robolectric.RuntimeEnvironment
import java.util.Locale
import dev.niltsiar.tvhome.feature.home.R as HomeR
import dev.niltsiar.tvhome.feature.library.R as LibraryR
import dev.niltsiar.tvhome.feature.settings.R as SettingsR
import dev.niltsiar.tvhome.service.keys.R as KeysR

val UpstreamLocalesTest by testSuite {
    robolectricTestSuite<UpstreamLocalesTestContent>(
        "sdk 31",
        testConfig =
            TestConfig.robolectric {
                sdk = 31
                application = Application::class
            },
    )
}

class UpstreamLocalesTestContent :
    RobolectricTestSuiteContent({
        test("a tv in greek japanese slovak or slovenian shows upstream's translation in every module") {
            val app = RuntimeEnvironment.getApplication()
            val ids =
                listOf(
                    R.string.no_inputs,
                    HomeR.string.live_tv,
                    LibraryR.string.app_library,
                    SettingsR.string.settings_title,
                    KeysR.string.panel_inputs,
                )
            // Upstream's text for the same English strings, in each locale's values folder.
            val upstream =
                mapOf(
                    "el" to listOf("Δεν βρέθηκαν είσοδοι", "Ζωντανή TV", "Βιβλιοθήκη εφαρμογών", "Ρυθμίσεις εκκίνησης", "Είσοδοι"),
                    "ja" to listOf("入力が見つかりません", "ライブTV", "アプリライブラリ", "ランチャー設定", "入力"),
                    "sk" to listOf("Nenašli sa žiadne vstupy", "Televízia", "Knižnica aplikácií", "Nastavenia spúšťača", "Vstupy"),
                    "sl" to listOf("Ni razpoložljivih vhodov", "TV v živo", "Knjižnica aplikacij", "Nastavitve zaganjalnika", "Vhodi"),
                )

            for ((tag, texts) in upstream) {
                val config = Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
                val resources = app.createConfigurationContext(config).resources
                withClue(tag) { ids.map(resources::getString) shouldBe texts }
            }
        }
    })
