package dev.niltsiar.tvhome.feature.home

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.cash.molecule.RecompositionMode
import app.cash.molecule.launchMolecule
import dev.niltsiar.tvhome.core.config.TvConfig
import dev.niltsiar.tvhome.core.model.ShelfItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import java.util.Locale
import kotlin.coroutines.CoroutineContext

/** What the TV's language says about Home's header: the locale and the date_format pattern of that language. */
private data class HeaderFormat(
    val locale: Locale,
    val datePattern: String,
)

/** Hosts [homePresenter] with Molecule: an event Flow in, a StateFlow out. [arrives] when this Home starts by an arrival (focus_habit_app). */
public class MoleculeHomeViewModel(
    sources: HomeSources,
    config: StateFlow<TvConfig>,
    locale: Locale,
    datePattern: String,
    coroutineScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    recompositionMode: RecompositionMode = RecompositionMode.ContextClock,
    context: CoroutineContext = AndroidUiDispatcher.Main,
    arrives: Boolean = false,
) : ViewModel(coroutineScope) {
    private val events = Channel<HomeEvent>(Channel.UNLIMITED)
    private val eventFlow = events.receiveAsFlow()
    private val effectChannel = Channel<HomeEffect>(Channel.BUFFERED)

    public val effects: Flow<HomeEffect> = effectChannel.receiveAsFlow()

    private val headerFormat = MutableStateFlow(HeaderFormat(locale, datePattern))

    public val uiState: StateFlow<HomeUiState> =
        viewModelScope.launchMolecule(recompositionMode, context) {
            val format by headerFormat.collectAsState()
            homePresenter(eventFlow, sources, config, effectChannel::trySend, format.locale, format.datePattern, arrives)
        }

    /** The TV's language changed: the view model outlives the activity that is recreated for it. */
    public fun onLocaleChanged(
        locale: Locale,
        datePattern: String,
    ) {
        headerFormat.value = HeaderFormat(locale, datePattern)
    }

    public fun onFocus(key: String) {
        events.trySend(HomeEvent.Focus(key))
    }

    public fun onClick(key: String) {
        events.trySend(HomeEvent.Click(key))
    }

    /** OK on a card of the app shelf of the dock tile [key]. */
    public fun onOpenShelfItem(
        key: String,
        item: ShelfItem,
    ) {
        events.trySend(HomeEvent.OpenShelfItem(key, item))
    }

    /** Whether the layout on screen has [room] for the app shelf's cards. */
    public fun onShelfRoom(room: Boolean) {
        events.trySend(HomeEvent.ShelfRoom(room))
    }

    /** The host started no app for the tile [key]: the launch failed, or the tile switched input instead. */
    public fun onAppNotStarted(key: String) {
        events.trySend(HomeEvent.AppNotStarted(key))
    }

    public fun onOpenSettings() {
        events.trySend(HomeEvent.OpenSettings)
    }

    public fun onOpenNetwork() {
        events.trySend(HomeEvent.OpenNetwork)
    }

    public fun onOpenWifiSettings() {
        events.trySend(HomeEvent.OpenWifiSettings)
    }

    /** The menus and the reorder and edit-dock modes. */
    public val actions: HomeMenuActions =
        HomeMenuActions(
            onTileMenu = { key, held -> events.trySend(HomeEvent.TileMenu(key, held)) },
            onSettingsMenu = { events.trySend(HomeEvent.SettingsMenu) },
            onInputs = { events.trySend(HomeEvent.OpenInputs) },
            onInputsPress = { events.trySend(HomeEvent.PressInputs) },
            onInputPick = { events.trySend(HomeEvent.PickInput(it)) },
            onInputMenu = { events.trySend(HomeEvent.InputMenu(it)) },
            onInputMenuPick = { events.trySend(HomeEvent.InputMenuPick(it)) },
            onMenuPick = { events.trySend(HomeEvent.MenuPick(it)) },
            onBack = { events.trySend(HomeEvent.Back) },
            onToggleReorder = { events.trySend(HomeEvent.ToggleReorder) },
            onReorderMove = { events.trySend(HomeEvent.ReorderMove(it)) },
            onReorderOk = { events.trySend(HomeEvent.ReorderOk) },
            onHomePressed = { events.trySend(HomeEvent.HomePressed(arrives = it)) },
            onArrivalEnded = { events.trySend(HomeEvent.ArrivalEnded) },
        )

    /** Home came to the front. */
    public fun onStarted() {
        events.trySend(HomeEvent.Started)
    }

    /** The Launcher settings page closed: Home applies the config it changed and returns focus. */
    public fun onSettingsClosed(reorder: Boolean) {
        events.trySend(HomeEvent.SettingsClosed(reorder))
    }

    /** Home left the screen: a reorder ends and saves, a menu closes. */
    public fun onStopped() {
        events.trySend(HomeEvent.Stopped)
    }
}
