package dev.niltsiar.tvhome.data.apps

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect
import androidx.core.content.ContextCompat
import dev.niltsiar.tvhome.core.config.TvConfig
import dev.niltsiar.tvhome.core.model.AppEntry
import dev.niltsiar.tvhome.core.model.AppList
import dev.niltsiar.tvhome.core.model.InputTile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

private const val TAG = "TvHome.Apps"
private const val TOP_BAR_ICON_DP = 22
private const val STORAGE_WAIT_MS = 10_000L

/**
 * The tiles Home shows, read the way the reference launcher reads them: the TV launcher activities, plus phone
 * launcher activities of packages added in the library or through library_apps, and with input_tiles the pinned inputs,
 * ordered by [arrange].
 *
 * [apps] emits the labels first, then the same list with banners or icons decoded to a tile 16:9 at the width
 * [tileWidthPx] gives for the columns, and again, images included, each time the installed apps, the pins, the columns
 * or input_tiles change.
 * The apps change comes from package broadcasts while
 * Home is started ([onStart], [onStop]), and from PackageManager's changed-packages log when Home starts again,
 * which catches what happened while it was stopped. With wait_storage, the first [onStart] of the process also waits for
 * storage to mount, for apps on adopted USB storage, and loads the tiles once more when it does or 10 s later.
 */
public class PackageManagerAppsProvider(
    private val context: Context,
    private val config: StateFlow<TvConfig>,
) {
    private class SizedImages(
        val widthPx: Int,
        val images: TileImages,
    )

    private data class AppVersion(
        val refresh: Int,
        val trim: Int,
        val columns: Int,
        val inputTiles: Boolean,
    )

    @Volatile
    private var sized: SizedImages? = null
    private val columns = config.map { it.columns }.distinctUntilChanged()
    private val orderFile = File(context.filesDir, ORDER_FILE_NAME)
    internal val library = LibraryStore(context.filesDir)
    private val inputPins = InputPinStore(context.filesDir)
    private val refreshes = MutableStateFlow(0)

    /** Counts the [trimImages] calls. */
    private val trims = MutableStateFlow(0)

    /** Set by [trimImages], cleared when a list with images goes out: the next start loads the images again. */
    @Volatile
    private var imagesDropped = false
    private val versions = refreshes.combine(trims, ::Pair)
    private val appVersions = combine(refreshes, trims, columns, config.map { it.inputTiles }.distinctUntilChanged(), ::AppVersion)
    private val packageFilter =
        IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
    private val packageReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                // An update sends REMOVED then ADDED: keep the tile until the new APK is in.
                if (intent.action == Intent.ACTION_PACKAGE_REMOVED && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
                requestRefresh()
            }
        }
    private var receiving = false
    private var storageChecked = false
    private var waitingForStorage = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val storageTimeout = Runnable { storageReady() }
    private val storageReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) = storageReady()
        }

    /** The activities of the list on screen, for [heroArt]. */
    @Volatile
    private var infos: Map<String, ResolveInfo> = emptyMap()
    private val heroArts = ConcurrentHashMap<String, ImageBitmap>()

    /** The PackageManager sequence number the last load started from, or null before the first load. */
    @Volatile
    private var packageSequence: Int? = null

    public val apps: Flow<AppList> =
        flow {
            var seen = refreshes.value
            var trimmed = trims.value
            var seenColumns = config.value.columns
            var seenInputTiles = config.value.inputTiles
            var loaded = load()
            emit(loaded.toAppList(withImages = false))
            emit(loaded.toAppList(withImages = true))
            imagesDropped = false
            // A refresh shows no bare labels first: that would blank every banner for a frame.
            appVersions.collect { (version, trim, tileColumns, inputTiles) ->
                if (version != seen || inputTiles != seenInputTiles) {
                    seen = version
                    trimmed = trim
                    seenColumns = tileColumns
                    seenInputTiles = inputTiles
                    loaded = load()
                    emit(loaded.toAppList(withImages = true))
                    imagesDropped = false
                } else if (tileColumns != seenColumns) {
                    seenColumns = tileColumns
                    emit(loaded.toAppList(withImages = !imagesDropped))
                } else if (trim != trimmed) {
                    trimmed = trim
                    emit(loaded.toAppList(withImages = false))
                }
            }
        }.flowOn(Dispatchers.IO)

    /** The top_bar_apps that can be opened, loaded again each time the installed apps change. */
    public val topBarApps: Flow<List<AppEntry>> =
        flow {
            var seen = refreshes.value
            var trimmed = trims.value
            var bar = loadTopBarApps()
            emit(bar)
            versions.collect { (version, trim) ->
                if (version != seen) {
                    seen = version
                    trimmed = trim
                    bar = loadTopBarApps()
                    emit(bar)
                } else if (trim != trimmed) {
                    trimmed = trim
                    emit(bar.map { it.copy(image = null) })
                }
            }
        }.flowOn(Dispatchers.IO)

    /**
     * The softened art of the tile [key] for the cinematic shelf, made on the first ask and kept until the app list
     * changes; null when the tile is gone or has no art.
     */
    public suspend fun heroArt(key: String): ImageBitmap? =
        withContext(Dispatchers.IO) {
            heroArts[key] ?: run {
                val loaded = infos
                val info = loaded[key] ?: return@run null
                val art =
                    try {
                        tileImages().artwork(info.activityInfo) { info.loadIcon(context.packageManager) }?.let(::heroArtFrom)
                    } catch (e: RuntimeException) {
                        Log.w(TAG, "no hero art for $key: $e")
                        null
                    }
                if (art != null && loaded === infos) heroArts[key] = art
                art
            }
        }

    /**
     * The art of the tile [key] for the shape-shift hero in a square [side] px across ([shapeArtFrom]): its largest banner
     * whole in the [box] of its width-to-height ratio, else its icon covering the square, made on each ask (the hero keeps
     * it); null when the tile is gone or has no art.
     */
    public suspend fun heroShapeArt(
        key: String,
        side: Int,
        box: (Float) -> IntRect,
    ): ImageBitmap? =
        withContext(Dispatchers.IO) {
            val info = infos[key] ?: return@withContext null
            try {
                val art = tileImages().largestArtwork(info.activityInfo) { info.loadIcon(context.packageManager) }
                art?.let { shapeArtFrom(it, side, box) }
            } catch (e: RuntimeException) {
                Log.w(TAG, "no hero shape art for $key: $e")
                null
            }
        }

    /**
     * The art of [packageName]'s TV entry point as its tile shows it (its banner, else its icon in the middle) at [width] x
     * [height] pixels, made by the tile's loader; null when the app has no TV entry point or its art fails to load.
     */
    public suspend fun art(
        packageName: String,
        width: Int,
        height: Int,
    ): ImageBitmap? =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val tv = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER).setPackage(packageName)
            val info = pm.queryIntentActivities(tv, 0).firstOrNull() ?: return@withContext null
            try {
                TileImages(context, width, height).load(info.activityInfo) { info.loadIcon(pm) }.image
            } catch (e: RuntimeException) {
                Log.w(TAG, "no artwork for $packageName: $e")
                null
            }
        }

    /**
     * Keeps the owner's tile order: [keys] first to last. [docked] says how many lead the dock when fill_dock is off,
     * else it is -1. Loads the tiles again, sorted by it. False, with a log line, when the file could not be written.
     */
    public suspend fun saveOrder(
        keys: List<String>,
        docked: Int,
    ): Boolean =
        withContext(Dispatchers.IO) {
            writeOrder(orderFile, Order(Order.dockKey(config.value.dockApps), keys, docked)).also { if (it) requestRefresh() }
        }

    /** Pins [tile] to Home under [label] and loads the tiles again. False, with a log line, when the pin was not saved. */
    public suspend fun pinInput(
        tile: InputTile,
        label: String,
    ): Boolean = withContext(Dispatchers.IO) { inputPins.pin(tile, label).also { if (it) requestRefresh() } }

    /** Unpins the input [id] and loads the tiles again. False, with a log line, when the change was not saved. */
    public suspend fun unpinInput(id: String): Boolean =
        withContext(Dispatchers.IO) { inputPins.unpin(id).also { if (it) requestRefresh() } }

    /** Counts the loads asked for: package changes and [libraryChanged]. A collector starts at the current count. */
    internal val changes: Flow<Int> get() = refreshes

    /** The owner's library choices changed: load the tiles again. */
    internal fun libraryChanged() = requestRefresh()

    /** The library choices with the config's library_apps added. */
    internal fun libraryChoices(): LibraryChoices = library.load().let { it.copy(added = it.added + config.value.libraryApps) }

    /**
     * Memory is short while Home is stopped: let go of the hero arts, and send the tiles and top-bar apps on again without
     * their images. Nothing is reordered or saved. The next [onStart] loads the images again. Main thread.
     */
    public fun trimImages() {
        heroArts.clear()
        imagesDropped = true
        trims.update { it + 1 }
    }

    /**
     * Home is on screen: follow package changes, and reload now if some happened while it was not or if [trimImages]
     * dropped the images. Main thread.
     */
    public fun onStart() {
        if (!receiving) {
            ContextCompat.registerReceiver(context, packageReceiver, packageFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiving = true
        }
        if (!storageChecked) {
            storageChecked = true
            if (config.value.waitStorage) waitForStorage()
        }
        val changed = packageSequence?.let { context.packageManager.getChangedPackages(it) }
        if (imagesDropped || (changed != null && changed.packageNames.isNotEmpty())) requestRefresh()
    }

    /** Home left the screen: package changes wait for [onStart]. Main thread. */
    public fun onStop() {
        if (receiving) {
            context.unregisterReceiver(packageReceiver)
            receiving = false
        }
    }

    private fun waitForStorage() {
        val filter = IntentFilter(Intent.ACTION_MEDIA_MOUNTED).apply { addDataScheme("file") }
        ContextCompat.registerReceiver(context, storageReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        mainHandler.postDelayed(storageTimeout, STORAGE_WAIT_MS)
        waitingForStorage = true
    }

    private fun storageReady() {
        if (!waitingForStorage) return
        waitingForStorage = false
        mainHandler.removeCallbacks(storageTimeout)
        context.unregisterReceiver(storageReceiver)
        requestRefresh()
    }

    private fun loadTopBarApps() =
        loadTopBarApps(context, config.value.topBarApps, (TOP_BAR_ICON_DP * context.resources.displayMetrics.density).roundToInt())

    private fun requestRefresh() = refreshes.update { it + 1 }

    /** The tile art maker for the columns now; made again when they change the tile width. */
    private fun tileImages(): TileImages {
        val width = with(context.resources.displayMetrics) { tileWidthPx(widthPixels, config.value.columns, density) }
        sized?.takeIf { it.widthPx == width }?.let { return it.images }
        return TileImages(context, width, width * 9 / 16).also { sized = SizedImages(width, it) }
    }

    private class Loaded(
        val arrangement: Arrangement,
        val infos: Map<String, ResolveInfo>,
        val tvPackages: Set<String>,
        val homePackages: Set<String>,
    )

    private fun load(): Loaded {
        val pm = context.packageManager
        val since = packageSequence ?: 0
        packageSequence = pm.getChangedPackages(since)?.sequenceNumber ?: since
        val leanback =
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER), 0).toMutableList()
        // The Fire TV Appstore has no leanback activity: its FIND_LAUNCH one stands in.
        if (leanback.none { it.activityInfo.packageName == AMAZON_STORE }) {
            pm.resolveActivity(Intent(AMAZON_STORE_ACTION).setPackage(AMAZON_STORE), 0)?.let(leanback::add)
        }
        val tvPackages = leanback.mapTo(HashSet()) { it.activityInfo.packageName }
        val homePackages =
            pm
                .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
                .mapTo(HashSet()) { it.activityInfo.packageName }
        val found = leanback.toMutableList()
        val choices = libraryChoices()
        if (choices.added.isNotEmpty()) {
            val seen = HashSet(tvPackages)
            val phone = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            phone.filterTo(found) { it.activityInfo.packageName in choices.added && seen.add(it.activityInfo.packageName) }
        }
        val infos = HashMap<String, ResolveInfo>()
        val candidates =
            found.map { info ->
                val activity = info.activityInfo
                val key = ComponentName(activity.packageName, activity.name).flattenToShortString()
                infos[key] = info
                Candidate(key, activity.packageName, info.loadLabel(pm).toString(), activity.exported)
            }
        val now = config.value
        val pins = if (now.inputTiles) inputPins.load() else emptyList()
        val arrangement = arrange(candidates, tvPackages, now, readOrder(orderFile), context.packageName, choices, pins)
        this.infos = infos
        heroArts.clear()
        return Loaded(arrangement, infos, tvPackages, homePackages)
    }

    private fun Loaded.toAppList(withImages: Boolean): AppList {
        val pm = context.packageManager
        val apps =
            arrangement.tiles.map { tile ->
                tile.input?.let { return@map AppEntry(key = tile.candidate.key, packageName = "", label = tile.label, input = it) }
                val info = infos.getValue(tile.candidate.key)
                val art = if (withImages) tileArt(info, pm) else null
                AppEntry(
                    key = tile.candidate.key,
                    packageName = tile.candidate.packageName,
                    label = tile.label,
                    image = art?.image,
                    accent = art?.let { Color(it.accent) } ?: Color.Unspecified,
                    edge = art?.edge?.let { Color(it) } ?: Color.Unspecified,
                    leanback = tile.candidate.packageName in tvPackages,
                    iconArt = art?.fromIcon == true,
                    lightArt = art?.light == true,
                    homeLauncher = tile.candidate.packageName in homePackages,
                )
            }
        return AppList(apps, arrangement.docked)
    }

    /** One app's broken artwork must not take Home down: its tile shows the name instead. */
    private fun tileArt(
        info: ResolveInfo,
        pm: PackageManager,
    ) = try {
        tileImages().load(info.activityInfo) { info.loadIcon(pm) }
    } catch (e: RuntimeException) {
        Log.w(TAG, "no artwork for ${info.activityInfo.packageName}: $e")
        TileArt(null, NO_ART_ACCENT)
    }
}
