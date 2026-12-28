package dev.niltsiar.tvhome.feature.home

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect
import dev.niltsiar.tvhome.core.config.TvConfig
import dev.niltsiar.tvhome.core.model.AppEntry
import dev.niltsiar.tvhome.core.model.AppList
import dev.niltsiar.tvhome.core.model.InputArrival
import dev.niltsiar.tvhome.core.model.InputRow
import dev.niltsiar.tvhome.core.model.InputTarget
import dev.niltsiar.tvhome.core.model.InputTile
import dev.niltsiar.tvhome.core.model.InputsMenu
import dev.niltsiar.tvhome.core.model.NetworkState
import dev.niltsiar.tvhome.core.model.NowPlayingItem
import dev.niltsiar.tvhome.core.model.OpenedAt
import dev.niltsiar.tvhome.core.model.ShelfItem
import dev.niltsiar.tvhome.core.model.ShelfPoster
import dev.niltsiar.tvhome.core.model.Wallpaper
import dev.niltsiar.tvhome.core.model.dayPart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * What the screen shows. [clock], [amPm], [date] and [greeting] are empty or null until the TV's time is valid.
 * [topBarApps] are the top_bar_apps that can be opened. [wallpaper] is the picture behind Home and its caption.
 * [focusedKey] is the tile that had focus last, and [focusedOpened] when Home last opened it, null if it never did or the time
 * is not valid yet; [focusedNeverOpened] is true only when Home has no record of opening it.
 * [shelf] is the cinematic shelf's app while focus is on a dock tile, null otherwise and without cinematic_home.
 * [menu] is the open tile or Settings menu, [reorder] a reorder or edit-dock session, and [focusRequest] asks the
 * screen to move focus to a tile or the Settings button. [inputs] is what the Inputs button and its list show, which
 * is [inputsOpen] while the list hangs under the button; the button shows until the TV says it has nothing to list.
 * [inputOffer] is the device switched on since Home came on screen that the button offers, null when none is.
 * [libraryCount] is how many apps the App library lists, null until it is known.
 * [habit] is the package of the app the household usually opens at this time of day (habit_hint), null when none is, and
 * [focusedUsual] whether the focused app is it. [faded] holds the keys of the grid tiles drawn faded (unused_fade_days).
 * [awaitingApps] is true until the first app list arrives: the dock is empty then, and focus waits for it.
 * [opening] is the app a press on its tile is opening while Home still shows (press_feedback), null otherwise.
 * [appShelf] is the app shelf of the focused dock tile (app_shelf), null while it has none or has not held focus long enough.
 * [cardsExpected] is the focused dock tile while it holds focus before its shelf is read again, when the last read found cards.
 * [inputTiles] is what each input tile shows now, by key, apart from the app list so a change ends no session; [focusedInput] is
 * the focused tile's when it is an input tile, whose line then says its state and never when Home last opened it.
 * [inputMenu] is the small menu a held OK on an Inputs row opened over the list (input_tiles), null while none is.
 * [sleepStep] is the sleep timer's step in minutes and [sleepMinutesLeft] the minutes it has left (sleep_timer), 0 and null
 * while it is off.
 * [config] is the config this state was made with. The layouts are read from it, so they always match the split of [dock] and
 * [grid].
 */
@Immutable
public data class HomeUiState(
    val clock: String = "",
    val amPm: String = "",
    val date: String = "",
    val greeting: Greeting? = null,
    val network: NetworkState = NetworkState(),
    val topBarApps: List<AppEntry> = emptyList(),
    val dock: List<AppEntry> = emptyList(),
    val grid: List<AppEntry> = emptyList(),
    val focusedKey: String? = null,
    val focusedLabel: String = "",
    val focusedOpened: OpenedAt? = null,
    val focusedNeverOpened: Boolean = false,
    val wallpaper: Wallpaper = Wallpaper(),
    val shelf: Shelf? = null,
    val menu: HomeMenu? = null,
    val reorder: ReorderView? = null,
    val focusRequest: FocusRequest? = null,
    val inputs: InputsMenu = InputsMenu(available = false),
    val inputsOpen: Boolean = false,
    val inputOffer: InputArrival? = null,
    val libraryCount: Int? = null,
    val habit: String? = null,
    val focusedUsual: Boolean = false,
    val faded: Set<String> = emptySet(),
    val awaitingApps: Boolean = false,
    val opening: Opening? = null,
    val appShelf: AppShelf? = null,
    val cardsExpected: String? = null,
    val inputTiles: Map<String, InputTileLive> = emptyMap(),
    val focusedInput: InputTileLive? = null,
    val inputMenu: InputPinMenu? = null,
    val sleepStep: Int = 0,
    val sleepMinutesLeft: Int? = null,
    val config: TvConfig = TvConfig(),
)

/** The items the app of the dock tile [key] publishes (app_shelf), which Home shows as cards between the title and the dock. */
@Immutable
public data class AppShelf(
    val key: String,
    val items: List<ShelfItem>,
)

/**
 * The app a tile press is opening (press_feedback): its [label], and whether the line under the title [says] so yet, which
 * it does once Home has stayed in front for [OPENING_SAYS_MS].
 */
@Immutable
public data class Opening(
    val label: String,
    val says: Boolean,
)

/**
 * Focus goes to the tile with this key, or to the Settings button for [SETTINGS_FOCUS]. A new [token] asks again. One that is
 * [forArrival] holds only until a key goes down.
 */
@Immutable
public data class FocusRequest(
    val target: String,
    val token: Int,
    val forArrival: Boolean = false,
)

/** The [FocusRequest.target] of the Settings button: a tile key always has a slash. */
public const val SETTINGS_FOCUS: String = "settings"

/** The [FocusRequest.target] of the Inputs button. */
public const val INPUTS_FOCUS: String = "inputs"

/** The [FocusRequest.target] of the library pill after the last row. */
public const val LIBRARY_FOCUS: String = "library"

/** The [FocusRequest.target] of the library button in the top bar. */
public const val LIBRARY_BUTTON_FOCUS: String = "library-button"

/** The arrival press of a Home that nobody has arrived at from outside since it was created. */
public const val NO_ARRIVAL: Int = -1

/**
 * The dock app the cinematic shelf shows: its [key] and [label], the [accent] colour of its art, its [position] among
 * the [count] dock apps (one dot each), [lastOpened], when Home last opened it, null if it never did or the time is not
 * valid yet, [neverOpened] when Home has no record of opening it, and whether it is the [usual] app of this time of day.
 * [opening] is the name of the app a tile press is opening, which the line says in place of when Home last opened the app.
 * [input] is set for an input tile, whose line says its state instead. [edge] is the colour its art shows at the tile's
 * edge, which the tile's focus ring takes into account.
 */
@Immutable
public data class Shelf(
    val key: String,
    val label: String,
    val accent: Color,
    val position: Int,
    val count: Int,
    val lastOpened: OpenedAt?,
    val neverOpened: Boolean = false,
    val usual: Boolean = false,
    val opening: String? = null,
    val input: InputTileLive? = null,
    val edge: Color = Color.Unspecified,
)

/** One-shot results the host handles outside the UI state. */
public sealed interface HomeEffect {
    public data class LaunchApp(
        val app: AppEntry,
    ) : HomeEffect

    /** OK on a card of the app shelf of [app]'s dock tile: open [item]. */
    public data class OpenShelfItem(
        val app: AppEntry,
        val item: ShelfItem,
    ) : HomeEffect

    /** The Settings button was pressed: open the TV's system settings. */
    public data object OpenSettings : HomeEffect

    /** Open the Launcher settings page: from the Settings menu, or from the Settings button with launcher_settings_button. */
    public data object OpenLauncherSettings : HomeEffect

    /** The network button was pressed: open the VPN app or Wi-Fi settings. */
    public data object OpenNetwork : HomeEffect

    /** The network button was held: open Wi-Fi settings, even when a VPN app is set. */
    public data object OpenWifiSettings : HomeEffect

    /** Open the TV's App info page for a package. */
    public data class OpenAppInfo(
        val packageName: String,
    ) : HomeEffect

    /** Open the vendor settings app the Settings menu offers. */
    public data object OpenNativeSettings : HomeEffect

    /** Open the system power menu through the key service. */
    public data object OpenPowerMenu : HomeEffect

    /** restart_press: the key service opens the power menu and presses its Restart item. */
    public data object PressRestart : HomeEffect

    /** sleep_timer: the key service steps its timer to the next of Off, 15, 30, 60, 90 and 120 minutes. */
    public data object StepSleepTimer : HomeEffect

    /** quick_panel: the key service opens its panel over Home. */
    public data object OpenQuickPanel : HomeEffect

    /** Switch to what an Inputs row stands for: a TV input, a Coocaa source, the source panel or Live TV. */
    public data class OpenInput(
        val target: InputTarget,
    ) : HomeEffect

    /** The Inputs button was pressed and the TV has nothing to list. */
    public data object NoInputs : HomeEffect

    /** OK on an input tile whose input the TV does not list now. */
    public data object InputNotAvailable : HomeEffect

    /** The new tile order could not be written. */
    public data object OrderNotSaved : HomeEffect

    /** The choice to take an app off Home could not be written. */
    public data object LibrarySaveFailed : HomeEffect
}

/**
 * The tile that had focus last and its place in the list. The host keeps one for the life of the process, so a Home that
 * is created again returns to that tile, or to its place when the app is gone.
 */
public class FocusMemory {
    internal var key: String? = null
    internal var slot: Int = 0
}

/** What the host feeds Home besides the theme: its data sources and the TV's 12/24-hour setting. */
public class HomeSources(
    public val apps: Flow<AppList>,
    /** The local time, again each minute; null while the TV's time is not valid. */
    public val clock: Flow<LocalDateTime?>,
    public val network: Flow<NetworkState>,
    public val topBarApps: Flow<List<AppEntry>>,
    public val wallpaper: Flow<Wallpaper>,
    /** Whether the TV is set to the 24-hour clock; read when the clock_format is system. */
    public val systemHour24: () -> Boolean,
    /** Keeps the tile order: keys first to last, and with fill_dock off how many lead the dock (else -1). False when it was not written. */
    public val saveOrder: suspend (List<String>, Int) -> Boolean,
    /** Takes a package off Home, where the library keeps that choice. False when it was not written. */
    public val removeFromHome: suspend (String) -> Boolean,
    /** Tile key to the milliseconds since the epoch of the last time Home opened it. */
    public val lastOpened: Flow<Map<String, Long>> = flowOf(emptyMap()),
    /** The softened art of a tile for the cinematic shelf; null for a tile without art. */
    public val heroArt: suspend (String) -> ImageBitmap? = { null },
    /**
     * A tile's art in a square of the given side in px, for the shape-shift hero: a banner whole in the box the function
     * gives for its width-to-height ratio, an icon covering the square; null for a tile without art.
     */
    public val heroShapeArt: suspend (String, Int, (Float) -> IntRect) -> ImageBitmap? = { _, _, _ -> null },
    /** Whether the TV has an App info page for a package. */
    public val hasAppInfo: (String) -> Boolean = { false },
    /** Whether a vendor settings app is installed, for the Settings menu's "Native settings". */
    public val hasNativeSettings: () -> Boolean = { false },
    /** Whether the key service is bound and can open the system power menu, for the Settings menu's "Restart". */
    public val powerMenuAvailable: () -> Boolean = { false },
    /** Whether the key service can run the sleep timer (sleep_timer): bound, on Android 9 or later. */
    public val sleepTimerAvailable: () -> Boolean = { false },
    /** The sleep timer's step in minutes, 0 while it is off. */
    public val sleepTimerStep: Flow<Int> = flowOf(0),
    /** The whole minutes the sleep timer has left, again each time they change; null while it is off. */
    public val sleepMinutesLeft: Flow<Int?> = flowOf(null),
    /** Whether the key service can open the quick panel (quick_panel): bound, with the key filter on. */
    public val quickPanelAvailable: () -> Boolean = { false },
    /** The Inputs button and its list; never emits for a TV that cannot say, which leaves the button showing. */
    public val inputs: Flow<InputsMenu> = emptyFlow(),
    /** Where focus was last, kept across the activity being created again. */
    public val focusMemory: FocusMemory = FocusMemory(),
    /** How many apps the App library lists, again after each change; never emits without the library. */
    public val libraryCount: Flow<Int> = emptyFlow(),
    /** The package the household usually opens now (habit_hint); null when no app is one. Runs off the main thread. */
    public val habit: suspend () -> String? = { null },
    /** Milliseconds since the epoch when [lastOpened] began, null while it has not; never opened apps count from then. */
    public val openedSince: Flow<Long?> = flowOf(null),
    /** The time, for the day unused_fade_days counts from and for the wait until the next midnight. */
    public val timeMillis: () -> Long = System::currentTimeMillis,
    /** The items of a package's app shelf (app_shelf). Runs off the main thread. */
    public val shelfItems: suspend (String) -> List<ShelfItem> = { emptyList() },
    /** A shelf item's poster at a URI, decoded for a card of the given width and height in pixels; null when it has none. */
    public val shelfPoster: suspend (String, Int, Int) -> ShelfPoster? = { _, _, _ -> null },
    /** Rises each time posters that gave none may have arrived; collected only while the shelf's cards show. */
    public val shelfPosterChanges: Flow<Int> = emptyFlow(),
    /**
     * What a package's media session plays (now_playing), null while it plays nothing to show, with its art for a card of
     * [ShelfCardMaxSize]. Collected only while Home shows and that app's shelf is read.
     */
    public val nowPlaying: (String) -> Flow<NowPlayingItem?> = { flowOf(null) },
    /** Unpins the input of this id from Home. False when it was not written. */
    public val unpinInput: suspend (String) -> Boolean = { false },
    /** Pins an input to Home under the name its row reads, at the end of the grid. False when it was not written. */
    public val pinInput: suspend (InputTile, String) -> Boolean = { _, _ -> false },
)

internal sealed interface HomeEvent {
    data class Focus(
        val key: String,
    ) : HomeEvent

    data class Click(
        val key: String,
    ) : HomeEvent

    /** OK on a card of the app shelf of the dock tile [key]. */
    data class OpenShelfItem(
        val key: String,
        val item: ShelfItem,
    ) : HomeEvent

    /** Whether the layout on screen has [room] for the app shelf's cards. */
    data class ShelfRoom(
        val room: Boolean,
    ) : HomeEvent

    data object OpenSettings : HomeEvent

    data object OpenNetwork : HomeEvent

    data object OpenWifiSettings : HomeEvent

    /** A held OK or the MENU key on a tile. */
    data class TileMenu(
        val key: String,
        val held: Boolean,
    ) : HomeEvent

    data object SettingsMenu : HomeEvent

    /** The system asked for the input list. */
    data object OpenInputs : HomeEvent

    /** OK on the Inputs button: switch to the device it offers, else open the list. */
    data object PressInputs : HomeEvent

    data class PickInput(
        val target: InputTarget,
    ) : HomeEvent

    /** A held OK or the MENU key on this row of the Inputs list. */
    data class InputMenu(
        val row: InputRow.Port,
    ) : HomeEvent

    /** A pick in the menu [InputMenu] opened. */
    data class InputMenuPick(
        val row: MenuRow,
    ) : HomeEvent

    data class MenuPick(
        val row: MenuRow,
    ) : HomeEvent

    data object Back : HomeEvent

    data object ToggleReorder : HomeEvent

    data class ReorderMove(
        val arrow: Arrow,
    ) : HomeEvent

    data object ReorderOk : HomeEvent

    /** Home left the screen. */
    data object Stopped : HomeEvent

    /** Home came to the front. */
    data object Started : HomeEvent

    /** The Launcher settings page closed; [reorder] is true when its Reorder row ended it. */
    data class SettingsClosed(
        val reorder: Boolean,
    ) : HomeEvent

    /** The Home key was pressed while Home shows. */
    data class HomePressed(
        val arrives: Boolean = false,
    ) : HomeEvent

    /** A key went down or the library opened since the last [HomePressed] that arrived. */
    data object ArrivalEnded : HomeEvent

    /** The host started no app for the tile [key]: the launch failed, or the tile switched input instead. */
    data class AppNotStarted(
        val key: String,
    ) : HomeEvent
}

/**
 * The app list split into the dock and the grid. [homePresenter] remembers one per app list, so a focus change or a
 * clock tick keeps both list instances and the screen can skip them.
 * The dock is the first row: the leading dock apps, then the slots dock_apps leaves free if fill_dock is off (the
 * screen leaves them empty), else the first [HomeLayout.columns] apps. single_row puts every app in the dock.
 */
internal class HomeApps(
    list: AppList,
    layout: HomeLayout,
) {
    val all: List<AppEntry> = list.apps
    val dock: List<AppEntry>
    val grid: List<AppEntry>

    init {
        val dockSize = dockSize(layout, list.docked, all.size)
        dock = all.take(dockSize)
        grid = all.drop(dockSize)
    }
}

/** How many of [tiles] tiles, led by [docked] dock apps, [HomeApps] puts in the dock. */
internal fun dockSize(
    layout: HomeLayout,
    docked: Int,
    tiles: Int,
): Int =
    when {
        layout.singleRow -> tiles
        emptyDockSlots(docked, layout.columns, tiles, layout.fillDock) > 0 -> docked
        else -> minOf(layout.columns, tiles)
    }

/**
 * Empty slots to leave after [docked] dock apps in a dock of [dockSize], when fill_dock is off. None when the dock is
 * full, when no dock app is installed (the first row fills so Home still has a dock) or when no app follows.
 */
internal fun emptyDockSlots(
    docked: Int,
    dockSize: Int,
    tiles: Int,
    fill: Boolean,
): Int = if (fill || docked <= 0 || docked >= dockSize || tiles <= docked) 0 else dockSize - docked

/** The theme and system choices that shape the clock block. */
internal data class HeaderStyle(
    val hour24: Boolean = true,
    val datePattern: String = "EEEE d MMMM",
    val showGreeting: Boolean = true,
    val greetingName: String? = null,
)

/** The mapping from inputs to Home state. [homePresenter] only decides how its inputs reach this call. */
internal fun homeUiState(
    apps: HomeApps,
    now: LocalDateTime?,
    focusedKey: String?,
    locale: Locale,
    header: HeaderStyle = HeaderStyle(),
    network: NetworkState = NetworkState(),
    topBarApps: List<AppEntry> = emptyList(),
    wallpaper: Wallpaper = Wallpaper(),
    cinematic: Boolean = false,
    lastOpened: Map<String, Long> = emptyMap(),
    zone: ZoneId = ZoneId.systemDefault(),
    menu: HomeMenu? = null,
    reorder: ReorderView? = null,
    focusRequest: FocusRequest? = null,
    inputs: InputsMenu = InputsMenu(available = false),
    inputsOpen: Boolean = false,
    inputOffer: InputArrival? = null,
    libraryCount: Int? = null,
    habit: String? = null,
    faded: Set<String> = emptySet(),
    awaitingApps: Boolean = false,
    opening: Opening? = null,
    appShelf: AppShelf? = null,
    cardsExpected: String? = null,
    inputTiles: Map<String, InputTileLive> = emptyMap(),
    inputMenu: InputPinMenu? = null,
    sleepStep: Int = 0,
    sleepMinutesLeft: Int? = null,
    config: TvConfig = TvConfig(),
): HomeUiState {
    val focused = apps.all.firstOrNull { it.key == focusedKey } ?: apps.all.firstOrNull()
    val focusedInput = focused?.let { inputTiles[it.key] }
    return HomeUiState(
        clock = now?.let { clockText(it, header.hour24, locale) }.orEmpty(),
        amPm = now?.let { amPmText(it, header.hour24, locale) }.orEmpty(),
        date = now?.format(DateTimeFormatter.ofPattern(header.datePattern, locale)).orEmpty(),
        greeting = if (now != null && header.showGreeting) Greeting(dayPart(now.hour, locale), header.greetingName) else null,
        network = network,
        topBarApps = topBarApps,
        dock = apps.dock,
        grid = apps.grid,
        focusedKey = focusedKey,
        focusedLabel = focusedInput?.label ?: focused?.label.orEmpty(),
        focusedOpened = focused?.takeIf { focusedInput == null }?.let { openedAt(it.key, lastOpened, now, header.hour24, zone) },
        focusedNeverOpened = focused != null && focusedInput == null && focused.key !in lastOpened,
        wallpaper = wallpaper,
        shelf =
            if (cinematic) {
                shelfFor(apps, focusedKey, lastOpened, now, header.hour24, zone, habit, inputTiles)?.let { shelf ->
                    opening?.takeIf { it.says }?.let { shelf.copy(opening = it.label) } ?: shelf
                }
            } else {
                null
            },
        menu = menu,
        reorder = reorder,
        focusRequest = focusRequest,
        inputs = inputs,
        inputsOpen = inputsOpen,
        inputOffer = inputOffer,
        libraryCount = libraryCount,
        habit = habit,
        focusedUsual = habit != null && focused?.packageName == habit,
        faded = faded,
        awaitingApps = awaitingApps,
        opening = opening,
        appShelf = appShelf,
        cardsExpected = cardsExpected,
        inputTiles = inputTiles,
        focusedInput = focusedInput,
        inputMenu = inputMenu,
        sleepStep = sleepStep,
        sleepMinutesLeft = sleepMinutesLeft,
        config = config,
    )
}

/** When Home last opened the tile [key], from [lastOpened]; null if it never did or while the time is not valid. */
private fun openedAt(
    key: String,
    lastOpened: Map<String, Long>,
    now: LocalDateTime?,
    hour24: Boolean,
    zone: ZoneId,
): OpenedAt? {
    val opened = lastOpened[key] ?: return null
    if (now == null) return null
    return OpenedAt(opened, now.atZone(zone).toInstant().toEpochMilli(), hour24)
}

/**
 * The shelf for the focused app, resolved like the label: an unknown key gives the first app. Null when that app is
 * not in the dock. The "last opened" line waits for a valid time. An input tile takes its name and state from [inputTiles].
 */
internal fun shelfFor(
    apps: HomeApps,
    focusedKey: String?,
    lastOpened: Map<String, Long>,
    now: LocalDateTime?,
    hour24: Boolean,
    zone: ZoneId,
    habit: String? = null,
    inputTiles: Map<String, InputTileLive> = emptyMap(),
): Shelf? {
    val app = apps.all.firstOrNull { it.key == focusedKey } ?: apps.all.firstOrNull() ?: return null
    val position = apps.dock.indexOfFirst { it.key == app.key }
    if (position < 0) return null
    val input = inputTiles[app.key]
    if (input != null) {
        return Shelf(app.key, input.label, app.accent, position, apps.dock.size, lastOpened = null, input = input, edge = app.edge)
    }
    return Shelf(
        key = app.key,
        label = app.label,
        accent = app.accent,
        position = position,
        count = apps.dock.size,
        lastOpened = openedAt(app.key, lastOpened, now, hour24, zone),
        neverOpened = app.key !in lastOpened,
        usual = habit != null && app.packageName == habit,
        edge = app.edge,
    )
}

/**
 * [list] in the order of [keys]: the tiles of those keys first, then any other tiles (new installs) as they were.
 * [docked] is the new count of leading dock apps.
 */
internal fun AppList.arranged(
    keys: List<String>,
    docked: Int,
): AppList {
    val byKey = apps.associateBy { it.key }
    val ordered = keys.mapNotNull(byKey::get)
    val placed = keys.toSet()
    val rest = apps.filter { it.key !in placed }
    return AppList(ordered + rest, docked.coerceAtLeast(0))
}
