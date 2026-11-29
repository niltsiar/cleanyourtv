package dev.niltsiar.tvhome.feature.home

import androidx.activity.ComponentActivity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import de.infix.testBalloon.framework.core.JUnit4RulesContext
import de.infix.testBalloon.framework.core.TestConfig
import de.infix.testBalloon.framework.core.testSuite
import de.infix.testBalloon.integration.robolectric.RobolectricTestSuiteContent
import de.infix.testBalloon.integration.robolectric.robolectric
import de.infix.testBalloon.integration.robolectric.robolectricTestSuite
import dev.niltsiar.tvhome.core.config.ExpressiveTile
import dev.niltsiar.tvhome.core.config.GlassStyle
import dev.niltsiar.tvhome.core.config.Look
import dev.niltsiar.tvhome.core.config.TvConfig
import dev.niltsiar.tvhome.core.designsystem.FocusedShape
import dev.niltsiar.tvhome.core.designsystem.TvTheme
import dev.niltsiar.tvhome.core.designsystem.focus.ownPixels
import dev.niltsiar.tvhome.core.designsystem.focus.sameOwnPixels
import dev.niltsiar.tvhome.core.designsystem.focusStyle
import dev.niltsiar.tvhome.core.designsystem.golden.assertMatchesGolden
import dev.niltsiar.tvhome.core.designsystem.golden.bands
import dev.niltsiar.tvhome.core.designsystem.motion
import dev.niltsiar.tvhome.core.designsystem.rememberFocusedShape
import dev.niltsiar.tvhome.core.model.AppEntry
import dev.niltsiar.tvhome.core.model.AppList
import dev.niltsiar.tvhome.core.model.InputConnection
import dev.niltsiar.tvhome.core.model.InputsMenu
import dev.niltsiar.tvhome.core.model.NetworkLink
import dev.niltsiar.tvhome.core.model.NetworkState
import dev.niltsiar.tvhome.core.model.ShelfItem
import dev.niltsiar.tvhome.core.model.ShelfKind
import dev.niltsiar.tvhome.core.model.ShelfPoster
import dev.niltsiar.tvhome.core.model.Wallpaper
import io.kotest.assertions.withClue
import io.kotest.matchers.floats.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Golden images of Home in each look on the real presenter and screen (docs/testing.md, "Golden tests"). */
val HomeGoldenTest by testSuite {
    robolectricTestSuite<HomeGoldenTestContent>(
        "sdk 31, 960x540 dp",
        testConfig =
            TestConfig.robolectric {
                sdk = 31
                qualifiers = "w960dp-h540dp-xhdpi"
            },
    )
}

class HomeGoldenTestContent :
    RobolectricTestSuiteContent({
        testFixture { HomeGoldenFixture() } asContextForEach {
            for (look in Look.entries) {
                val x = TvConfig(look = look)
                val prefix = if (look == Look.Expressive) "expressive-" else ""
                val named = if (look == Look.Expressive) ", in Expressive" else ""

                test("home with focus on the dock$named") {
                    showHome(x)
                    golden("${prefix}dock-focus")
                }

                if (look == Look.Expressive) {
                    test("home with focus on the dock, in Expressive with the cinch tile") {
                        showHome(x.copy(expressiveTile = ExpressiveTile.Cinch))
                        golden("expressive-dock-focus-cinch")
                    }

                    test("home with dock glass, in Expressive") {
                        showHome(x.copy(dockGlass = true))
                        golden("expressive-dock-glass")
                    }

                    for (opacity in listOf(30, 100)) {
                        test("home with dock opacity $opacity, in Expressive") {
                            showHome(x.copy(dockOpacity = opacity))
                            golden("expressive-dock-opacity-$opacity")
                        }
                    }
                }

                test("home with focus in the grid$named") {
                    showHome(x)
                    press(Key.DirectionDown)
                    compose.onNodeWithTag("tile:pkg.5").assertIsFocused()
                    golden("${prefix}grid-focus")
                }

                test("cinematic home with art$named") {
                    showHome(x.copy(cinematicHome = true), heroArt = { art(it) })
                    golden("${prefix}cinematic-art")
                }

                test("cinematic home without art$named") {
                    showHome(x.copy(cinematicHome = true))
                    golden("${prefix}cinematic-no-art")
                }

                test("cinematic home over a bright picture$named") {
                    showHome(x.copy(cinematicHome = true), wallpaper = brightPicture)
                    golden("${prefix}cinematic-bright")
                }

                test("the app highlights shelf$named") {
                    showHome(x.copy(cinematicHome = true, appShelf = true, appShelfSources = listOf("pkg.1")), heroArt = { art(it) })
                    compose.onNodeWithTag("shelf:card:0").assertExists()
                    golden("${prefix}app-shelf")
                }

                if (look == Look.Expressive) {
                    val watched = x.copy(cinematicHome = true, appShelf = true, appShelfSources = listOf("pkg.1"))

                    test("app highlights with watched cards and one without, in Expressive") {
                        showHome(watched, heroArt = { art(it) }, shelfItems = WatchedItems)
                        compose.onNodeWithTag("shelf:card:2").assertExists()
                        golden("expressive-app-shelf-watched")
                    }

                    test("a watched card with focus beside one without, in Expressive") {
                        showHome(watched, heroArt = { art(it) }, shelfItems = WatchedItems)
                        press(Key.DirectionUp)
                        compose.onNodeWithTag("shelf:card:0").assertIsFocused()
                        golden("expressive-app-shelf-watched-focus")
                    }
                }

                test("a tile menu open$named") {
                    showHome(x)
                    press(Key.Menu)
                    compose.onNodeWithTag("menu").assertExists()
                    golden("${prefix}tile-menu")
                }

                test("the inputs list with a connected input$named") {
                    showHome(x)
                    inputsRequests++
                    settle()
                    compose.onNodeWithTag("menu").assertExists()
                    golden("${prefix}inputs-list")
                }

                test("the inputs list with night mode off$named") {
                    showHome(x, dark = false)
                    inputsRequests++
                    settle()
                    compose.onNodeWithTag("menu").assertExists()
                    golden("${prefix}inputs-list-light")
                }

                test("reorder mode$named") {
                    showHome(x)
                    press(Key.Menu)
                    press(Key.DirectionDown)
                    press(Key.DirectionCenter)
                    compose.onNodeWithTag("reorder:hint").assertExists()
                    golden("${prefix}reorder")
                }

                if (look == Look.Expressive) {
                    test("a tile menu 0, 80 and 160 ms after a held ok opens it, in Expressive") {
                        showHome(x)
                        compose.onRoot().performKeyInput { keyDown(Key.DirectionCenter) }
                        while (compose.onAllNodesWithTag("menu").fetchSemanticsNodes().isEmpty()) compose.mainClock.advanceTimeByFrame()
                        val opened = compose.mainClock.currentTime
                        for (ms in listOf(0L, 80L, 160L)) {
                            while (compose.mainClock.currentTime - opened < ms) compose.mainClock.advanceTimeByFrame()
                            golden("expressive-tile-menu-burst-${ms}ms")
                        }
                    }

                    test("the inputs list 0, 80 and 160 ms after ok on its button opens it, in Expressive") {
                        showHome(x)
                        press(Key.DirectionUp)
                        compose.onNodeWithContentDescription("Inputs").assertIsFocused()
                        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
                        while (compose.onAllNodesWithTag("menu").fetchSemanticsNodes().isEmpty()) compose.mainClock.advanceTimeByFrame()
                        val opened = compose.mainClock.currentTime
                        for (ms in listOf(0L, 80L, 160L)) {
                            while (compose.mainClock.currentTime - opened < ms) compose.mainClock.advanceTimeByFrame()
                            golden("expressive-inputs-list-grow-${ms}ms")
                        }
                    }

                    test("a dock move between a red and a blue app 110 ms in and settled, in Expressive") {
                        val accents = listOf(Color(0xFFE0453A), Color(0xFF2F9FD8))
                        showHome(
                            x.copy(cinematicHome = true),
                            apps = eighteenApps.mapIndexed { i, app -> accents.getOrNull(i)?.let { app.copy(accent = it) } ?: app },
                        )
                        compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
                        compose.mainClock.advanceTimeBy(110)
                        golden("expressive-tide-110ms")
                        settle()
                        golden("expressive-tide-settled")
                    }

                    for (tile in ExpressiveTile.entries) {
                        val variant = tile.name.lowercase()
                        test(
                            "a tile menu open, in Expressive with the $variant tile, leaves no art outside the shape the spotlight rings",
                        ) {
                            lateinit var focused: FocusedShape
                            showHome(x.copy(expressiveTile = tile), probe = { focused = rememberFocusedShape() })
                            press(Key.Menu)
                            compose.onNodeWithTag("menu").assertExists()
                            val bounds = compose.onNodeWithTag("tile:pkg.1").fetchSemanticsNode().boundsInRoot
                            val rest = with(compose.density) { TileCorner.toPx() }
                            val outline = focused.outline(RoundedCornerShape(TileCorner), bounds.size, LayoutDirection.Ltr, compose.density)
                            val radius =
                                outline
                                    .shouldBeInstanceOf<Outline.Rounded>()
                                    .roundRect.topLeftCornerRadius.x
                            // Half way across the spotlight's ring, past the shape: on the corner's diagonal, and beside the tile.
                            val across = with(compose.density) { 1.dp.toPx() }
                            val inset = radius - (radius + across) / sqrt(2f)
                            val shot = compose.onRoot().captureToImage().toPixelMap()
                            val corner = shot[(bounds.left + inset).toInt(), (bounds.top + inset).toInt()]
                            val beside = shot[(bounds.left - across).toInt(), bounds.center.y.toInt()]

                            withClue("the sampled corner lies inside the art's rest corner") {
                                (rest - inset) * sqrt(2f) shouldBeLessThan rest - 1f
                            }
                            val apart =
                                maxOf(abs(corner.red - beside.red), abs(corner.green - beside.green), abs(corner.blue - beside.blue))
                            withClue("corner $corner, beside $beside") { apart shouldBeLessThan 0.02f }
                        }
                    }

                    test("a tile menu open, in Expressive with the cinch tile") {
                        showHome(x.copy(expressiveTile = ExpressiveTile.Cinch))
                        press(Key.Menu)
                        compose.onNodeWithTag("menu").assertExists()
                        golden("expressive-tile-menu-cinch")
                    }

                    test("reorder mode, in Expressive with the cinch tile") {
                        showHome(x.copy(expressiveTile = ExpressiveTile.Cinch))
                        press(Key.Menu)
                        press(Key.DirectionDown)
                        press(Key.DirectionCenter)
                        compose.onNodeWithTag("reorder:hint").assertExists()
                        golden("expressive-reorder-cinch")
                    }
                }

                test("an input tile in the dock$named") {
                    showHome(
                        x.copy(inputTiles = true),
                        apps = listOf(eighteenApps[0], PlayStationTile) + eighteenApps.drop(1),
                        inputs = playStationInputs(),
                    )
                    golden("${prefix}input-tiles")
                }

                test("tile faces with names under them on a glass dock$named") {
                    showHome(
                        x.copy(alwaysShowNames = true, dockGlass = true, inputTiles = true),
                        apps = faces,
                        inputs = playStationInputs(InputConnection.Standby),
                    )
                    golden("${prefix}tile-faces")
                }

                test("the habit mark$named") {
                    showHome(x.copy(habitHint = true), habit = "pkg.3")
                    golden("${prefix}habit-mark")
                }

                test("the grid edges and the more cue$named") {
                    showHome(x, apps = apps(30))
                    press(Key.DirectionDown)
                    press(Key.DirectionDown)
                    golden("${prefix}grid-edges-more-cue")
                }

                test("the top bar online with focus on it$named") {
                    showHome(x)
                    press(Key.DirectionUp)
                    golden("${prefix}top-bar-online")
                }

                test("the top bar with the sleep pill$named") {
                    showHome(x.copy(sleepTimer = true), sleepMinutesLeft = 25)
                    compose.onNodeWithTag("sleep_timer").assertExists()
                    golden("${prefix}top-bar-sleep")
                }

                val status = x.copy(wifiStatusColor = true, wifiStatusWarnings = true, iconOnlyButtons = false, reorderButton = true)

                test("the top bar with a VPN up and reorder on$named") {
                    showHome(status, network = NetworkState(NetworkLink.Wifi, ssid = "Home", validated = true, vpn = true))
                    press(Key.Menu)
                    press(Key.DirectionDown)
                    press(Key.DirectionCenter)
                    golden("${prefix}top-bar-vpn-reorder")
                }

                test("the top bar without internet and its VPN down$named") {
                    showHome(status.copy(vpnApp = "pkg.18"), network = NetworkState(NetworkLink.Wifi, ssid = "Home", validated = false))
                    golden("${prefix}top-bar-no-internet")
                }

                test("home with night mode off and a tile menu open$named") {
                    showHome(x, dark = false)
                    press(Key.Menu)
                    compose.onNodeWithTag("menu").assertExists()
                    golden("${prefix}night-off-tile-menu")
                }

                for (style in listOf(GlassStyle.Rim, GlassStyle.Halo)) {
                    test("home with glass style ${style.name}$named") {
                        showHome(x.copy(glassStyle = style))
                        golden("${prefix}glass-style-${style.name.lowercase()}")
                    }
                }
            }
        }
    })

/**
 * The shape-shift hero on Expressive's cinematic Home: the focused app's art in its shape, clear of the top bar and the dock;
 * a dock move morphs the shape, at once without animations, and with reduced motion the shape jumps while the art still
 * cross-fades. Glass draws none. Its art is a flat colour that nothing else on these screens has, so its pixels can be told.
 */
val ShapeHeroUiTest by testSuite {
    robolectricTestSuite<ShapeHeroUiTestContent>(
        "sdk 31, 960x540 dp",
        testConfig =
            TestConfig.robolectric {
                sdk = 31
                qualifiers = "w960dp-h540dp-xhdpi"
            },
    )
}

class ShapeHeroUiTestContent :
    RobolectricTestSuiteContent({
        testFixture { HomeGoldenFixture() } asContextForEach {
            val cinematic = TvConfig(look = Look.Expressive, cinematicHome = true)
            val green = Color(0xFF00FF33)
            val blue = Color(0xFF1A4DFF)

            fun flat(
                colour: Color,
                side: Int,
            ) = bands(side, side, listOf(colour))

            /** The top of the dock, in px. */
            fun HomeGoldenFixture.dockTop(): Int =
                with(compose.density) {
                    compose
                        .onNodeWithTag("dock")
                        .getBoundsInRoot()
                        .top
                        .roundToPx()
                }

            /** The pixels above the dock whose green or blue stands [least] above their red: the hero's art. */
            fun HomeGoldenFixture.heroPixels(least: Float = 0.4f): Set<Int> {
                val screen = compose.onRoot().captureToImage().toPixelMap()
                val top = dockTop()
                return buildSet {
                    for (y in 0 until top) {
                        for (x in 0 until screen.width) {
                            val c = screen[x, y]
                            if (maxOf(c.green, c.blue) - c.red > least) add(y * screen.width + x)
                        }
                    }
                }
            }

            /** How many pixels are in one of the two sets and not the other. */
            fun apart(
                one: Set<Int>,
                other: Set<Int>,
            ) = (one - other).size + (other - one).size

            test("the hero shows the focused app's art in its shape, clear of the top bar and the dock") {
                showHome(cinematic, heroArt = { art(it) }, heroShapeArt = { _, side, _ -> flat(green, side) })
                val pixels = heroPixels()
                val width = compose.onRoot().captureToImage().width
                val clear = with(compose.density) { 24.dp.roundToPx() }
                val topBarBottom = with(compose.density) { 76.dp.roundToPx() }
                withClue("hero pixels") { (pixels.size > 10_000) shouldBe true }
                val rows = pixels.map { it / width }
                withClue("top ${rows.min()} under the top bar's $topBarBottom px") { (rows.min() >= topBarBottom + clear) shouldBe true }
                withClue("bottom ${rows.max()} over the dock's ${dockTop()} px") { (rows.max() < dockTop() - clear) shouldBe true }
                withClue("on the side away from the text") { (pixels.minOf { it % width } > width / 2) shouldBe true }
            }

            val navy = Color(0xFF1B2A4A)
            val magenta = Color(0xFFFF00FF)

            /** The px of a wordmark that runs from 2 % to 98 % of a wide banner, the last [wideBanner] made. */
            var wordmark = 0

            /** A 16:9 banner's art as the loader makes it: navy with a magenta wordmark, in the box [box] gives it, on navy. */
            fun wideBanner(
                side: Int,
                box: (Float) -> IntRect,
            ): ImageBitmap {
                val banner = box(16f / 9f)
                val left = banner.left + (banner.width * 0.02f).roundToInt()
                val right = banner.right - (banner.width * 0.02f).roundToInt()
                val top = banner.top + (banner.height * 0.1f).roundToInt()
                val bottom = banner.bottom - (banner.height * 0.1f).roundToInt()
                wordmark = (right - left) * (bottom - top)
                return ImageBitmap(side, side).also { image ->
                    val canvas = Canvas(image)
                    canvas.drawRect(Rect(0f, 0f, side.toFloat(), side.toFloat()), Paint().apply { color = navy })
                    canvas.drawRect(
                        Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat()),
                        Paint().apply { color = magenta },
                    )
                }
            }

            test("the hero over the cinematic art, in Expressive, shows a wide banner whole in its shape") {
                showHome(cinematic, heroArt = { art(it) }, heroShapeArt = { _, side, box -> wideBanner(side, box) })
                val screen = compose.onRoot().captureToImage().toPixelMap()
                var shown = 0
                for (y in 0 until dockTop()) {
                    for (x in screen.width / 2 until screen.width) {
                        val c = screen[x, y]
                        if (c.red - c.green > 0.5f && c.blue - c.green > 0.5f) shown++
                    }
                }
                withClue("wordmark px shown of $wordmark") { shown shouldBe wordmark }
                golden("expressive-cinematic-hero")
            }

            test("a dock move draws the shape between its two ends") {
                showHome(cinematic, heroShapeArt = { _, side, _ -> flat(green, side) })
                val start = heroPixels()
                compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
                compose.mainClock.advanceTimeBy(64)
                val middle = heroPixels()
                settle()
                val end = heroPixels()
                withClue("the two apps' shapes differ") { (apart(start, end) > 5_000) shouldBe true }
                withClue("the middle is not the first shape") { (apart(middle, start) > 2_000) shouldBe true }
                withClue("the middle is not the last shape") { (apart(middle, end) > 2_000) shouldBe true }
            }

            test("with animations off a dock move shows the next shape at once") {
                showHome(cinematic.copy(animations = false), heroShapeArt = { _, side, _ -> flat(green, side) })
                val start = heroPixels()
                compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
                compose.mainClock.advanceTimeBy(64)
                val soon = heroPixels()
                settle()
                val end = heroPixels()
                withClue("the two apps' shapes differ") { (apart(start, end) > 5_000) shouldBe true }
                withClue("64 ms in it is the last shape") { (apart(soon, end) < 200) shouldBe true }
            }

            test("with reduced motion the shape jumps and the art cross-fades") {
                showHome(
                    cinematic.copy(reducedMotion = true),
                    heroShapeArt = { key, side, _ -> flat(if (key == "pkg.1") green else blue, side) },
                )
                compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
                compose.mainClock.advanceTimeBy(64)
                val soon = heroPixels()
                val soonImage = compose.onRoot().captureToImage().toPixelMap()
                settle()
                val end = heroPixels()
                val endImage = compose.onRoot().captureToImage().toPixelMap()
                withClue("64 ms in it is the last shape") { (apart(soon, end) < 200) shouldBe true }
                val mixed =
                    end.count { i ->
                        soonImage[i % endImage.width, i / endImage.width] !=
                            endImage[i % endImage.width, i / endImage.width]
                    }
                withClue("64 ms in the art is still mixing") { (mixed > end.size / 2) shouldBe true }
            }

            val withCards = cinematic.copy(appShelf = true, appShelfSources = listOf("pkg.1"))

            /** The app list with pkg.1, the app focus starts on, named [label]. */
            fun HomeGoldenFixture.titled(label: String) = eighteenApps.map { if (it.key == "pkg.1") it.copy(label = label) else it }

            /** The bounds in px of the tagged node. */
            fun HomeGoldenFixture.pxBounds(tag: String): IntRect =
                with(compose.density) {
                    val bounds = compose.onNodeWithTag(tag).getBoundsInRoot()
                    IntRect(bounds.left.roundToPx(), bounds.top.roundToPx(), bounds.right.roundToPx(), bounds.bottom.roundToPx())
                }

            fun HomeGoldenFixture.clearance() = with(compose.density) { 24.dp.roundToPx() }

            test("with the app's cards row shown no hero pixel lies in the row or within 24 dp above it") {
                showHome(withCards, heroShapeArt = { _, side, _ -> flat(green, side) })
                val row = (0..2).map { pxBounds("shelf:card:$it") }
                val width = compose.onRoot().captureToImage().width
                val limit = row.minOf { it.top } - clearance()
                val inRow = heroPixels().filter { it / width >= limit }
                withClue("hero pixels at or under $limit px") { inRow.size shouldBe 0 }
            }

            test("an app without cards shows the hero in the 462 px square it has without the row") {
                showHome(withCards, heroShapeArt = { _, side, _ -> flat(green, side) })
                press(Key.DirectionRight)
                val pixels = heroPixels()
                val width = compose.onRoot().captureToImage().width
                val xs = pixels.map { it % width }
                val ys = pixels.map { it / width }
                // pkg.2's shape as it draws in the square (1362, 200, 1824, 662) of a Home without the app shelf.
                withClue("x ${xs.min()}..${xs.max()}, y ${ys.min()}..${ys.max()}") {
                    (
                        abs(
                            xs.min() - 1438,
                        ) <= 1 && abs(xs.max() - 1797) <= 1 && abs(ys.min() - 225) <= 1 && abs(ys.max() - 586) <= 1
                    ) shouldBe
                        true
                }
            }

            fun HomeGoldenFixture.cardsUp() = compose.onAllNodesWithTag("shelf:card:0").fetchSemanticsNodes().isNotEmpty()

            test("on a dock app whose cards left the hero no room when last read, the hero fades out in its shape before the cards come") {
                showHome(withCards, heroShapeArt = { _, side, _ -> flat(green, side) })
                withClue("hero pixels with pkg.1's cards up") { heroPixels().size shouldBe 0 }
                press(Key.DirectionRight)
                val second = heroPixels(least = 0.1f)
                withClue("hero pixels on pkg.2") { (second.size > 10_000) shouldBe true }

                compose.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
                compose.mainClock.advanceTimeBy(96)
                val moved = apart(heroPixels(least = 0.1f), second)
                withClue("$moved px apart from pkg.2's shape while it fades") { (moved < 200) shouldBe true }
                compose.mainClock.advanceTimeBy(SHELF_HOLD_MS - 196)

                withClue("pkg.1's cards up") { cardsUp() shouldBe false }
                withClue("hero pixels before pkg.1's cards come") { heroPixels().size shouldBe 0 }
            }

            test("the next app's hero waits until a cards row that left it no room has faded out") {
                showHome(withCards, heroShapeArt = { _, side, _ -> flat(green, side) })
                compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
                compose.mainClock.advanceTimeBy(176)

                withClue("pkg.1's cards fading out") { cardsUp() shouldBe true }
                withClue("faint hero pixels under the fading row") { heroPixels(least = 0.15f).size shouldBe 0 }
                settle()
                withClue("hero pixels once the row is gone") { (heroPixels().size > 10_000) shouldBe true }
            }

            for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
                test("a title that runs past the text box moves the hero 24 dp clear of it, $direction") {
                    showHome(cinematic, apps = titled(LONG_TITLE), heroShapeArt = {
                        _,
                        side,
                        _,
                        ->
                        flat(green, side)
                    }, direction = direction)
                    val title = pxBounds("shelf:name")
                    val width = compose.onRoot().captureToImage().width
                    val xs = heroPixels().map { it % width }
                    withClue("hero pixels beside a title ${title.width} px wide") { (xs.size > 10_000) shouldBe true }
                    if (direction == LayoutDirection.Ltr) {
                        withClue("hero from ${xs.min()} px, title to ${title.right} px") {
                            (xs.min() >= title.right + clearance()) shouldBe
                                true
                        }
                    } else {
                        withClue("hero to ${xs.max()} px, title from ${title.left} px") {
                            (xs.max() < title.left - clearance()) shouldBe
                                true
                        }
                    }
                }
            }

            test("a title that leaves under 160 dp hides the hero for that app, and the next app shows it") {
                showHome(cinematic, apps = titled(LONGER_TITLE), heroShapeArt = { _, side, _ -> flat(green, side) })
                val title = pxBounds("shelf:name")
                withClue("title width ${title.width} px") { heroPixels().size shouldBe 0 }
                press(Key.DirectionRight)
                withClue("hero pixels on the next app") { (heroPixels().size > 10_000) shouldBe true }
            }

            test("glass draws no hero") {
                showHome(cinematic.copy(look = Look.Glass), heroShapeArt = { _, side, _ -> flat(green, side) })
                heroPixels().size shouldBe 0
            }
        }
    })

/**
 * No half-themed Home: in each scene every tagged node, the leaves Home draws, draws differently in its bounds once the look
 * switches live from Glass to Expressive. Metrics are the same in both looks, so the bounds are read once, in Glass.
 */
val HomeLeafLookTest by testSuite {
    robolectricTestSuite<HomeLeafLookTestContent>(
        "sdk 31, 960x540 dp",
        testConfig =
            TestConfig.robolectric {
                sdk = 31
                qualifiers = "w960dp-h540dp-xhdpi"
            },
    )
}

class HomeLeafLookTestContent :
    RobolectricTestSuiteContent({
        testFixture { HomeGoldenFixture() } asContextForEach {
            val scenes: Map<String, HomeGoldenFixture.() -> Unit> =
                mapOf(
                    "home with focus on the dock" to { showHome() },
                    "home with names under the tiles" to { showHome(TvConfig(alwaysShowNames = true), apps = apps(30)) },
                    "tile faces on a glass dock with the habit mark" to {
                        showHome(
                            TvConfig(alwaysShowNames = true, dockGlass = true, inputTiles = true, habitHint = true),
                            apps = faces,
                            inputs = playStationInputs(InputConnection.Standby),
                            habit = "pkg.light",
                        )
                    },
                    "cinematic home with art" to { showHome(TvConfig(cinematicHome = true), heroArt = { art(it) }) },
                    "cinematic home over a bright picture" to { showHome(TvConfig(cinematicHome = true), wallpaper = brightPicture) },
                    "the app shelf" to {
                        showHome(TvConfig(appShelf = true))
                        press(Key.DirectionUp)
                    },
                    "a tile menu open" to {
                        showHome()
                        press(Key.Menu)
                    },
                    "reorder mode" to {
                        showHome()
                        press(Key.Menu)
                        press(Key.DirectionDown)
                        press(Key.DirectionCenter)
                    },
                    "the inputs list" to {
                        showHome()
                        inputsRequests++
                        settle()
                    },
                    "the top bar with the sleep pill and focus on it" to {
                        showHome(TvConfig(sleepTimer = true), sleepMinutesLeft = 25)
                        press(Key.DirectionUp)
                    },
                )
            for ((scene, show) in scenes) {
                test("every tagged leaf of $scene draws differently in Expressive than in Glass") {
                    show()
                    val glass = compose.onRoot().captureToImage().toPixelMap()
                    // A node outside the screen draws nothing there in either look.
                    val screen = Rect(0f, 0f, glass.width.toFloat(), glass.height.toFloat())
                    val leaves =
                        leafBounds()
                            .mapValues { (_, all) -> all.map { it.intersect(screen) }.filterNot { it.isEmpty } }
                            .filterValues { it.isNotEmpty() }
                    look = Look.Expressive
                    settle()
                    val expressive = compose.onRoot().captureToImage().toPixelMap()

                    // A leaf that shows nothing over its ground in either look, as under an opaque panel, is not compared.
                    val same =
                        leaves
                            .filter { (_, bounds) ->
                                val shown = bounds.map { glass.ownPixels(it) to expressive.ownPixels(it) }.filter { it.first.isNotEmpty() }
                                shown.isNotEmpty() && shown.all { (a, b) -> sameOwnPixels(a, b) }
                            }.keys
                    withClue("of $leaves") { same shouldBe emptySet() }
                }
            }
        }
    })

/** The corner of Home's tiles at rest. */
private val TileCorner = 12.dp

/** A title about 680 dp wide in the cinematic voice, and one about 740 dp. */
private const val LONG_TITLE = "Wonderful Streams 2"
private const val LONGER_TITLE = "Wonderful Streams Box"

/** The App highlights of the other scenes: three posters, none watched. */
private val ShelfItems =
    listOf(
        ShelfItem(packageName = "pkg.1", title = "Severance", kind = ShelfKind.Continue, posterUri = "content://pkg.1/1"),
        ShelfItem(packageName = "pkg.1", title = "Andor", kind = ShelfKind.Next, posterUri = "content://pkg.1/2"),
        ShelfItem(packageName = "pkg.1", title = "Silo", kind = ShelfKind.Next, posterUri = "content://pkg.1/3"),
    )

/** Severance watched 40 %, Andor with no position, and Silo, a text card without a poster, watched 70 %. */
private val WatchedItems =
    listOf(
        ShelfItem(
            "pkg.1",
            "Severance",
            ShelfKind.Continue,
            positionMs = 1_440_000,
            durationMs = 3_600_000,
            posterUri = "content://pkg.1/1",
        ),
        ShelfItem("pkg.1", "Andor", ShelfKind.Next, posterUri = "content://pkg.1/2"),
        ShelfItem("pkg.1", "Silo", ShelfKind.Continue, positionMs = 2_520_000, durationMs = 3_600_000),
    )

/** The house seed of the Expressive scenes, the warm one the design-system goldens use. */
private val Ember = Color(0xFFFF6A3D)

private fun hue(n: Int) = Color.hsv((n * 47f) % 360f, 0.55f, 0.75f)

/** Apps 1 to [count], each with a two-band banner of its own hues. */
private fun apps(count: Int) =
    (1..count).map {
        AppEntry(key = "pkg.$it", packageName = "pkg.$it", label = "App $it", image = bands(32, 18, listOf(hue(it), hue(it + 3))))
    }

/** The hero art of tile [key]. */
private fun art(key: String) = bands(64, 36, listOf(Color(0xFF203A60), hue(key.length), Color(0xFFB0603A)))

private class HomeGoldenFixture : JUnit4RulesContext() {
    val compose = rule(createAndroidComposeRule<ComponentActivity>())

    /** The look Home draws in: the config's when [showHome] runs, and switched live after that. */
    var look by mutableStateOf(Look.Glass)

    var inputsRequests by mutableIntStateOf(0)

    val eighteenApps = apps(18)

    /** A plain banner, a light one, an icon, a text tile, an input tile asleep and a banner with its own name, then more apps. */
    val faces =
        listOf(
            AppEntry("pkg.1", "pkg.1", "Text App"),
            AppEntry(
                "pkg.light",
                "pkg.light",
                "Light App",
                image = bands(32, 18, listOf(Color(0xFFF4F1E8), Color(0xFFE0E6EE))),
                lightArt = true,
            ),
            AppEntry(
                "pkg.icon",
                "pkg.icon",
                "Icon App",
                image = bands(32, 18, listOf(Color(0xFF2E7D6B), Color(0xFF7FD1B9))),
                iconArt = true,
            ),
            PlayStationTile,
            AppEntry(
                "pkg.home",
                "pkg.home",
                "Home App",
                image = bands(32, 18, listOf(Color(0xFF3A2A6E), Color(0xFF8A5AC8))),
                homeLauncher = true,
            ),
        ) + eighteenApps.drop(5)

    val picture = bands(64, 36, listOf(Color(0xFF1B2F4A), Color(0xFF345C7A), Color(0xFF7A8F6A), Color(0xFFC09060)))

    /** A wallpaper bright enough behind the title that the hero scrim and the subtitle pill come on. */
    val brightPicture = bands(64, 36, listOf(Color(0xFFF4F1E8), Color(0xFFE6EEF4), Color(0xFFF2E4D0), Color(0xFFE0ECDC)))

    fun showHome(
        config: TvConfig = TvConfig(),
        dark: Boolean = true,
        apps: List<AppEntry> = eighteenApps,
        inputs: InputsMenu = FourPorts,
        habit: String? = null,
        sleepMinutesLeft: Int? = null,
        network: NetworkState = NetworkState(NetworkLink.Wifi, ssid = "Home", validated = true),
        heroArt: suspend (String) -> ImageBitmap? = { null },
        heroShapeArt: suspend (String, Int, (Float) -> IntRect) -> ImageBitmap? = { _, _, _ -> null },
        wallpaper: ImageBitmap = picture,
        shelfItems: List<ShelfItem> = ShelfItems,
        direction: LayoutDirection = LayoutDirection.Ltr,
        probe: @Composable () -> Unit = {},
    ) {
        val poster = ShelfPoster(bands(18, 27, listOf(Color(0xFF5A2E6E), Color(0xFFD08A3A))))
        val sources =
            sources(
                apps = flowOf(AppList(apps)),
                network = flowOf(network),
                wallpaper = flowOf(Wallpaper(picture = wallpaper, thumbnail = wallpaper)),
                inputs = flowOf(inputs),
                libraryCount = flowOf(apps.size),
                habit = { habit },
                timeMillis = { Evening.toEpochSecond(ZoneOffset.UTC) * 1_000 },
                sleepTimerAvailable = { sleepMinutesLeft != null },
                sleepMinutesLeft = flowOf(sleepMinutesLeft),
                shelfItems = { shelfItems },
                shelfPoster = { _, _, _ -> poster },
            )
        look = config.look
        compose.mainClock.autoAdvance = false
        // A TV has no touch screen; the native graphics mode starts in touch mode, where nothing takes key focus.
        compose.runOnUiThread {
            compose.activity.window.decorView
                .requestFocusFromTouch()
        }
        compose.setContent {
            CompositionLocalProvider(LocalBakeDispatcher provides Dispatchers.Unconfined, LocalLayoutDirection provides direction) {
                TvTheme(
                    look = look,
                    seed = { Ember },
                    motion = config.motion(),
                    focusStyle = config.focusStyle(),
                    expressiveTile = config.expressiveTile,
                    darkTheme = dark,
                ) {
                    probe()
                    val viewModel = rememberHomeViewModel(sources, config, mutableListOf())
                    val state = viewModel.uiState.collectAsState()
                    HomeScreen(
                        state = { state.value },
                        layout = config.homeLayout(),
                        onFocus = viewModel::onFocus,
                        onClick = viewModel::onClick,
                        topBar = config.topBarLayout(),
                        wallpaperLayout = config.wallpaperLayout(),
                        shelfLayout = config.shelfLayout(),
                        dockLook = config.dockLook(),
                        heroArt = heroArt,
                        heroShapeArt = heroShapeArt,
                        actions = viewModel.actions,
                        inputsRequests = { inputsRequests },
                        onOpenShelfItem = viewModel::onOpenShelfItem,
                        shelfPoster = sources.shelfPoster,
                        onShelfRoom = viewModel::onShelfRoom,
                    )
                }
            }
        }
        settle()
        compose.onNodeWithTag("tile:pkg.1").assertIsFocused()
    }

    /** Moves the test clock past every focus spring, fade and shelf hold. */
    fun settle() {
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
    }

    fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        settle()
    }

    /** The bounds in the root of each tagged node, by tag, of every node that has a tag and a size. */
    fun leafBounds(): Map<String, List<Rect>> =
        compose
            .onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.TestTag), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .filter { it.config[SemanticsProperties.TestTag].isNotEmpty() && !it.boundsInRoot.isEmpty }
            .groupBy({ it.config[SemanticsProperties.TestTag] }, { it.boundsInRoot })

    fun golden(scene: String) =
        compose
            .onRoot()
            .captureToImage()
            .assertMatchesGolden("HomeGoldenTest", scene)
}
