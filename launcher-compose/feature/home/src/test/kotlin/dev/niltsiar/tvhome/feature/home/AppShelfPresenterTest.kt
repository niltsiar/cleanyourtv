package dev.niltsiar.tvhome.feature.home

import app.cash.molecule.RecompositionMode
import app.cash.molecule.moleculeFlow
import de.infix.testBalloon.framework.core.TestConfig
import de.infix.testBalloon.framework.core.testScope
import de.infix.testBalloon.framework.core.testSuite
import dev.niltsiar.tvhome.core.config.TvConfig
import dev.niltsiar.tvhome.core.model.NowPlayingItem
import dev.niltsiar.tvhome.core.model.ShelfItem
import dev.niltsiar.tvhome.core.model.ShelfKind
import dev.niltsiar.tvhome.core.model.nowPlayingCard
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import java.util.Locale

private fun item(title: String) = ShelfItem(packageName = "pkg.2", title = title, kind = ShelfKind.Continue)

private fun song(
    title: String,
    pkg: String = "pkg.2",
) = NowPlayingItem(pkg, title, "Disturbed", paused = false, art = null)

/** app_shelf on the presenter: when a dock tile's shelf is read, what it shows, the cache, and OK on a card. */
@OptIn(ExperimentalCoroutinesApi::class)
val AppShelfPresenterTest by testSuite(testConfig = TestConfig.testScope(isEnabled = true)) {
    testFixture {
        object {
            val events = Channel<HomeEvent>(Channel.UNLIMITED)
            val effects = mutableListOf<HomeEffect>()
            val reads = mutableListOf<String>()

            /** Every state the presenter emits, in order. */
            val states = mutableListOf<HomeUiState>()
            val published = mutableMapOf("pkg.2" to listOf(item("Severance"), item("Andor")), "pkg.3" to emptyList())
            val config = MutableStateFlow(SixColumns.copy(appShelf = true, appShelfSources = listOf("pkg.2", "pkg.3/history", "pkg.8")))

            /** The session each package has, made on its first read; [sessionReads] lists the packages read. */
            val sessions = mutableMapOf<String, MutableStateFlow<NowPlayingItem?>>()
            val sessionReads = mutableListOf<String>()

            fun session(pkg: String) = sessions.getOrPut(pkg) { MutableStateFlow(null) }

            /** Home with a layout that has [room] for the cards, which the screen reports as it first lays out. */
            fun TestScope.home(room: Boolean = true): StateFlow<HomeUiState> {
                val sources =
                    sources(
                        shelfItems = { pkg ->
                            reads += pkg
                            published[pkg].orEmpty()
                        },
                        nowPlaying = { pkg ->
                            sessionReads += pkg
                            session(pkg)
                        },
                    )
                val flow =
                    moleculeFlow(RecompositionMode.Immediate) {
                        homePresenter(events.receiveAsFlow(), sources, config, { effects += it }, Locale.ENGLISH, "EEEE d MMMM")
                    }
                if (room) events.trySend(HomeEvent.ShelfRoom(true))
                return flow.onEach { states += it }.stateIn(backgroundScope, SharingStarted.Eagerly, HomeUiState()).also { runCurrent() }
            }

            suspend fun TestScope.send(event: HomeEvent) {
                events.send(event)
                runCurrent()
            }

            suspend fun TestScope.focus(key: String) = send(HomeEvent.Focus(key))

            fun TestScope.pass(millis: Long) {
                advanceTimeBy(millis)
                runCurrent()
            }

            fun configure(change: TvConfig.() -> TvConfig) {
                config.value = config.value.change()
            }
        }
    } asContextForEach {
        test("a dock tile with ticked sources shows its shelf once it has held focus for 600 ms") {
            with(it.testScope) {
                val home = home()
                focus("pkg.2")

                pass(SHELF_HOLD_MS - 1)
                reads.shouldBeEmpty()
                home.value.appShelf.shouldBeNull()

                pass(1)
                reads shouldBe listOf("pkg.2")
                home.value.appShelf shouldBe AppShelf("pkg.2", published.getValue("pkg.2"))
            }
        }

        test("moving along the dock faster than the hold reads nothing") {
            with(it.testScope) {
                val home = home()
                for (key in listOf("pkg.2", "pkg.3", "pkg.2", "pkg.3", "pkg.2")) {
                    focus(key)
                    pass(SHELF_HOLD_MS - 100)
                }

                reads.shouldBeEmpty()
                home.value.appShelf.shouldBeNull()
            }
        }

        test("moving to another dock tile with ticked sources takes the first shelf away at once") {
            with(it.testScope) {
                val home = home()
                focus("pkg.2")
                pass(SHELF_HOLD_MS)

                focus("pkg.3")

                home.value.appShelf.shouldBeNull()
            }
        }

        test("with app_shelf off a held dock tile reads nothing and shows no shelf") {
            with(it.testScope) {
                configure { copy(appShelf = false) }
                val home = home()
                focus("pkg.2")
                pass(10 * SHELF_HOLD_MS)

                reads.shouldBeEmpty()
                home.value.appShelf.shouldBeNull()
            }
        }

        test("until the screen says the layout has room for the cards, a held dock tile reads nothing") {
            with(it.testScope) {
                val home = home(room = false)
                focus("pkg.2")
                pass(10 * SHELF_HOLD_MS)

                reads.shouldBeEmpty()
                home.value.appShelf.shouldBeNull()
            }
        }

        test("a dock tile whose launch_actions switch to an input reads nothing, its app's sources ticked or not") {
            with(it.testScope) {
                configure { copy(launchActions = mapOf("pkg.2" to "input:HW2")) }
                val home = home()
                focus("pkg.2")
                pass(10 * SHELF_HOLD_MS)

                reads.shouldBeEmpty()
                home.value.appShelf.shouldBeNull()
            }
        }

        test("a dock tile whose app has no ticked source reads nothing") {
            with(it.testScope) {
                val home = home()
                focus("pkg.4")
                pass(10 * SHELF_HOLD_MS)

                reads.shouldBeEmpty()
                home.value.appShelf.shouldBeNull()
            }
        }

        test("a grid tile reads nothing and shows no shelf, its sources ticked or not") {
            with(it.testScope) {
                val home = home()
                focus("pkg.8")
                pass(10 * SHELF_HOLD_MS)

                reads.shouldBeEmpty()
                home.value.appShelf.shouldBeNull()
            }
        }

        test("an app that publishes nothing shows no shelf") {
            with(it.testScope) {
                val home = home()
                focus("pkg.3")
                pass(SHELF_HOLD_MS)

                reads shouldBe listOf("pkg.3")
                home.value.appShelf.shouldBeNull()
            }
        }

        test("a package is read once, and again after home comes to the front") {
            with(it.testScope) {
                val home = home()
                focus("pkg.2")
                pass(SHELF_HOLD_MS)
                focus("pkg.3")
                pass(SHELF_HOLD_MS)
                focus("pkg.2")
                pass(SHELF_HOLD_MS)
                reads shouldBe listOf("pkg.2", "pkg.3")

                send(HomeEvent.Stopped)
                send(HomeEvent.Started)

                reads shouldBe listOf("pkg.2", "pkg.3", "pkg.2")
                home.value.appShelf shouldBe AppShelf("pkg.2", published.getValue("pkg.2"))
            }
        }

        test("a dock tile whose last read found cards expects them from the first state it has focus in, until the read") {
            with(it.testScope) {
                val home = home()
                focus("pkg.2")
                pass(SHELF_HOLD_MS)
                focus("pkg.3")
                home.value.cardsExpected.shouldBeNull()
                pass(SHELF_HOLD_MS)

                states.clear()
                focus("pkg.2")
                states.filter { it.focusedKey == "pkg.2" }.map { it.cardsExpected }.distinct() shouldBe listOf("pkg.2")
                pass(SHELF_HOLD_MS - 1)
                home.value.cardsExpected shouldBe "pkg.2"
                home.value.appShelf.shouldBeNull()

                pass(1)
                home.value.cardsExpected.shouldBeNull()
                home.value.appShelf shouldBe AppShelf("pkg.2", published.getValue("pkg.2"))

                focus("pkg.3")
                home.value.cardsExpected.shouldBeNull()
            }
        }

        test("a dock tile whose cards were gone at its last read expects none") {
            with(it.testScope) {
                val home = home()
                focus("pkg.2")
                pass(SHELF_HOLD_MS)
                published["pkg.2"] = emptyList()
                send(HomeEvent.Stopped)
                send(HomeEvent.Started)
                home.value.appShelf.shouldBeNull()

                focus("pkg.3")
                pass(SHELF_HOLD_MS)
                focus("pkg.2")

                home.value.cardsExpected.shouldBeNull()
            }
        }

        test("a change of the ticked sources reads the shown shelf again") {
            with(it.testScope) {
                home()
                focus("pkg.2")
                pass(SHELF_HOLD_MS)

                configure { copy(appShelfSources = listOf("pkg.2")) }
                runCurrent()

                reads shouldBe listOf("pkg.2", "pkg.2")
            }
        }

        test("with now_playing off a held dock tile reads no session, even one that plays") {
            with(it.testScope) {
                session("pkg.2").value = song("The Sound of Silence")
                val home = home()
                focus("pkg.2")
                pass(10 * SHELF_HOLD_MS)

                sessionReads.shouldBeEmpty()
                home.value.appShelf shouldBe AppShelf("pkg.2", published.getValue("pkg.2"))
            }
        }

        test("what the app plays leads its shelf, ahead of the items it publishes") {
            with(it.testScope) {
                configure { copy(nowPlaying = true) }
                val playing = song("The Sound of Silence")
                session("pkg.2").value = playing
                val home = home()
                focus("pkg.2")
                pass(SHELF_HOLD_MS)

                sessionReads shouldBe listOf("pkg.2")
                home.value.appShelf shouldBe AppShelf("pkg.2", listOf(nowPlayingCard(playing)) + published.getValue("pkg.2"))
            }
        }

        test("a track change updates the leading card while the tile keeps focus, with no new read") {
            with(it.testScope) {
                configure { copy(nowPlaying = true) }
                session("pkg.2").value = song("The Sound of Silence")
                val home = home()
                focus("pkg.2")
                pass(SHELF_HOLD_MS)

                val next = song("Down with the Sickness")
                session("pkg.2").value = next
                runCurrent()

                home.value.appShelf
                    ?.items
                    ?.first() shouldBe nowPlayingCard(next)
                sessionReads shouldBe listOf("pkg.2")
                reads shouldBe listOf("pkg.2")
            }
        }

        test("when the session stops the card goes and the items the app publishes stay") {
            with(it.testScope) {
                configure { copy(nowPlaying = true) }
                session("pkg.2").value = song("The Sound of Silence")
                val home = home()
                focus("pkg.2")
                pass(SHELF_HOLD_MS)

                session("pkg.2").value = null
                runCurrent()

                home.value.appShelf shouldBe AppShelf("pkg.2", published.getValue("pkg.2"))
            }
        }

        test("an app with a session and no ticked source shows its shelf with the playing card alone, and reads no items") {
            with(it.testScope) {
                configure { copy(nowPlaying = true) }
                val playing = song("The Sound of Silence", pkg = "pkg.4")
                session("pkg.4").value = playing
                val home = home()
                focus("pkg.4")
                pass(SHELF_HOLD_MS)

                reads.shouldBeEmpty()
                home.value.appShelf shouldBe AppShelf("pkg.4", listOf(nowPlayingCard(playing)))

                session("pkg.4").value = null
                runCurrent()
                home.value.appShelf.shouldBeNull()
            }
        }

        test("ok on a card opens its item with the app of its dock tile") {
            with(it.testScope) {
                val home = home()
                val severance = published.getValue("pkg.2").first()

                send(HomeEvent.OpenShelfItem("pkg.2", severance))

                effects shouldBe listOf(HomeEffect.OpenShelfItem(home.value.dock[1], severance))
            }
        }

        test("with press_feedback a card press waits out the press before it, as a tile press does") {
            with(it.testScope) {
                configure { copy(pressFeedback = true) }
                val home = home()
                val (severance, andor) = published.getValue("pkg.2")

                send(HomeEvent.OpenShelfItem("pkg.2", severance))
                send(HomeEvent.OpenShelfItem("pkg.2", andor))
                send(HomeEvent.Click("pkg.1"))

                effects shouldBe listOf(HomeEffect.OpenShelfItem(home.value.dock[1], severance))
                home.value.opening shouldBe Opening("App 2", says = false)
            }
        }
    }
}
