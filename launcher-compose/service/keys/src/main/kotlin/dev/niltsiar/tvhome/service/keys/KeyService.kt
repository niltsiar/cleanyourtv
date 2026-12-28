package dev.niltsiar.tvhome.service.keys

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import dev.niltsiar.tvhome.core.config.ConfigRepositoryOwner
import dev.niltsiar.tvhome.core.config.TvConfig
import dev.niltsiar.tvhome.core.model.AppOpened
import dev.niltsiar.tvhome.core.model.HouseSeedOwner
import dev.niltsiar.tvhome.core.model.LauncherIntents
import dev.niltsiar.tvhome.core.model.startActivitySafely
import dev.niltsiar.tvhome.data.inputs.openSourcePanel
import dev.niltsiar.tvhome.data.system.SystemSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "TvHome.Keys"
private const val BOOT_PREFS = "boot"
private const val PROBE_BOOT_KEY = "probe_boot"

/** The page of TV Settings that holds Restart on SHIELD (Android TV 11). */
private val TvSettingsAbout = ComponentName("com.android.tv.settings", "com.android.tv.settings.about.AboutActivity")

/**
 * The remote's buttons that only the stock launcher answered, from any app. One accessibility service does it all:
 * app_keys (keycodes, scancodes, "hold:" and "front:" entries), the Settings key, the Input button (input_key_keycodes,
 * and with capture_input_keys KEYCODE_TV and KEYCODE_TV_INPUT), KEYCODE_ALL_APPS and, with home_long_press_home, the
 * Home key itself, which opens Home. Every other key passes through untouched. Also the redirects that bring Home back:
 * stock_home_redirect, power_on_home and power_on_home_always. With restore_key_services, [ServiceRepair] puts the service
 * back on the enabled list after a force stop. With the opt-in broadcast of [GuardConfig], the service leaves the list while
 * the screen is off and [GuardKeep] lists it again at screen-on. With restart_press, [RestartPress] presses Restart in the
 * system power dialog for Home; power_menu_via_settings opens the About page in place of that dialog. With sleep_timer,
 * [SleepCountdown] puts the TV in standby when the timer Home or a key set ends. With quick_panel and the key filter on,
 * [QuickPanelControl] takes the Home key and opens its panel on a held press.
 *
 * The config and the Open on start pick come from the app's [ConfigRepositoryOwner] and are followed: the maps are read in
 * again when a value the service uses changes (see [KeyServiceConfig]). An app a key opens is noted through the app's
 * [AppOpened].
 *
 * Enable over adb with scripts/switch-home.sh, or in the TV's accessibility settings.
 */
public class KeyService : AccessibilityService() {
    private val timer = HandlerTimer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var following: Job? = null
    private var config = TvConfig().forKeyService(null)
    private var keys = AppKeys(emptyList())
    private var settings: SystemSettings? = null
    private var launcher: TargetLauncher? = null
    private var volume: VolumeRepeat? = null
    private var powerOn: PowerOnHome? = null
    private var homeOpener: HomeOpener? = null
    private var stockHome: Set<String> = emptySet()
    private var ownHome: ComponentName? = null
    private var frontPackage = ""
    private var unlockReceiver: BroadcastReceiver? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var gamepads: GamepadPassthrough? = null
    private var restartPress: RestartPress? = null
    private var sleepTimer: SleepCountdown? = null
    private var sleepScreenOff: BroadcastReceiver? = null

    /** quick_panel, while the key filter is on. */
    internal var quickPanel: QuickPanelControl? = null
        private set
    private var recorded = false

    /** True after the first [start] of a bind: only that one arms the boot window, so a pick changed in Settings cannot send Home again. */
    private var armedAtBind = false
    private var standbyExit: BroadcastReceiver? = null

    /** disableSelf is how the service leaves for standby, not the user turning it off. */
    private var steppingOut = false
    private val stockHomeRedirect = StockHomeRedirect(timer, SystemClock::elapsedRealtime, { homeInFront }) { openHome() }
    private val homeAfterKey = Runnable { stockHomeRedirect.redirect() }

    override fun onServiceConnected() {
        super.onServiceConnected()
        connected()
    }

    internal fun connected() {
        PowerMenu.bind(this)
        // The service is directBootAware: Android 11 skips a service that is not while the user is still locked at boot,
        // writes accessibility_enabled=0 and, on TCL G03 firmware, never binds it after the unlock. The theme and the stored
        // choices live in credential-protected storage. The repository would serve the theme alone until the unlock, so the
        // service waits for the unlock itself and its first start() already carries the choices.
        val users = getSystemService(UserManager::class.java)
        if (users.isUserUnlocked) {
            connect()
            return
        }
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) {
                    stopWaitingForUnlock()
                    connect()
                }
            }
        unlockReceiver = receiver
        registerReceiver(receiver, IntentFilter(Intent.ACTION_USER_UNLOCKED))
        // The unlock may have happened between the check and the registration.
        if (users.isUserUnlocked) {
            stopWaitingForUnlock()
            connect()
        }
    }

    private fun connect() {
        following?.cancel()
        armedAtBind = false
        val owner = application as ConfigRepositoryOwner
        // The first access builds the repository, which reads the store: off the main thread.
        following =
            scope.launch {
                val repository = withContext(Dispatchers.IO) { owner.configRepository }
                collectChanges(repository.config, repository.openOnStartApp)
            }
    }

    /** Starts the service on each value of [configs] and [picks] (the Open on start app) that differs in what it reads. */
    internal fun follow(
        configs: Flow<TvConfig>,
        picks: Flow<String?> = flowOf(null),
    ): Job = scope.launch { collectChanges(configs, picks) }

    private suspend fun collectChanges(
        configs: Flow<TvConfig>,
        picks: Flow<String?>,
    ) {
        combine(configs, picks) { config, pick -> config.forKeyService(pick) }.distinctUntilChanged().collect { start(it) }
    }

    private fun stopWaitingForUnlock() {
        unlockReceiver?.let(::unregisterReceiver)
        unlockReceiver = null
    }

    internal fun start(config: TvConfig) = start(config.forKeyService(null))

    /** Reads [config] in: the maps, the redirects and the window events they need. */
    private fun start(config: KeyServiceConfig) {
        val previousPowerOn = powerOn
        val homePress = quickPanel?.homePress ?: HomePress.None
        val atBind = !armedAtBind
        armedAtBind = true
        tearDown()
        this.config = config
        // The record is in credential-protected storage, so it is written here, after the unlock, not at bind.
        recorded = config.restoreKeyServices
        if (recorded) ServiceRepair.connected(this, javaClass)
        keys = AppKeys(config.appKeys)
        val settings = SystemSettings(this).also { settings = it }
        launcher =
            TargetLauncher(this, settings, ::performGlobalAction, config.liveTvPackage, application as AppOpened, ::sleepTimerWord)
        if (config.consumeVolumeKeys) {
            val audio = getSystemService(AudioManager::class.java)
            volume = VolumeRepeat(timer) { audio?.adjustVolume(it, AudioManager.FLAG_SHOW_UI) }
        }
        stockHome = stockHomeActivities(this, config.stockHomeRedirect)
        homeOpener = HomeOpener(this, config.stockHomeRedirect, stockHome)
        ownHome = homeComponent()
        val plan = config.powerOn
        if (plan.enabled) armPowerOnHome(plan, previousPowerOn, atBind)
        // The service XML subscribes to no events, so the redirects ask for window changes only when one is on.
        val windowEvents = stockHome.isNotEmpty() || plan.liveTv.isNotEmpty() || keys.watchesFront
        serviceInfo?.let {
            if (adjustServiceInfo(it, config.keyFilter, windowEvents)) serviceInfo = it
        }
        if (stockHome.isNotEmpty() || plan.liveTv.isNotEmpty()) probeAtBoot()
        if (config.keyFilter && (config.gamepadPassthrough || config.volumePausesFilter)) {
            gamepads =
                GamepadPassthrough(this, config.gamepadPassthrough, config.volumePausesFilter, timer) {
                    SharedPresses.release(this)
                    quickPanel?.release()
                    // consume_volume_keys: the held key's UP will not come either.
                    volume?.stop()
                }.also { it.start() }
        }
        applyStandbyOptIn()
        applySleepTimer(config.sleepTimer && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
        if (config.quickPanel && config.keyFilter) {
            quickPanel =
                QuickPanelControl(
                    this,
                    timer,
                    config.panelLook,
                    (application as HouseSeedOwner).houseSeed,
                    sleepTimer != null,
                    config.restartAsks,
                    homePress,
                    ::openHome,
                    ::runPanelRow,
                )
        }
    }

    private fun runPanelRow(row: PanelRow) {
        when (row) {
            PanelRow.SleepTimer -> stepSleepTimer()
            PanelRow.Inputs -> openInputSwitcher()
            PanelRow.Screensaver -> launcher?.launch(ActionWord.Screensaver.word)
            PanelRow.Mute -> launcher?.launch(ActionWord.Mute.word)
            PanelRow.Restart -> openPowerMenu()
            PanelRow.ConfirmRestart -> pressRestart()
            PanelRow.LauncherSettings -> homeIntent(LauncherIntents.launcherSettings(packageName))?.let { startActivitySafely(it) }
            PanelRow.CancelRestart -> Unit
        }
    }

    /**
     * Not part of [tearDown]: a change of another value the service reads keeps a running timer. Turning the key off cancels
     * it, and so does the screen going off, so a timer never fires after a later wake.
     */
    private fun applySleepTimer(on: Boolean) {
        if (on == (sleepTimer != null)) return
        if (!on) {
            sleepTimer?.cancel()
            sleepTimer = null
            sleepScreenOff?.let(::unregisterReceiver)
            sleepScreenOff = null
            return
        }
        val boot = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)
        val prefs = getSharedPreferences(BOOT_PREFS, MODE_PRIVATE)
        val countdown =
            SleepCountdown(timer, SystemClock::elapsedRealtime, boot, prefs, SleepTimer.state, sleepCard()) {
                performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            }
        sleepTimer = countdown
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) = countdown.cancel()
            }
        sleepScreenOff = receiver
        registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        countdown.restore()
    }

    /**
     * The card reads the look from the running config and the seed from the app when it shows: a timer outlives a restart
     * of the service, and the seed changes with the wallpaper and the time of day.
     */
    private fun sleepCard() = OverlaySleepCard(this, { config.panelLook.look }, { (application as HouseSeedOwner).houseSeedNow() })

    /** sleep_timer: the next step, or null while the key is off or Android is older than 9. */
    internal fun stepSleepTimer(): Int? = sleepTimer?.step()

    /** The app_keys word sleep_timer: steps the timer and says the new value. */
    internal fun sleepTimerWord() {
        val step = stepSleepTimer() ?: return
        val notice = if (step == 0) getString(R.string.sleep_notice_off) else getString(R.string.sleep_notice_minutes, step)
        Toast.makeText(this, notice, Toast.LENGTH_SHORT).show()
    }

    /** Arms or disarms the standby exit from the opt-in; [GuardKeep] calls it so a bound service sees an opt-in that arrives later. */
    internal fun applyStandbyOptIn() {
        if (!leavesInStandby(GuardKeep.offInStandby(this), GuardKeep.permitted(this))) {
            disarmStandbyExit()
            return
        }
        if (standbyExit != null) return
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) = leaveForStandby()
            }
        standbyExit = receiver
        registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        if (!getSystemService(PowerManager::class.java).isInteractive) leaveForStandby()
    }

    private fun disarmStandbyExit() {
        standbyExit?.let(::unregisterReceiver)
        standbyExit = null
    }

    private fun leaveForStandby() {
        steppingOut = true
        GuardKeep.stepOut(this)
    }

    private fun armPowerOnHome(
        plan: PowerOnPlan,
        previous: PowerOnHome?,
        atBind: Boolean,
    ) {
        val power = PowerOnHome(plan, SystemClock::elapsedRealtime, timer, previous) { openHome(powerOn = true) }.also { powerOn = it }
        // ACTION_SCREEN_OFF can still be on its way, and the receiver below will not get it.
        if (!getSystemService(PowerManager::class.java).isInteractive) power.onScreenOff()
        if (atBind) power.armAtBind()
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    context: Context,
                    intent: Intent,
                ) = if (intent.action == Intent.ACTION_SCREEN_ON) power.onScreenOn() else power.onScreenOff()
            }
        screenReceiver = receiver
        registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) })
    }

    /**
     * stock_home_redirect at boot: the stock home is often on screen before Android binds this service, so no window event
     * for it arrives (#1116). Once per boot, open [ProbeActivity]: when it closes, whatever was in front comes back and
     * sends a window event, and [handleWindow] covers it only if it is the stock home. An HDMI input or an app that the TV
     * resumed at boot is left alone.
     */
    private fun probeAtBoot() {
        val boot = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1)
        val prefs = getSharedPreferences(BOOT_PREFS, MODE_PRIVATE)
        if (!firstBindAfterBoot(boot, prefs.getInt(PROBE_BOOT_KEY, -1), SystemClock.elapsedRealtime())) return
        prefs.edit().putInt(PROBE_BOOT_KEY, boot).apply()
        startActivitySafely(
            Intent(this, ProbeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
        )
    }

    private fun tearDown() {
        SharedPresses.release(this)
        volume?.stop()
        volume = null
        powerOn?.stop()
        powerOn = null
        screenReceiver?.let(::unregisterReceiver)
        screenReceiver = null
        disarmStandbyExit()
        timer.cancel(homeAfterKey)
        stockHomeRedirect.cancel()
        gamepads?.stop()
        gamepads = null
        quickPanel?.close()
        quickPanel = null
    }

    public override fun onKeyEvent(event: KeyEvent): Boolean = handleKey(event)

    /**
     * The order matters: a key while the quick panel shows, a volume key, then a scancode entry (more specific than any
     * keycode), keycode entries, the Settings key, the Home keys (quick_panel first), the Input button. A keycode entry with a tap target wins over the Settings keycodes but not over a
     * button named in settings_key_scancodes; a "hold:" entry alone leaves the tap to Settings and still runs its hold. With
     * home_long_press_home, a "hold:" entry alone on Home runs on a held press and leaves the tap to Home.
     */
    internal fun handleKey(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            powerOn?.onKeyDown(event.keyCode)
            quickPanel?.newPress(event.keyCode)
            sleepTimer?.newPress(event.keyCode)
        }
        quickPanel?.handleKey(event)?.let { return it }
        if (sleepTimer?.handleKey(event) == true) return true
        if (volume?.handle(event) == true) return true
        val launch = launcher?.let { it::launch } ?: return false
        if (handleAppKey(event, keys.scanTap(event.scanCode, frontPackage), keys.holdScancodes[event.scanCode], this, launch)) return true
        val settingsKey = isSettingsKey(event)
        val tap = keys.keyTap(event.keyCode, frontPackage)
        val hold = keys.holdKeycodes[event.keyCode]
        if (config.homeLongPressHome && event.keyCode == KeyEvent.KEYCODE_HOME && tap == null && hold != null) {
            handleAppKey(event, null, hold, this, launch)
            if (released(event) && !heldPress(event)) openHome()
            return true
        }
        if ((!settingsKey || (tap != null && event.scanCode !in config.settingsKeyScancodes)) &&
            handleAppKey(event, tap, hold, this, launch)
        ) {
            return true
        }
        if (settingsKey) {
            handleAppKey(event, null, hold, this, launch)
            val held = hold != null && event.eventTime - event.downTime >= HOLD_MS
            if (released(event) && !held) openSettings()
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_HOME) quickPanel?.let { return it.homeKey(event) }
        // home_long_press_home: Android never sees the Home key, so a held press cannot turn into ALL_APPS.
        if (config.homeLongPressHome && event.keyCode == KeyEvent.KEYCODE_HOME) {
            if (released(event)) openHome()
            return true
        }
        if (event.keyCode == KeyEvent.KEYCODE_HOME && stockHome.isNotEmpty()) {
            redirectHomeKey(event)
            return false
        }
        if (event.keyCode == KeyEvent.KEYCODE_ALL_APPS) {
            if (released(event)) openHome()
            return true
        }
        if (isInputKey(event.keyCode)) {
            if (released(event)) openInputSwitcher()
            return true
        }
        return false
    }

    /** A key Home's window received. Home has the keys, so a stock_home_redirect worked: no second look. */
    internal fun keyOnHome(keyCode: Int) {
        powerOn?.onKeyDown(keyCode)
        stockHomeRedirect.cancel()
    }

    private fun released(event: KeyEvent) = event.action == KeyEvent.ACTION_UP && !event.isCanceled

    private fun isSettingsKey(event: KeyEvent): Boolean =
        event.keyCode == KeyEvent.KEYCODE_SETTINGS ||
            event.scanCode in config.settingsKeyScancodes ||
            event.keyCode in config.settingsKeyKeycodes

    private fun isInputKey(keyCode: Int): Boolean =
        keyCode in config.inputKeyKeycodes ||
            (config.captureInputKeys && (keyCode == KeyEvent.KEYCODE_TV || keyCode == KeyEvent.KEYCODE_TV_INPUT))

    private fun openSettings() {
        val opened = settings?.openSettings(config.settingsKeyClearTask) == true
        if (!opened) Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show()
    }

    /**
     * The TV's own source panel with source_panel_service, else the system's input switcher, which the TV's Live TV app or
     * Home answers; on its own it does nothing once the stock launcher is disabled. A panel that does not start (a theme
     * copied from another model, a firmware update) leaves it to the switcher.
     */
    private fun openInputSwitcher() {
        if (openSourcePanel(this, config.sourcePanelService, config.sourcePanelAction, config.sourcePanelExtra)) return
        try {
            startActivity(Intent(LauncherIntents.VIEW_INPUTS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "no input switcher: $e")
            launcher?.launch("inputs")
        } catch (e: SecurityException) {
            Log.w(TAG, "cannot open the input switcher: $e")
        }
    }

    /**
     * stock_home_redirect on the Home key: when the stock home is already on screen (it came up at boot, before Android
     * bound this service), Home brings it up again with no window change, so the window redirect never fires and the TV
     * stays on the stock home until another app opens (#1116). A short press opens this launcher shortly after the system
     * has handled the key; a long press (Google TV's quick settings) is left alone. Held time, not repeats: key repeats are
     * made after accessibility filtering, so none arrive here.
     */
    private fun redirectHomeKey(event: KeyEvent) {
        if (released(event) && isShortPress(event.downTime, event.eventTime, ViewConfiguration.getLongPressTimeout().toLong())) {
            timer.post(homeAfterKey, HOME_KEY_DELAY_MS)
        }
    }

    /** [powerOn] marks the Home that the TV coming on brings up, which focus_habit_app leaves on the first tile. */
    private fun openHome(powerOn: Boolean = false) {
        homeOpener?.open(powerOn)
    }

    /** The system power dialog. With power_menu_via_settings, the About page of TV Settings, and the dialog where there is none. */
    internal fun openPowerMenu() {
        if (!config.powerMenuViaSettings) {
            performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
            return
        }
        try {
            startActivity(Intent().setComponent(TvSettingsAbout).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "no About page: $e")
            performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
        } catch (e: SecurityException) {
            Log.w(TAG, "cannot open the About page: $e")
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show()
        }
    }

    /** restart_press, from Home's confirm: the only place the service reads window content. */
    internal fun pressRestart() {
        restartPress?.cancel()
        restartPress =
            RestartPress(timer, ::performGlobalAction, { rootInActiveWindow }, packageName) {
                Toast.makeText(this, R.string.restart_not_possible, Toast.LENGTH_LONG).show()
            }.also { it.start() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        handleWindow(event.eventType, event.packageName, event.className)
    }

    internal fun handleWindow(
        type: Int,
        pkg: CharSequence?,
        cls: CharSequence?,
    ) {
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        // app_keys "front:" entries: only activities count, so a toast or the volume bar doesn't change the app in front.
        val window = if (pkg != null && cls != null) ComponentName(pkg.toString(), cls.toString()) else null
        if (keys.watchesFront && window != null && isActivity(window)) frontPackage = window.packageName
        // power_on_home: the firmware opened Live TV by itself at power-on, before anyone pressed a key.
        if (powerOn?.redirects(pkg) == true) {
            openHome(powerOn = true)
            return
        }
        // stock_home_redirect: the firmware turned the stock launcher back on and its home screen came up. Any app can send this
        // event with any class name; Android sets only its package name to the sender's.
        if (stockHome.isEmpty() || window == null) return
        val stockPackage = window.packageName == config.stockHomeRedirect
        when {
            stockPackage && (window.className in stockHome || isStockHomeAlias(window)) -> stockHomeRedirect.stockHomeCameUp()

            window.packageName == ASSISTANT_PACKAGE -> stockHomeRedirect.deepLinkCameUp()

            // A view or dialog of the stock launcher leaves its home screen in front.
            stockPackage && !isActivity(window) -> Unit

            stockPackage && opensStockHome(window) -> stockHomeRedirect.deepLinkCameUp()

            stockPackage -> stockHomeRedirect.otherWindowCameUp(activity = false)

            window != ownHome -> stockHomeRedirect.otherWindowCameUp(isActivity(window))
        }
    }

    /**
     * The stock home under a class its package does not declare: Hisense JuUI 9 reports
     * com.ju.homepage.launcher.LauncherActivity for the declared com.ju.main.launcher.LauncherActivity.
     */
    private fun isStockHomeAlias(window: ComponentName): Boolean {
        val name = window.className.substringAfterLast('.')
        return stockHome.any { it.substringAfterLast('.') == name } && !isActivity(window)
    }

    private fun isActivity(component: ComponentName): Boolean =
        try {
            packageManager.getActivityInfo(component, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }

    /** Unbound by Android: no UP will reach the service to cancel a hold it saw go down. */
    override fun onUnbind(intent: Intent): Boolean {
        SharedPresses.release(this)
        quickPanel?.close()
        if (recorded && !steppingOut) ServiceRepair.disconnected(this, javaClass)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        PowerMenu.unbind(this)
        restartPress?.cancel()
        // A service that the screen going off took away (GuardKeep) must not carry the timer to the next wake.
        val interactive = getSystemService(PowerManager::class.java).isInteractive
        sleepTimer?.let { if (interactive) it.stop() else it.cancel() }
        sleepTimer = null
        sleepScreenOff?.let(::unregisterReceiver)
        sleepScreenOff = null
        scope.cancel()
        stopWaitingForUnlock()
        tearDown()
        super.onDestroy()
    }

    override fun onInterrupt() {}
}

/**
 * key_filter false drops the filter flag, so the service stays enabled for nothing but stops filtering (some TCL Android
 * 12 firmware loses key repeat once any service filters). True sets the flag again: a restart can come while a gamepad or
 * a volume change has it dropped, or after key_filter false. [windowEvents] subscribes to window changes. True when
 * [info] changed.
 */
internal fun adjustServiceInfo(
    info: AccessibilityServiceInfo,
    keyFilter: Boolean,
    windowEvents: Boolean,
): Boolean {
    val filter = AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
    val flags = if (keyFilter) info.flags or filter else info.flags and filter.inv()
    val events = if (windowEvents) info.eventTypes or AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED else info.eventTypes
    if (flags == info.flags && events == info.eventTypes) return false
    info.flags = flags
    info.eventTypes = events
    return true
}
