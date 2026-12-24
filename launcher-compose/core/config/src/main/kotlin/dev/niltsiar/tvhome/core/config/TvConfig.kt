package dev.niltsiar.tvhome.core.config

import java.util.Locale

/** clock_format: the 12- or 24-hour clock whatever the TV is set to, or [System] for the TV's own. */
public enum class ClockFormat(
    internal val jsonValue: String,
) {
    System("system"),
    Hour12("12"),
    Hour24("24"),
}

/** A chosen 12 or 24 wins without asking the TV; [ClockFormat.System] asks [system] (the TV's own setting). */
public fun ClockFormat.is24Hour(system: () -> Boolean): Boolean =
    when (this) {
        ClockFormat.Hour24 -> true
        ClockFormat.Hour12 -> false
        ClockFormat.System -> system()
    }

/** The values app_shelf_cards takes. */
public val SHELF_CARD_COUNTS: List<Int> = listOf(5, 10, 20)

/** wallpaper_order: how a wallpaper collection rotates. */
public enum class WallpaperOrder(
    internal val jsonValue: String,
) {
    Shuffle("shuffle"),
    Sequential("sequential"),
}

/** header_scrim: how dark the scrim behind the header is: scaled to how bright the wallpaper is there, or always the fixed one. */
public enum class HeaderScrim(
    internal val jsonValue: String,
) {
    Auto("auto"),
    Off("off"),
}

/** glass_style: how a focused tile is lit. [Glass] is the full look; [Rim] keeps the ring alone, heavier; [Halo] adds a glow in the ring's colour to it. */
public enum class GlassStyle(
    internal val jsonValue: String,
) {
    Glass("glass"),
    Rim("rim"),
    Halo("halo"),
}

/** look: the launcher's design. [Glass] is the default; [Expressive] is the Material 3 Expressive one. */
public enum class Look(
    internal val jsonValue: String,
) {
    Glass("glass"),
    Expressive("expressive"),
}

/**
 * expressive_tile: the shape a focused tile takes in [Look.Expressive]. [Capsule] rounds its corners to half its height;
 * [Cinch] draws a band whose sides dip in, over the tile.
 */
public enum class ExpressiveTile(
    internal val jsonValue: String,
) {
    Capsule("capsule"),
    Cinch("cinch"),
}

/** The time-of-day groups of wallpaper_moods. */
public enum class WallpaperMood(
    internal val jsonValue: String,
) {
    Morning("morning"),
    Evening("evening"),
    Night("night"),
}

/**
 * The theme keys the launcher supports, with the defaults of the reference launcher's config.xml (and
 * Config.java for the theme-only keys). Package names are plain strings. A blank optional string is null.
 * [place] comes from the latitude and longitude keys, which this launcher adds: the reference reads them from config.xml.
 */
public data class TvConfig(
    val dockApps: List<String> =
        listOf("com.netflix.ninja", "com.amazon.amazonvideo.livingroom", "com.google.android.youtube.tv", "in.startv.hotstar"),
    val fillDock: Boolean = true,
    /** Apps never shown as tiles. The parser adds [topBarApps] here: a top-bar app leaves the grid. */
    val hiddenApps: List<String> = listOf("com.mediatek.wwtv.tvcenter", "com.mitv.gallery"),
    /** 1 to 8. */
    val columns: Int = 4,
    /** 0 to 3. */
    val rowsBelowDock: Int = 0,
    val singleRow: Boolean = false,
    /** Names under every tile, dimmed until focused; the dock panel and the grid's rows grow to hold them. */
    val alwaysShowNames: Boolean = false,
    /** False hides the focused tile's name and status above the dock; the reorder, dock-edit, library and top-bar lines stay. */
    val dockTitle: Boolean = true,
    /** False draws no down cue under the grid while rows of apps lie below the screen. */
    val gridScrollCue: Boolean = true,
    /** Package to the action its tile sends instead of opening the start screen. */
    val launchActions: Map<String, String> = emptyMap(),
    /** Package to the name its tile shows instead of the app's label. */
    val appLabels: Map<String, String> = emptyMap(),
    val topBarApps: List<String> = emptyList(),
    val greetingName: String? = null,
    val showGreeting: Boolean = true,
    val clockFormat: ClockFormat = ClockFormat.System,
    val dateBelowClock: Boolean = false,
    val showNetworkPill: Boolean = true,
    val showInputsPill: Boolean = true,
    /** Null with no theme applied: every top-bar button is a round icon at rest and shows its label on focus. A theme without the key gets false, as in the Java launcher: then the Wi-Fi and Settings buttons keep their labels. */
    val iconOnlyButtons: Boolean? = null,
    /** Null with no theme applied: the Inputs button is a round icon at rest and shows its label on focus. A theme without the key gets false, as in the Java launcher: the button then keeps its label at rest. */
    val iconOnlyInputs: Boolean? = null,
    /** 0 to 300 dp: the network name stays beside the Wi-Fi icon at rest, up to this width; 0 leaves the icon alone. */
    val wifiLabelWidth: Int = 0,
    /** The Wi-Fi icon turns green while the TV is online. */
    val wifiStatusColor: Boolean = false,
    /** With [wifiStatusColor]: orange while connected without internet, red while offline. */
    val wifiStatusWarnings: Boolean = false,
    /** Package of the VPN app the network button opens instead of Wi-Fi settings. */
    val vpnApp: String? = null,
    val cinematicHome: Boolean = false,
    /** Percent, 0 to 100. */
    val cinematicArt: Int = 50,
    /** Percent, 0 to 100. */
    val cinematicScrim: Int = 100,
    /** With [cinematicHome]: false leaves out the dock position dots under the app's name. */
    val cinematicDots: Boolean = true,
    /** With [cinematicHome]: the dock keeps the neutral focus highlight instead of the focused app's colour. */
    val cinematicWhiteFocus: Boolean = false,
    /** The glow in the focused app's colour behind the cinematic shelf. */
    val ambientGlow: Boolean = true,
    /** The glow takes a new app's colour in one frame instead of dipping and fading. */
    val glowSnap: Boolean = false,
    /** The focus highlight takes the focused app's colour on every tile; false limits it to the dock. */
    val appGlow: Boolean = true,
    /** 30 to 100: the dock panel's tint is 0.85 times this percent. Null: the tint that lightens on a bright wallpaper. */
    val dockOpacity: Int? = null,
    /** The dock panel takes the light tint whatever the TV's night mode. */
    val dockGlass: Boolean = false,
    /** False draws no dock panel, frost, rim or shadow: the tiles float on the wallpaper. */
    val dockBand: Boolean = true,
    /** The focused dock tile lights the dock's top rim and floor in its colour. */
    val dockEdgeLight: Boolean = true,
    /** The dock panel's padding is the same on all four sides: its side padding, the room the focus ring needs, all round. */
    val dockEvenPadding: Boolean = false,
    /** Opaque ARGB. */
    val backgroundColor: Int = OPAQUE_BLACK,
    val headerScrim: HeaderScrim = HeaderScrim.Auto,
    val glassStyle: GlassStyle = GlassStyle.Glass,
    val look: Look = Look.Glass,
    /** Opaque ARGB, the colour the [Look.Expressive] scheme grows from; null lets the wallpaper, the sky or the time of day pick it. */
    val expressiveSeed: Int? = null,
    /** Read only with [look] [Look.Expressive]; a value that is not `capsule` or `cinch` keeps [ExpressiveTile.Capsule]. */
    val expressiveTile: ExpressiveTile = ExpressiveTile.Capsule,
    /** Whether the theme may show a wallpaper at all. */
    val wallpaper: Boolean = true,
    /** 0 to 1440; 0 shows one picture. */
    val wallpaperRotationMinutes: Int = 0,
    /** Percent, 0 to 90. */
    val wallpaperDim: Int = 0,
    val wallpaperOrder: WallpaperOrder = WallpaperOrder.Shuffle,
    /** Picture file names per mood; an empty map rotates through the whole collection. */
    val wallpaperMoods: Map<WallpaperMood, Set<String>> = emptyMap(),
    val wallpaperCaptions: Boolean = false,
    /** Decode wallpapers in 32-bit colour instead of RGB_565. */
    val wallpaperTrueColor: Boolean = false,
    /** Percent, 0 to 100; 0 shows no time-of-day sky. */
    val skyIntensity: Int = 0,
    /** Where the TV is, for the sun's times; null uses fixed times. */
    val place: Place? = null,
    /** The first row is a dock: its tiles can be replaced from the tile menu and the Settings menu. */
    val dockRow: Boolean = true,
    val animations: Boolean = true,
    val reducedMotion: Boolean = false,
    val focusOvershoot: Boolean = false,
    val tileMenu: Boolean = true,
    /** The tile menu has a "Move to" row that puts the app first or last in the dock or the grid in one choice. */
    val moveToMenu: Boolean = false,
    /** A top-bar button turns reorder mode on and off. */
    val reorderButton: Boolean = false,
    /** The header Settings action opens Launcher settings directly. */
    val launcherSettingsButton: Boolean = false,
    val appLibrary: Boolean = false,
    /** With [appLibrary]: OK in the library changes an app's Home shortcut, never opens it. */
    val appLibrarySelection: Boolean = false,
    /** With [appLibrary]: a round top-bar button opens the library. */
    val libraryButton: Boolean = false,
    val libraryApps: List<String> = emptyList(),
    val libraryExcludedApps: List<String> = emptyList(),
    val showLibraryPill: Boolean = true,
    val libraryOkOpens: Boolean = false,
    /** With [appLibrary]: the MENU key switches the library to a least used first order, and each card says when it was last opened. */
    val libraryLeastUsed: Boolean = false,
    val inputSources: List<String> = emptyList(),
    val inputAction: String? = null,
    val inputUriScheme: String? = null,
    val liveTvPackage: String? = "com.mediatek.wwtv.tvcenter",
    val liveTvAction: String? = null,
    val liveTvInputId: String? = null,
    val bootToLiveTv: Boolean = false,
    /** The service or activity ("package/class") of the TV's own source panel, for TVs with no TvInputManager list. */
    val sourcePanelService: String? = null,
    val sourcePanelAction: String? = null,
    /** One int extra for the source panel, "name=value". */
    val sourcePanelExtra: String? = null,
    /** List Coocaa OS (Skyworth) sources in the Inputs menu when TvInputManager lists nothing. */
    val coocaaSources: Boolean = false,
    /** Ports with nothing connected, and the AV jacks, fold behind "More inputs". */
    val inputsConnectedOnly: Boolean = false,
    /** The TV puts port states on the wrong port: ports show none, CEC device rows show their own. */
    val inputsCecStateOnly: Boolean = false,
    /** A device switched on while Home shows (an HDMI port goes to connected) is offered on the Inputs button. */
    val inputArrival: Boolean = false,
    /** The inputs pinned to Home show as tiles at the grid's end, in the place a Move gives them. */
    val inputTiles: Boolean = false,
    /** A quiet mark on the app the household usually opens at this time of day; Home keeps a log of its launches for it. */
    val habitHint: Boolean = false,
    /** With [habitHint]: arriving on Home at boot or with the Home key from an app, focus goes to the usual app's tile. */
    val focusHabitApp: Boolean = false,
    /** With focus on a dock app, Home shows that app's own items from the TV provider; needs READ_TV_LISTINGS. */
    val appShelf: Boolean = false,
    /**
     * With [appShelf]: the sources the shelf reads, "<package>" for an app's Watch Next rows and "<package>/<channel key>" for
     * one of its preview channels, the key being the channel's internal_provider_id or, without one, its row id.
     */
    val appShelfSources: List<String> = emptyList(),
    /**
     * With [appShelf]: a card whose poster is an `https` URL asks the poster helper app for that picture. Only the URL leaves
     * Home, and only while the helper is installed and signed with Home's key.
     */
    val appShelfWebPosters: Boolean = false,
    /** With [appShelfWebPosters]: an `http` poster, such as a media server's on the home network, is asked for too. */
    val appShelfLanPosters: Boolean = false,
    /** With [appShelf]: the most cards one app's shelf shows, one of [SHELF_CARD_COUNTS]. */
    val appShelfCards: Int = 10,
    /**
     * With [appShelf]: what a dock app's media session plays leads its shelf, read through the launcher's notification listener,
     * which Home switches on only while this is on.
     */
    val nowPlaying: Boolean = false,
    /** OK on an app tile dips it and brightens its ring; a slow start says the app is opening and takes no second OK. */
    val pressFeedback: Boolean = false,
    /** Days, 0 to 3650: a grid tile whose app Home has not opened for more than this many days is drawn faded; 0 fades none. */
    val unusedFadeDays: Int = 0,
    /** Answer the system's VIEW_INPUTS request by opening the Inputs menu. */
    val handleViewInputs: Boolean = false,
    /** Seconds the boot's app waits for a validated network, 0 to 600; 0 opens it at once. */
    val openOnStartNetworkWait: Int = 0,
    /** Launcher settings gets an Open on start row. */
    val openOnStartChoice: Boolean = false,
    /** With [openOnStartChoice]: the chosen app also opens when the screen comes back on. */
    val openOnStartOnWake: Boolean = false,
    /** "keycode:package" or "KEYCODE_NAME:package" entries, parsed where the key service reads them. */
    val appKeys: List<String> = emptyList(),
    val settingsKeyKeycodes: List<Int> = emptyList(),
    /** Raw scancodes of remote buttons that open Settings, for remotes that send no usable keycode. */
    val settingsKeyScancodes: List<Int> = emptyList(),
    /** A remote Settings button clears the TV Settings task before opening it, so Back goes Home on boards whose firmware adds its own page to that task. */
    val settingsKeyClearTask: Boolean = false,
    /** More remote buttons that open the input switcher, taken by the key service whatever [captureInputKeys] says. */
    val inputKeyKeycodes: List<Int> = emptyList(),
    /** The key service takes KEYCODE_TV and KEYCODE_TV_INPUT to open the input switcher; off leaves them to the TV. */
    val captureInputKeys: Boolean = false,
    /** False keeps the key service from filtering key events, for firmware that loses key repeat once any service filters. */
    val keyFilter: Boolean = true,
    /** With [keyFilter]: the key service stops filtering while a game controller is connected. */
    val gamepadPassthrough: Boolean = false,
    /** The key service swallows Volume Up and Down and repeats a held one itself. */
    val consumeVolumeKeys: Boolean = false,
    /** With [keyFilter]: a volume change stops the key service filtering for 4 s, for firmware where a held volume key repeats only without a filter. */
    val volumePausesFilter: Boolean = false,
    /** Package of the stock launcher whose home screen is sent back here; null leaves it alone. */
    val stockHomeRedirect: String? = null,
    /** The key service takes every Home press, a held one too, instead of Android's long-press action. */
    val homeLongPressHome: Boolean = false,
    /** Channel Up and Down do nothing while Home is in front, where the TV would open its Live TV app for them. */
    val homeIgnoreChannelKeys: Boolean = false,
    val powerOnHome: Boolean = false,
    val powerOnHomeAlways: Boolean = false,
    /** After the first tile load, one more load when storage mounts or 10 s later, for apps on adopted USB storage. */
    val waitStorage: Boolean = false,
    /** After a force stop, Home puts the key service back on the enabled list; needs WRITE_SECURE_SETTINGS granted over adb. */
    val restoreKeyServices: Boolean = false,
    /** Restart TV in the Settings menu asks on Home, then the key service presses Restart in the system power dialog. */
    val restartPress: Boolean = false,
    /** Restart TV opens the About page of TV Settings, for firmware whose system power dialog crashes the system UI. */
    val powerMenuViaSettings: Boolean = false,
    /**
     * A sleep timer in the Settings menu and the app_keys word sleep_timer: the key service puts the TV in standby when it
     * ends, after a card over the last 60 s. Needs the key service bound and Android 9.
     */
    val sleepTimer: Boolean = false,
    /**
     * A held Home opens a panel of quick actions over any app, from the key service with the key filter on; a short press
     * still goes Home. Also a row in the Settings menu.
     */
    val quickPanel: Boolean = false,
    /** Minutes Home may sit untouched before the clock screensaver, 0 to 1440; 0 is off. */
    val homeIdleClockMinutes: Int = 0,
    /** Back on Home opens the clock screensaver instead of doing nothing. */
    val backOpensClock: Boolean = false,
    val clockWallpaper: Boolean = false,
    /** Percent, 0 to 90. */
    val clockWallpaperDim: Int = 50,
    val clockGlow: Boolean = true,
    /** The language the launcher shows itself in instead of the TV's; null follows the TV. */
    val locale: Locale? = null,
) {
    /** [restartPress] needs the system power dialog, which [powerMenuViaSettings] keeps closed. */
    public val restartAsks: Boolean get() = restartPress && !powerMenuViaSettings
}

/** A point on Earth: [latitude] -90 to 90 and [longitude] -180 to 180, in degrees. */
public data class Place(
    val latitude: Double,
    val longitude: Double,
)

internal const val OPAQUE_BLACK: Int = 0xFF000000.toInt()

/**
 * What [parseTvConfig] found. [unknownKeys] are in neither the supported nor the unsupported set.
 * [unsupportedKeys] are keys the reference launcher knows and this one does not use: not an error.
 * [rejectedKeys] are supported keys whose value had a bad type or range, so the default stayed.
 * [overlayApplied] is false when the text was too large or not a JSON object, and [config] is the defaults.
 */
public data class ParsedConfig(
    val config: TvConfig,
    val unknownKeys: List<String>,
    val unsupportedKeys: List<String>,
    val rejectedKeys: List<String>,
    val overlayApplied: Boolean,
)
