package dev.niltsiar.tvhome.service.keys

import android.view.KeyEvent
import dev.niltsiar.tvhome.core.config.TvConfig

/** How long after boot the first bind still counts as "at boot", and how long power_on_home stays armed from boot. */
internal const val BOOT_WINDOW_MS: Long = 3 * 60 * 1000L

/** How long power_on_home stays armed after the screen turns on without a reboot. */
internal const val SCREEN_ON_WINDOW_MS: Long = 60 * 1000L

/** power_on_home_always: after the firmware has brought its last source back (Philips: within 0.5 s). */
internal const val POWER_ON_ALWAYS_DELAY_MS: Long = 800L

/** Lets the system see the Home key first, so a long press still does what the firmware gives it. */
internal const val HOME_KEY_DELAY_MS: Long = 250L

internal fun isShortPress(
    downTime: Long,
    upTime: Long,
    longPressTimeoutMs: Long,
): Boolean = upTime - downTime < longPressTimeoutMs

internal fun firstBindAfterBoot(
    boot: Int,
    lastBoot: Int,
    uptimeMs: Long,
): Boolean = boot >= 0 && boot != lastBoot && uptimeMs < BOOT_WINDOW_MS

internal fun stillArmed(
    now: Long,
    armedUntil: Long,
): Boolean = now < armedUntil

internal fun powerOnRedirect(
    liveTv: String,
    pkg: CharSequence?,
    now: Long,
    armedUntil: Long,
): Boolean = liveTv.isNotEmpty() && pkg != null && liveTv.contentEquals(pkg) && now < armedUntil

/**
 * What the power-on keys ask for. [liveTv] is the Live TV package to send back to Home (power_on_home), empty when off.
 * Both are off with boot_to_live_tv. An Open on start pick opens its app on purpose: Live TV picked is not sent back
 * to Home, and any pick turns [always] off.
 */
internal data class PowerOnPlan(
    val liveTv: String,
    val always: Boolean,
) {
    val enabled: Boolean get() = liveTv.isNotEmpty() || always
}

/** [pick] is the Open on start app, null for none; it counts only with open_on_start_choice. */
internal fun powerOnPlan(
    config: TvConfig,
    pick: String?,
): PowerOnPlan {
    val openOnStart = if (config.openOnStartChoice) pick else null
    val liveTv = config.liveTvPackage.orEmpty()
    return PowerOnPlan(
        liveTv = if (config.powerOnHome && !config.bootToLiveTv && liveTv != openOnStart) liveTv else "",
        always = config.powerOnHomeAlways && !config.bootToLiveTv && openOnStart == null,
    )
}

/**
 * power_on_home and power_on_home_always. A Live TV window the firmware opens by itself at power-on goes back to Home until
 * the first key press; with [PowerOnPlan.always], Home also comes up [POWER_ON_ALWAYS_DELAY_MS] after boot or screen-on,
 * whatever is in front, unless a key was pressed since. ACTION_SCREEN_ON can arrive seconds after the screen is on, so a key
 * since the screen went off counts too. [previous] is the one a new config replaces: its wait and its keys carry on.
 * [uptime] is the time since boot in ms.
 */
internal class PowerOnHome(
    private val plan: PowerOnPlan,
    private val uptime: () -> Long,
    private val timer: Timer,
    previous: PowerOnHome? = null,
    private val openHome: () -> Unit,
) {
    /** Up to when the Live TV redirect and the delayed Home stay armed, on the [uptime] clock; 0 when disarmed. */
    private var armedUntil: Long = previous?.armedUntil ?: 0L

    /** When the delayed Home is due, on the [uptime] clock; 0 while none waits. */
    private var homeAt: Long = if (plan.always) previous?.homeAt ?: 0L else 0L
    private var keySinceScreenOff: Boolean = previous?.keySinceScreenOff ?: false
    private val homeAtPowerOn =
        Runnable {
            homeAt = 0L
            if (stillArmed(uptime(), armedUntil)) openHome()
        }

    init {
        if (homeAt != 0L) timer.post(homeAtPowerOn, (homeAt - uptime()).coerceAtLeast(0L))
    }

    /** The service connected: armed for the boot window when this bind is part of the boot. */
    fun armAtBind() {
        if (uptime() >= BOOT_WINDOW_MS) return
        armedUntil = BOOT_WINDOW_MS
        waitForHome()
    }

    fun onScreenOff() {
        keySinceScreenOff = false
    }

    fun onScreenOn() {
        if (keySinceScreenOff) return
        armedUntil = uptime() + SCREEN_ON_WINDOW_MS
        waitForHome()
    }

    private fun waitForHome() {
        if (!plan.always) return
        homeAt = uptime() + POWER_ON_ALWAYS_DELAY_MS
        timer.cancel(homeAtPowerOn)
        timer.post(homeAtPowerOn, POWER_ON_ALWAYS_DELAY_MS)
    }

    /** The first key after power-on hands the TV to the user (power and wake keys don't count). */
    fun onKeyDown(keyCode: Int) {
        if (keyCode == KeyEvent.KEYCODE_POWER || keyCode == KeyEvent.KEYCODE_WAKEUP) return
        armedUntil = 0L
        keySinceScreenOff = true
    }

    /** Whether a window of [pkg] that just came up is the Live TV app opened before anyone pressed a key. */
    fun redirects(pkg: CharSequence?): Boolean = powerOnRedirect(plan.liveTv, pkg, uptime(), armedUntil)

    fun stop() {
        timer.cancel(homeAtPowerOn)
    }
}

/**
 * power_on_home: a key pressed on Home hands the TV to the user too, as [PowerOnHome.onKeyDown] does for the keys the
 * [KeyService] sees. With key_filter false the service sees none, and without this an input picked from Home's Inputs menu
 * goes back to Home until the window runs out. Home passes the keys its window receives, not onUserInteraction, which also
 * runs when the firmware starts Live TV over Home at power-on.
 */
public fun keyPressedOnHome(event: KeyEvent) {
    if (event.action == KeyEvent.ACTION_DOWN) PowerMenu.bound()?.keyOnHome(event.keyCode)
}
