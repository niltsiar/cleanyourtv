package dev.niltsiar.tvhome

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.niltsiar.tvhome.core.config.TvConfig
import dev.niltsiar.tvhome.core.designsystem.TvTheme
import dev.niltsiar.tvhome.core.designsystem.focusStyle
import dev.niltsiar.tvhome.core.designsystem.motion
import dev.niltsiar.tvhome.core.designsystem.rememberGlassState
import dev.niltsiar.tvhome.core.model.AppEntry
import dev.niltsiar.tvhome.core.model.InputTarget
import dev.niltsiar.tvhome.core.model.ShelfItem
import dev.niltsiar.tvhome.core.model.startActivitySafely
import dev.niltsiar.tvhome.data.apps.LaunchResult
import dev.niltsiar.tvhome.data.shelf.startShelfItem
import dev.niltsiar.tvhome.feature.home.NO_ARRIVAL
import dev.niltsiar.tvhome.feature.library.MoleculeLibraryViewModel
import dev.niltsiar.tvhome.service.keys.PowerMenu
import dev.niltsiar.tvhome.service.keys.QuickPanel
import dev.niltsiar.tvhome.service.keys.ServiceRepair
import dev.niltsiar.tvhome.service.keys.SleepTimer
import dev.niltsiar.tvhome.service.keys.VendorKeys
import dev.niltsiar.tvhome.service.keys.homeResumed
import dev.niltsiar.tvhome.service.keys.keyPressedOnHome
import dev.niltsiar.tvhome.service.media.NowPlayingAccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import dev.niltsiar.tvhome.feature.home.R as FeatureR

class MainActivity : ComponentActivity() {
    private val graph get() = (application as TvHomeApplication).graph

    /** The stored choices over the theme: composition follows the flow, a key handler reads the value when the key arrives. */
    private val config get() = graph.configRepository.config
    private var homePresses by mutableIntStateOf(0)

    /** The Home press that brought Home back from outside ([homeKeyArrives]), 0 for this Home's start, or [NO_ARRIVAL]. */
    private var arrivalPress by mutableIntStateOf(NO_ARRIVAL)
    private var inputsRequests by mutableIntStateOf(0)
    private var bootOpening: Job? = null
    private var wakeOpening: Job? = null

    /** The Launcher settings page was launched and onResume has not yet handed its result to Home. */
    private var settingsOpen = false

    /** The page's result, until onResume hands it to Home. */
    private var settingsResult: Boolean? = null

    /** A Home key press ended the page: Home's own Home-key focus then wins over the return to the Settings button. */
    private var homeKeyOverSettings = false
    private var settingsCloses = 0
    private var settingsClosing by mutableStateOf<SettingsClosing?>(null)
    private val settingsPage =
        registerForActivityResult(LauncherSettingsPage) { reorder -> settingsResult = reorder }

    /**
     * Between onResume and onPause: Home is in front. The lifecycle state is not enough, it only reaches RESUMED after
     * onResume returns. The idle clock and the vendor keys run only then: a key's UP can still reach Home after onPause,
     * when that key opened another app.
     */
    private var resumed = false
    private val vendorKeys by lazy { VendorKeys(this, config, graph.systemSettings, graph.appLauncher, ::openSettingsFromKey) }
    private val idleClock by lazy {
        IdleClock({ TimeUnit.MINUTES.toMillis(config.value.homeIdleClockMinutes.toLong()) }, { resumed }, ::showClock)
    }
    private val library: MoleculeLibraryViewModel by viewModels {
        viewModelFactory {
            initializer {
                MoleculeLibraryViewModel(
                    graph.librarySources,
                    config,
                    resources.configuration.locales[0],
                )
            }
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(launcherContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // This is Home: Back has nowhere to go, unless back_opens_clock.
        onBackPressedDispatcher.addCallback(this) { if (config.value.backOpensClock) showClock() }
        // Not after a recreate: the launch intent survives it and would open the library or the list again. A new Home that
        // opens nothing is an arrival: it has no window focus yet.
        if (savedInstanceState == null) {
            when (val request = homeRequestOf(intent, packageName)) {
                HomeRequest.HomeKey, HomeRequest.None -> if (homeKeyArrives(windowFocused = false, intent)) arrivalPress = 0
                else -> handle(request)
            }
        }
        // handle_view_inputs and restore_key_services are theme-only: read once, here.
        applyViewInputsHandler(config.value.handleViewInputs)
        lifecycleScope.launch {
            graph.openOnStart.wakes.collect {
                wakeOpening?.cancel()
                wakeOpening = launch { graph.openOnStart.openOnWake(::openIntent) }
            }
        }
        if (config.value.restoreKeyServices) ServiceRepair.restore(this)
        lifecycleScope.launch {
            config.map { it.appShelf }.distinctUntilChanged().collect { on -> if (!on) graph.shelfPosters.trim() }
        }
        lifecycleScope.launch(Dispatchers.IO) {
            config.map { it.nowPlaying }.distinctUntilChanged().collect { on -> NowPlayingAccess.setEnabled(this@MainActivity, on) }
        }
        setContent {
            val current = config.collectAsStateWithLifecycle()
            val motion by current.derived(TvConfig::motion)
            val focusStyle by current.derived(TvConfig::focusStyle)
            val look by current.derived(TvConfig::look)
            val expressiveTile by current.derived(TvConfig::expressiveTile)
            val seed = graph.houseSeed.collectAsStateWithLifecycle()
            val appLibrary by current.derived(TvConfig::appLibrary)
            TvTheme(look = look, seed = { seed.value }, motion = motion, focusStyle = focusStyle, expressiveTile = expressiveTile) {
                val glass = rememberGlassState()
                val libraryOpen = if (appLibrary) library.uiState.collectAsStateWithLifecycle() else null
                HomeHost(
                    graph = graph,
                    onLaunchApp = ::launchApp,
                    onOpenShelfItem = ::openShelfItem,
                    onOpenSettings = ::openSettings,
                    onOpenNetwork = ::openNetwork,
                    onOpenWifiSettings = ::openWifiSettings,
                    onOpenAppInfo = ::openAppInfo,
                    onOpenNativeSettings = ::openNativeSettings,
                    onOpenLauncherSettings = ::openLauncherSettings,
                    onOpenPowerMenu = PowerMenu::open,
                    onPressRestart = PowerMenu::restart,
                    onStepSleepTimer = SleepTimer::step,
                    onOpenQuickPanel = QuickPanel::open,
                    onOrderNotSaved = ::orderNotSaved,
                    onLibrarySaveFailed = ::librarySaveFailed,
                    onOpenInput = ::openInput,
                    onNoInputs = { toast(R.string.no_inputs) },
                    onInputNotAvailable = { toast(R.string.not_available) },
                    glass = glass,
                    libraryOpen = { libraryOpen?.value?.open == true },
                    onOpenLibrary = { library.onOpen() },
                    homePresses = { homePresses },
                    arrivalPress = { arrivalPress },
                    inputsRequests = { inputsRequests },
                    settingsClosing = { settingsClosing },
                    overlays = {
                        if (appLibrary) {
                            LibraryHost(
                                graph = graph,
                                viewModel = library,
                                onLaunchApp = ::launchLibraryApp,
                                onOpenAppInfo = ::openAppInfo,
                                onSaveFailed = ::librarySaveFailed,
                            )
                        }
                    },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        graph.appsProvider.onStart()
        graph.inputsProvider.onStart()
        graph.networkMonitor.onStart()
        graph.timeChanges.onStart()
        graph.wallpaperProvider.onStart()
        graph.shelfPosters.onStart()
    }

    override fun onStop() {
        super.onStop()
        graph.appsProvider.onStop()
        graph.inputsProvider.onStop()
        graph.networkMonitor.onStop()
        graph.timeChanges.onStop()
        graph.wallpaperProvider.onStop()
        graph.shelfPosters.onStop()
        // The key service keeps the process in the foreground: Android sends RUNNING_LOW once, often while Home is still in
        // front, and calls onTrimMemory again only when the level changes. The level it last sent counts now that Home is gone.
        releaseOnTrim(ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).lastTrimLevel)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        releaseOnTrim(level)
    }

    /**
     * Another app needs the memory while Home is stopped: drop the artwork, the picture and the shelf posters, which Home loads
     * again when it shows them.
     */
    private fun releaseOnTrim(level: Int) {
        if (!shouldReleaseOnTrim(level, lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))) return
        graph.appsProvider.trimImages()
        graph.wallpaperProvider.releasePicture()
        graph.shelfPosters.trim()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        homeResumed(true)
        // The result and a Home key press that ended the page both arrive before onResume, in either order.
        settingsResult?.let { reorder ->
            if (!homeKeyOverSettings) settingsClosing = SettingsClosing(reorder, ++settingsCloses)
            settingsResult = null
            settingsOpen = false
            homeKeyOverSettings = false
        }
        bootOpening = lifecycleScope.launch { graph.openOnStart.openAfterBoot(::openInput, ::openIntent) }
        idleClock.restart()
    }

    /** Any key or touch on Home restarts the countdown to the idle clock. */
    override fun onUserInteraction() {
        super.onUserInteraction()
        idleClock.restart()
    }

    /**
     * Vendor keys (TCL's Netflix button, 4062) never reach the key service, only the focused window, so their app_keys
     * entries run here too or nowhere; so does a Settings button the service is not there to take. Only while resumed:
     * onPause releases Home's holds, and a DOWN taken after that would arm one nothing releases. Channel Up and Down with
     * home_ignore_channel_keys go first and need no resume: Home only has to be the window that receives them. Any key
     * first disarms power_on_home ([keyPressedOnHome]).
     */
    @SuppressLint("RestrictedApi") // androidx marks the override restricted, but it is the only hook that sees every key first
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        keyPressedOnHome(event)
        return isIgnoredChannelKey(config.value.homeIgnoreChannelKeys, event.keyCode) ||
            (resumed && vendorKeys.handle(event)) ||
            super.dispatchKeyEvent(event)
    }

    /** Leaving Home before the network came back keeps the boot's or the wake's app closed; the boot is already written. */
    override fun onPause() {
        super.onPause()
        resumed = false
        homeResumed(false)
        bootOpening?.cancel()
        wakeOpening?.cancel()
        vendorKeys.release()
        idleClock.cancel()
    }

    /** The Home key that ends the Launcher settings page is no arrival: Home's focus is as for a press on Home. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val request = homeRequestOf(intent, packageName)
        val arrives = request == HomeRequest.HomeKey && !settingsOpen && homeKeyArrives(hasWindowFocus(), intent)
        handle(request)
        if (arrives) arrivalPress = homePresses
    }

    /**
     * The intent of an open request is replaced so a later recreate does not act on it again. With app_library off there
     * is no library, so OpenLibrary only brings Home forward; ShowInputs closes the library first, as the Home key does.
     */
    private fun handle(request: HomeRequest) {
        when (request) {
            HomeRequest.OpenLibrary -> {
                setIntent(Intent(Intent.ACTION_MAIN))
                if (config.value.appLibrary) library.onOpen()
            }

            HomeRequest.ShowInputs -> {
                setIntent(Intent(Intent.ACTION_MAIN))
                if (config.value.appLibrary) library.onClose()
                inputsRequests++
            }

            HomeRequest.OpenLauncherSettings -> {
                setIntent(Intent(Intent.ACTION_MAIN))
                openLauncherSettings()
            }

            HomeRequest.HomeKey -> {
                if (settingsOpen) homeKeyOverSettings = true
                if (config.value.appLibrary) library.onClose()
                homePresses++
            }

            HomeRequest.None -> {
                Unit
            }
        }
    }

    private fun showClock() {
        startActivity(Intent(this, ClockActivity::class.java))
    }

    /** Opens a Home tile; true when an app started, false when none could or the tile switched input instead. */
    private fun launchApp(app: AppEntry): Boolean =
        when (val result = graph.appLauncher.open(app)) {
            is LaunchResult.SwitchInput -> {
                openInput(result.target)
                false
            }

            LaunchResult.CantOpen -> {
                cantOpen(app.label)
                false
            }

            LaunchResult.Opened -> {
                true
            }
        }

    /** Opens an item of the app shelf of [app]'s dock tile; true when an app started. */
    private fun openShelfItem(
        app: AppEntry,
        item: ShelfItem,
    ): Boolean {
        val started = startShelfItem(item)
        if (started) graph.appLauncher.openedTile(app) else cantOpen(app.label)
        return started
    }

    /**
     * handle_view_inputs: switch InputsRequestActivity, the VIEW_INPUTS handler, on or off. It is disabled in the
     * manifest, so a TV with its own input picker never sees it; only the sets that need it turn it on. Written only
     * when the state differs, so an ordinary start does not change the package.
     */
    private fun applyViewInputsHandler(on: Boolean) {
        lifecycleScope.launch(Dispatchers.IO) {
            val handler = ComponentName(this@MainActivity, InputsRequestActivity::class.java)
            viewInputsHandlerChange(on, packageManager.getComponentEnabledSetting(handler))?.let {
                packageManager.setComponentEnabledSetting(handler, it, PackageManager.DONT_KILL_APP)
            }
        }
    }

    private fun openInput(target: InputTarget) {
        lifecycleScope.launch { if (!graph.inputLauncher.open(target)) toast(R.string.not_available) }
    }

    /** The Live TV app of boot_to_live_tv, or the app picked for Open on start. */
    private fun openIntent(intent: Intent) {
        val started = startActivitySafely(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        if (started) graph.appLauncher.opened(intent) else toast(R.string.not_available)
    }

    private fun toast(
        message: Int,
        length: Int = Toast.LENGTH_SHORT,
    ) {
        Toast.makeText(this, message, length).show()
    }

    /** Opens a library card's app; false when it could not. */
    private fun launchLibraryApp(app: AppEntry): Boolean = graph.appLauncher.openFromLibrary(app).also { if (!it) cantOpen(app.label) }

    private fun librarySaveFailed() {
        toast(FeatureR.string.library_save_failed, Toast.LENGTH_LONG)
    }

    private fun openSettings() {
        if (!graph.systemSettings.openSettings()) cantOpen(getString(FeatureR.string.settings))
    }

    private fun openSettingsFromKey() {
        if (!graph.systemSettings.openSettings(config.value.settingsKeyClearTask)) cantOpen(getString(FeatureR.string.settings))
    }

    private fun openLauncherSettings() {
        settingsOpen = true
        homeKeyOverSettings = false
        settingsPage.launch(Unit)
    }

    private fun openNetwork() {
        if (!graph.systemSettings.openNetwork()) cantOpen(getString(FeatureR.string.wifi))
    }

    private fun openWifiSettings() {
        if (!graph.systemSettings.openWifiSettings()) cantOpen(getString(FeatureR.string.wifi))
    }

    private fun openAppInfo(packageName: String) {
        if (!graph.systemSettings.openAppInfo(packageName)) cantOpen(getString(FeatureR.string.app_info))
    }

    private fun openNativeSettings() {
        if (!graph.systemSettings.openNativeSettings()) cantOpen(getString(FeatureR.string.native_settings))
    }

    private fun orderNotSaved() {
        toast(R.string.order_not_saved)
    }

    private fun cantOpen(what: String) {
        Toast.makeText(this, getString(R.string.cant_open, what), Toast.LENGTH_SHORT).show()
    }
}
