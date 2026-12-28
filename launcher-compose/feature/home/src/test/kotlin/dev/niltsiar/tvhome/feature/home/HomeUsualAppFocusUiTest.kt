package dev.niltsiar.tvhome.feature.home

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import de.infix.testBalloon.framework.core.JUnit4RulesContext
import de.infix.testBalloon.framework.core.TestConfig
import de.infix.testBalloon.framework.core.testSuite
import de.infix.testBalloon.integration.robolectric.RobolectricTestSuiteContent
import de.infix.testBalloon.integration.robolectric.robolectric
import de.infix.testBalloon.integration.robolectric.robolectricTestSuite
import dev.niltsiar.tvhome.core.config.Look
import dev.niltsiar.tvhome.core.config.TvConfig
import dev.niltsiar.tvhome.core.designsystem.TvTheme
import dev.niltsiar.tvhome.core.model.AppEntry
import dev.niltsiar.tvhome.core.model.AppList
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flowOf

/** focus_habit_app on the real presenter and screen: which arrivals on Home put focus on the usual app's tile. */
val HomeUsualAppFocusUiTest by testSuite {
    robolectricTestSuite<HomeUsualAppFocusUiTestContent>(
        "sdk 31, 960x540 dp",
        testConfig =
            TestConfig.robolectric {
                sdk = 31
                qualifiers = "w960dp-h540dp-xhdpi"
            },
    )
}

class HomeUsualAppFocusUiTestContent :
    RobolectricTestSuiteContent({
        testFixture { HomeUsualAppFocusUiTestFixture() } asContextForEach {
            for (theme in Look.entries) {
                val named = if (theme == Look.Expressive) ", in Expressive" else ""

                test("an arrival from an app focuses the usual tile and scrolls it into view$named") {
                    testLook = theme

                    showHome(UsualAppFocus)

                    arriveFromApp()

                    compose.onNodeWithTag("tile:pkg.18").assertIsFocused().assertIsDisplayed()
                }

                test("an arrival from an app moves focus once, to the usual tile$named") {
                    testLook = theme

                    showHome(UsualAppFocus)
                    press(Key.DirectionRight)
                    focused.clear()
                    answer = CompletableDeferred()
                    arriveFromApp(settled = false)
                    compose.mainClock.advanceTimeBy(HABIT_ANSWER_MS)
                    answer.complete(Unit)
                    settle()

                    focused shouldBe listOf("pkg.18")
                }

                test("a key pressed right after an arrival moves focus from the tile that had it$named") {
                    testLook = theme

                    showHome(UsualAppFocus)
                    press(Key.DirectionRight)
                    answer = CompletableDeferred()
                    arriveFromApp(settled = false)
                    compose.mainClock.advanceTimeByFrame()
                    press(Key.DirectionRight)
                    answer.complete(Unit)
                    settle()

                    compose.onNodeWithTag("tile:pkg.3").assertIsFocused()
                }

                test("a key pressed while focus is on its way to the usual app keeps focus where the key put it$named") {
                    testLook = theme

                    showHome(UsualAppFocus)
                    answer = CompletableDeferred()
                    compose.mainClock.autoAdvance = false
                    arriveFromApp(settled = false)
                    compose.mainClock.advanceTimeBy(HABIT_ANSWER_MS)
                    answer.complete(Unit)
                    compose.mainClock.advanceTimeByFrame()
                    viewModel.uiState.value.focusRequest
                        ?.target shouldBe "pkg.18"
                    compose.onNodeWithTag("tile:pkg.1").assertIsFocused()
                    compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
                    compose.mainClock.autoAdvance = true
                    settle()

                    compose.onNodeWithTag("tile:pkg.2").assertIsFocused()
                }

                test("an arrival that starts the activity again focuses the usual tile$named") {
                    testLook = theme

                    showHome(UsualAppFocus)
                    press(Key.DirectionRight)
                    arriveFromApp(createdAgain = true)

                    compose.onNodeWithTag("tile:pkg.18").assertIsFocused()
                }

                test("the Home key while on Home focuses the first tile even with a usual app$named") {
                    testLook = theme

                    showHome(UsualAppFocus)
                    press(Key.DirectionRight)
                    press(Key.DirectionRight)
                    compose.onNodeWithTag("tile:pkg.3").assertIsFocused()

                    homePresses++
                    settle()

                    compose.onNodeWithTag("tile:pkg.1").assertIsFocused()
                }

                test("Back from an app keeps the remembered tile$named") {
                    testLook = theme

                    showHome(UsualAppFocus)
                    press(Key.DirectionRight)
                    press(Key.DirectionRight)

                    leaveForApp()
                    viewModel.onStarted()
                    settle()

                    compose.onNodeWithTag("tile:pkg.3").assertIsFocused()
                }

                test("a key pressed before the usual app is found keeps focus where it is$named") {
                    testLook = theme

                    showHome(UsualAppFocus)
                    answer = CompletableDeferred()
                    arriveFromApp()
                    compose.onNodeWithTag("tile:pkg.1").assertIsFocused()

                    press(Key.DirectionRight)
                    answer.complete(Unit)
                    settle()

                    compose.onNodeWithTag("tile:pkg.2").assertIsFocused()
                }

                for ((place, app) in listOf("dock" to "pkg.2", "grid" to "pkg.18")) {
                    test("an arrival from an app opened in the library focuses the usual tile in the $place and not the pill$named") {
                        testLook = theme

                        usual = app
                        showHome(UsualAppFocus.copy(appLibrary = true))
                        libraryOpen = true
                        settle()

                        answer = CompletableDeferred()
                        compose.mainClock.autoAdvance = false
                        arriveFromApp(settled = false)
                        compose.mainClock.advanceTimeBy(HABIT_ANSWER_MS)
                        compose.onNodeWithTag("tile:pkg.1").assertIsFocused().assertIsDisplayed()
                        answer.complete(Unit)
                        compose.mainClock.autoAdvance = true
                        settle()

                        compose.onNodeWithTag("tile:$app").assertIsFocused()
                    }
                }

                test("a usual app found only in the library leaves the first tile focused$named") {
                    testLook = theme

                    usual = "pkg.library"
                    showHome(UsualAppFocus.copy(appLibrary = true))

                    arriveFromApp()

                    compose.onNodeWithTag("tile:pkg.1").assertIsFocused()
                }

                test("with habit_hint off an arrival focuses the first tile$named") {
                    testLook = theme

                    showHome(UsualAppFocus.copy(habitHint = false))

                    arriveFromApp()

                    compose.onNodeWithTag("tile:pkg.1").assertIsFocused()
                }

                test("with focus_habit_app off an arrival focuses the first tile$named") {
                    testLook = theme

                    showHome(UsualAppFocus.copy(focusHabitApp = false))

                    arriveFromApp()

                    compose.onNodeWithTag("tile:pkg.1").assertIsFocused()
                }
            }
        }
    })

/** habit_hint and focus_habit_app on, six columns. */
private val UsualAppFocus = SixColumns.copy(habitHint = true, focusHabitApp = true)

/** A slow answer of the habit lookup: many frames, and within the wait for it. */
private const val HABIT_ANSWER_MS = 300L

private class HomeUsualAppFocusUiTestFixture : JUnit4RulesContext() {
    /** The look the test runs in. */
    var testLook = Look.Glass

    val compose = rule(createAndroidComposeRule<ComponentActivity>())

    val apps = (1..18).map { AppEntry(key = "pkg.$it", packageName = "pkg.$it", label = "App $it") }

    /** The usual app the habit lookup answers with, once [answer] completes. */
    var usual: String? = "pkg.18"

    var answer = CompletableDeferred(Unit)

    var homePresses by mutableIntStateOf(0)

    var arrivalPress by mutableIntStateOf(NO_ARRIVAL)

    /** A new value composes Home again over the same view model, as an activity created again does. */
    var activity by mutableIntStateOf(0)

    /** The App library is up; the Home key closes it. */
    var libraryOpen by mutableStateOf(false)

    /** The tiles that took focus, in order. */
    val focused = mutableListOf<String>()

    lateinit var viewModel: MoleculeHomeViewModel

    fun showHome(config: TvConfig) {
        val sources =
            sources(
                apps = flowOf(AppList(apps)),
                habit = {
                    answer.await()
                    usual
                },
            )
        compose.setContent {
            TvTheme(look = testLook) {
                viewModel = rememberHomeViewModel(sources, config)
                val state = viewModel.uiState.collectAsState()
                key(activity) {
                    HomeScreen(
                        state = { state.value },
                        layout = config.homeLayout(),
                        onFocus = {
                            focused += it
                            viewModel.onFocus(it)
                        },
                        onClick = {},
                        homePresses = { homePresses },
                        arrivalPress = { arrivalPress },
                        libraryOpen = { libraryOpen },
                        topBar = config.topBarLayout(),
                        actions = viewModel.actions,
                    )
                }
            }
        }
        // A TV has no touch screen; the native graphics mode starts in touch mode, where nothing takes key focus.
        compose.runOnUiThread {
            compose.activity.window.decorView
                .requestFocusFromTouch()
        }
        settle()
    }

    /** Home leaves for an app, and the Home key brings it back, as MainActivity reports an arrival from outside. */
    fun arriveFromApp(
        settled: Boolean = true,
        createdAgain: Boolean = false,
    ) {
        leaveForApp()
        if (createdAgain) activity++
        viewModel.onStarted()
        libraryOpen = false
        homePresses++
        arrivalPress = homePresses
        if (settled) settle()
    }

    fun leaveForApp() {
        viewModel.onStopped()
        settle()
    }

    fun settle() {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        settle()
    }
}
