package dev.niltsiar.tvhome.feature.settings

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import dev.niltsiar.tvhome.core.config.Choice
import dev.niltsiar.tvhome.core.config.Choices
import dev.niltsiar.tvhome.core.config.ClockFormat
import dev.niltsiar.tvhome.core.config.ConfigRepository
import dev.niltsiar.tvhome.core.config.ExpressiveTile
import dev.niltsiar.tvhome.core.config.Look
import dev.niltsiar.tvhome.core.config.SHELF_CARD_COUNTS
import dev.niltsiar.tvhome.core.config.TvConfig
import dev.niltsiar.tvhome.core.model.OpenOnStartApp
import dev.niltsiar.tvhome.core.model.PosterHelper
import dev.niltsiar.tvhome.core.model.ShelfPublisher
import dev.niltsiar.tvhome.core.model.WallpaperPicture
import dev.niltsiar.tvhome.core.model.channelSource
import dev.niltsiar.tvhome.core.model.watchNextSource
import java.util.Locale

internal class Option<T>(
    val label: OptionLabel,
    val value: T,
)

/**
 * A row bound to its [choice]: what the config holds shows as the selected option, and a pick stores that option's value. The
 * page lists it only while [shown].
 */
internal class ChoiceRow<T>(
    val id: SettingsRowId,
    @StringRes private val label: Int,
    private val choice: Choice<T>,
    private val options: List<Option<T>>,
    val shown: (TvConfig) -> Boolean = { true },
    private val current: (TvConfig) -> T,
) {
    fun row(config: TvConfig): SettingsRow {
        val held = current(config)
        return SettingsRow(id, label, options.map { it.label }, options.indexOfFirst { it.value == held })
    }

    /** Stores the option's value, unless it is the option the config already holds: that would pin the theme's value. */
    suspend fun pick(
        repository: ConfigRepository,
        option: Int,
    ) {
        if (option != row(repository.config.value).selected) repository.set(choice, options[option].value)
    }

    /** The value the option at [option] stores. */
    fun valueAt(option: Int): T = options[option].value
}

internal class Group(
    @StringRes val heading: Int,
    val rows: List<ChoiceRow<*>>,
)

private fun text(value: Int) = OptionLabel.Text(value.toString())

private fun res(
    @StringRes id: Int,
) = OptionLabel.Res(id)

private fun numbers(vararg values: Int) = values.map { Option(text(it), it) }

private fun onOff(
    id: SettingsRowId,
    @StringRes label: Int,
    choice: Choice<Boolean>,
    shown: (TvConfig) -> Boolean = { true },
    current: (TvConfig) -> Boolean,
) = ChoiceRow(id, label, choice, listOf(Option(res(R.string.settings_on), true), Option(res(R.string.settings_off), false)), shown, current)

/** Java's rows first, then ours in groups, in the order the screen lists them. System is last: the page's fixed rows follow it. */
internal val settingsGroups: List<Group> =
    listOf(
        Group(
            heading = R.string.settings_group_general,
            rows =
                listOf(
                    ChoiceRow(SettingsRowId.Columns, R.string.settings_columns, Choices.Columns, numbers(4, 5, 6, 7)) { it.columns },
                    ChoiceRow(SettingsRowId.RowsBelowDock, R.string.settings_rows_below_dock, Choices.RowsBelowDock, numbers(0, 1, 2, 3)) {
                        it.rowsBelowDock
                    },
                    ChoiceRow(
                        SettingsRowId.DockOpacity,
                        R.string.settings_dock_opacity,
                        Choices.DockOpacity,
                        listOf(Option<Int?>(res(R.string.settings_auto), null)) +
                            listOf(100, 70, 50, 30).map { Option<Int?>(OptionLabel.Text("$it%"), it) },
                    ) { it.dockOpacity },
                    ChoiceRow(
                        SettingsRowId.ClockFormat,
                        R.string.settings_clock,
                        Choices.TimeFormat,
                        listOf(
                            Option(res(R.string.settings_clock_system), ClockFormat.System),
                            Option(res(R.string.settings_clock_12), ClockFormat.Hour12),
                            Option(res(R.string.settings_clock_24), ClockFormat.Hour24),
                        ),
                    ) { it.clockFormat },
                    onOff(SettingsRowId.Animations, R.string.settings_animations, Choices.Animations) { it.animations },
                ),
        ),
        Group(
            heading = R.string.settings_group_look,
            rows =
                listOf(
                    ChoiceRow(
                        SettingsRowId.Look,
                        R.string.settings_look,
                        Choices.Look,
                        listOf(
                            Option(res(R.string.settings_look_glass), Look.Glass),
                            Option(res(R.string.settings_look_expressive), Look.Expressive),
                        ),
                    ) { it.look },
                    ChoiceRow(
                        SettingsRowId.ExpressiveTile,
                        R.string.settings_expressive_tile,
                        Choices.ExpressiveTile,
                        listOf(
                            Option(res(R.string.settings_tile_capsule), ExpressiveTile.Capsule),
                            Option(res(R.string.settings_tile_cinch), ExpressiveTile.Cinch),
                        ),
                        { it.look == Look.Expressive },
                    ) { it.expressiveTile },
                ),
        ),
        Group(
            heading = R.string.settings_group_home,
            rows =
                listOf(
                    onOff(SettingsRowId.AlwaysShowNames, R.string.settings_names, Choices.AlwaysShowNames) { it.alwaysShowNames },
                    onOff(SettingsRowId.ShowGreeting, R.string.settings_greeting, Choices.ShowGreeting) { it.showGreeting },
                    onOff(SettingsRowId.DateBelowClock, R.string.settings_date_below, Choices.DateBelowClock) { it.dateBelowClock },
                    onOff(SettingsRowId.MoveToMenu, R.string.settings_move_to_menu, Choices.MoveToMenu) { it.moveToMenu },
                    onOff(SettingsRowId.AppShelf, R.string.settings_app_shelf, Choices.AppShelf) { it.appShelf },
                    ChoiceRow(
                        SettingsRowId.ShelfCards,
                        R.string.settings_shelf_cards,
                        Choices.AppShelfCards,
                        numbers(*SHELF_CARD_COUNTS.toIntArray()),
                        { it.appShelf },
                    ) { it.appShelfCards },
                    onOff(SettingsRowId.WebPosters, R.string.settings_web_posters, Choices.AppShelfWebPosters, { it.appShelf }) {
                        it.appShelfWebPosters
                    },
                    onOff(
                        SettingsRowId.LanPosters,
                        R.string.settings_lan_posters,
                        Choices.AppShelfLanPosters,
                        { it.appShelf && it.appShelfWebPosters },
                    ) { it.appShelfLanPosters },
                    onOff(SettingsRowId.NowPlaying, R.string.settings_now_playing, Choices.NowPlaying, { it.appShelf }) { it.nowPlaying },
                ),
        ),
        Group(
            heading = R.string.settings_group_library,
            rows =
                listOf(
                    onOff(SettingsRowId.AppLibrary, R.string.settings_app_library, Choices.AppLibrary) { it.appLibrary },
                    onOff(SettingsRowId.LibraryLeastUsed, R.string.settings_least_used, Choices.LibraryLeastUsed) { it.libraryLeastUsed },
                    ChoiceRow(
                        SettingsRowId.UnusedFadeDays,
                        R.string.settings_fade_unused,
                        Choices.UnusedFadeDays,
                        listOf(Option(res(R.string.settings_off), 0)) + numbers(30, 60, 90),
                    ) { it.unusedFadeDays },
                ),
        ),
        Group(
            heading = R.string.settings_group_clock,
            rows =
                listOf(
                    ChoiceRow(
                        SettingsRowId.HomeIdleClockMinutes,
                        R.string.settings_idle_clock,
                        Choices.HomeIdleClockMinutes,
                        listOf(Option(res(R.string.settings_off), 0)) + numbers(5, 10, 30, 60),
                    ) { it.homeIdleClockMinutes },
                    onOff(SettingsRowId.BackOpensClock, R.string.settings_back_clock, Choices.BackOpensClock) { it.backOpensClock },
                    onOff(SettingsRowId.ClockWallpaper, R.string.settings_clock_wallpaper, Choices.ClockWallpaper) { it.clockWallpaper },
                ),
        ),
        Group(
            heading = R.string.settings_group_motion,
            rows =
                listOf(
                    onOff(SettingsRowId.ReducedMotion, R.string.settings_reduced_motion, Choices.ReducedMotion) { it.reducedMotion },
                    onOff(SettingsRowId.FocusOvershoot, R.string.settings_focus_overshoot, Choices.FocusOvershoot) { it.focusOvershoot },
                    onOff(SettingsRowId.PressFeedback, R.string.settings_press_feedback, Choices.PressFeedback) { it.pressFeedback },
                    onOff(SettingsRowId.HabitHint, R.string.settings_habit_hint, Choices.HabitHint) { it.habitHint },
                    onOff(SettingsRowId.FocusHabitApp, R.string.settings_focus_habit_app, Choices.FocusHabitApp, { it.habitHint }) {
                        it.focusHabitApp
                    },
                    onOff(SettingsRowId.InputArrival, R.string.settings_input_arrival, Choices.InputArrival) { it.inputArrival },
                    onOff(SettingsRowId.InputTiles, R.string.settings_input_tiles, Choices.InputTiles) { it.inputTiles },
                ),
        ),
        Group(
            heading = R.string.settings_group_system,
            rows =
                listOf(
                    onOff(SettingsRowId.WaitStorage, R.string.settings_wait_storage, Choices.WaitStorage) { it.waitStorage },
                    onOff(SettingsRowId.RestartPress, R.string.settings_restart_press, Choices.RestartPress, { !it.powerMenuViaSettings }) {
                        it.restartPress
                    },
                    onOff(SettingsRowId.SleepTimer, R.string.settings_sleep_timer, Choices.SleepTimer) { it.sleepTimer },
                    onOff(SettingsRowId.QuickPanel, R.string.settings_quick_panel, Choices.QuickPanel) { it.quickPanel },
                ),
        ),
    )

private val rowsById: Map<SettingsRowId, ChoiceRow<*>> = settingsGroups.flatMap { it.rows }.associateBy { it.id }

internal fun rowOf(id: SettingsRowId): ChoiceRow<*> = rowsById.getValue(id)

/**
 * The rows [settingsGroups] lists for [config]. While the Pictures from the web row is On, its On option says what keeps the
 * [helper] from serving, if anything does. The Now playing row's On says what [nowPlayingStatus] gives for the listener's
 * [listener] access.
 */
internal fun settingsSections(
    config: TvConfig,
    helper: PosterHelper = PosterHelper.Ready,
    listener: ListenerAccess = ListenerAccess(available = true, granted = true),
): List<SettingsSection> =
    settingsGroups.map { group ->
        SettingsSection(
            group.heading,
            group.rows.filter { it.shown(config) }.map { choice ->
                val row = choice.row(config)
                val status =
                    when (row.id) {
                        SettingsRowId.WebPosters -> helperStatus(helper).takeIf { row.selected == 0 }
                        SettingsRowId.NowPlaying -> nowPlayingStatus(listener, on = row.selected == 0)
                        else -> null
                    }
                if (status != null) row.copy(options = listOf(status) + row.options.drop(1)) else row
            },
        )
    }

/** Whether the TV can give the Now playing listener notification access, and whether it has it. */
internal data class ListenerAccess(
    val available: Boolean,
    val granted: Boolean,
)

/**
 * What the Now playing row's On says in place of On: Not available on this TV where the system gives no notification access,
 * whether on or not, and Needs access while it is [on] without access. Null when On stands.
 */
internal fun nowPlayingStatus(
    listener: ListenerAccess,
    on: Boolean,
): OptionLabel? =
    when {
        !listener.available -> res(R.string.settings_now_playing_unavailable)
        on && !listener.granted -> res(R.string.settings_now_playing_needs_access)
        else -> null
    }

/** What the Pictures from the web row's On says when the [helper] cannot serve; null when it can. */
internal fun helperStatus(helper: PosterHelper): OptionLabel? =
    when (helper) {
        PosterHelper.Missing -> res(R.string.settings_poster_helper_missing)
        PosterHelper.OtherKey -> res(R.string.settings_poster_helper_other_key)
        PosterHelper.Ready -> null
    }

/** True when the option at [option] of the [row] is the Now playing row's On. */
internal fun turnsNowPlayingOn(
    row: SettingsRowId,
    option: Int,
): Boolean = row == SettingsRowId.NowPlaying && rowOf(row).valueAt(option) == true

/** True when the option at [option] of the [row] is the App highlights row's On. */
internal fun turnsShelfOn(
    row: SettingsRowId,
    option: Int,
): Boolean = row == SettingsRowId.AppShelf && rowOf(row).valueAt(option) == true

/**
 * The value of the Apps and channels row: No access without READ_TV_LISTINGS, the no-room line when Home has no [room] for
 * the cards in this layout, how many ticked sources the picker [listed], None for none, and empty while the listing loads.
 * Null while app_shelf is off, when the row is not there.
 */
internal fun shelfSourcesLabel(
    config: TvConfig,
    access: Boolean,
    listed: Set<String>?,
    room: Boolean,
): OptionLabel? {
    val shown = listed?.let { config.appShelfSources.count(it::contains) }
    return when {
        !config.appShelf -> null
        !access -> res(R.string.settings_shelf_no_access)
        !room -> res(R.string.settings_shelf_no_room)
        config.appShelfSources.isEmpty() || shown == 0 -> res(R.string.settings_shelf_none)
        shown == null -> OptionLabel.Text("")
        else -> text(shown)
    }
}

/**
 * The Apps and channels picker's entries: for each app by label, its Watch Next rows when it has any, then each of its preview
 * channels.
 */
internal fun shelfEntries(publishers: List<ShelfPublisher>): List<ShelfSourceEntry> =
    publishers.flatMap { app ->
        val watchNext =
            if (app.watchNext > 0) {
                listOf(ShelfSourceEntry(watchNextSource(app.packageName), app.packageName, app.label, null, app.watchNext))
            } else {
                emptyList()
            }
        watchNext +
            app.channels.map {
                ShelfSourceEntry(
                    channelSource(app.packageName, it.channel.key),
                    app.packageName,
                    app.label,
                    it.channel.name.ifBlank { app.label },
                    it.programs,
                )
            }
    }

/** The picker over [apps], with the entry of the [pick]ed package selected, or Off when it is not among them. */
internal fun startPicker(
    apps: List<OpenOnStartApp>,
    pick: String?,
) = OpenOnStartPicker(apps, apps.indexOfFirst { it.packageName == pick } + 1)

/**
 * The Open on start picker's entries: Off with a swatch of the [backdrop] Home shows, then each app with its art, and its
 * package under a label two or more apps share.
 */
internal fun startEntries(
    apps: List<OpenOnStartApp>,
    backdrop: Color,
): List<PickerEntry<String>> {
    val counts = apps.groupingBy { it.label }.eachCount()
    return listOf(PickerEntry<String>(res(R.string.settings_off), swatch = backdrop)) +
        apps.map { app ->
            PickerEntry(
                OptionLabel.Text(app.label),
                detail = app.packageName.takeIf { counts.getValue(app.label) > 1 },
                art = app.packageName,
            )
        }
}

/**
 * The wallpaper picker's entries: Theme default with the thumbnail of the picture Home shows for it, each picture with its
 * thumbnail, and None with a swatch of the [backdrop] Home shows without a picture, as Theme default has when it shows none.
 */
internal fun wallpaperEntries(
    picker: WallpaperPicker,
    backdrop: Color,
): List<PickerEntry<WallpaperPicture>> =
    picker.entries.mapIndexed { index, label ->
        val art = if (index == 0) picker.themeDefault else picker.pictures.getOrNull(index - 1)
        PickerEntry(label, art = art, swatch = backdrop)
    }

/**
 * The file names as the page shows them: without the extension, with "_" and "-" as spaces and the first letter upper case in
 * [locale]. The file names themselves show when that leaves a name blank or two names the same.
 */
internal fun wallpaperLabels(
    names: List<String>,
    locale: Locale = Locale.getDefault(),
): List<String> {
    val shown =
        names.map { name ->
            name
                .substringBeforeLast('.')
                .replace('_', ' ')
                .replace('-', ' ')
                .trim()
                .replaceFirstChar { it.titlecase(locale) }
        }
    return if (shown.none { it.isEmpty() } && shown.distinct().size == shown.size) shown else names
}

/** What the page calls each of [pictures]: its caption, Theme picture for wallpaper.jpg, else the name made of its file name. */
internal fun pictureLabels(pictures: List<WallpaperPicture>): List<OptionLabel> {
    val names = wallpaperLabels(pictures.map { it.fileName })
    return pictures.mapIndexed { index, picture ->
        val caption = picture.caption
        when {
            caption != null -> OptionLabel.Text(caption)
            picture.single -> res(R.string.wallpaper_theme_picture)
            else -> OptionLabel.Text(names[index])
        }
    }
}

/** The stored choice when the theme can honour it; a picture that is gone leaves the theme deciding. */
private fun honoured(
    choice: String?,
    names: List<String>,
): String? = choice?.takeIf { it == Choices.WALLPAPER_NONE || it in names }

/** The value of the Wallpaper row for a theme with [pictures], or null for a theme with none. */
internal fun wallpaperLabel(
    pictures: List<WallpaperPicture>,
    choice: String?,
): OptionLabel? {
    if (pictures.isEmpty()) return null
    val names = pictures.map { it.fileName }
    return when (val held = honoured(choice, names)) {
        null -> res(R.string.wallpaper_theme_default)
        Choices.WALLPAPER_NONE -> res(R.string.wallpaper_none)
        else -> pictureLabels(pictures)[names.indexOf(held)]
    }
}

/** The picker over [pictures]: Theme default first, None last, with the entry of the honoured [choice] selected. */
internal fun wallpaperPicker(
    pictures: List<WallpaperPicture>,
    choice: String?,
    themeDefault: WallpaperPicture? = null,
): WallpaperPicker {
    val names = pictures.map { it.fileName }
    val entries = listOf(res(R.string.wallpaper_theme_default)) + pictureLabels(pictures) + res(R.string.wallpaper_none)
    val selected =
        when (val held = honoured(choice, names)) {
            null -> 0
            Choices.WALLPAPER_NONE -> entries.lastIndex
            else -> names.indexOf(held) + 1
        }
    return WallpaperPicker(entries, pictures, selected, themeDefault)
}

/** What the picker's entry at [index] stores: null for Theme default, which removes the choice. */
internal fun wallpaperValue(
    pictures: List<WallpaperPicture>,
    index: Int,
): String? =
    when (index) {
        0 -> null
        pictures.size + 1 -> Choices.WALLPAPER_NONE
        else -> pictures[index - 1].fileName
    }
