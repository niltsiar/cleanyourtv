package dev.niltsiar.tvhome.service.keys

import android.content.ComponentName

/** stock_home_redirect: how long after a redirect the service looks again, and how many times at most. */
internal const val REDIRECT_RECHECK_MS: Long = 1200L
internal const val REDIRECT_RECHECKS: Int = 2

/** How long a stock home window waits before Home covers it: the Assistant can bring it up just before the app it opens. */
internal const val STOCK_HOME_DELAY_MS: Long = 150L

/** The Google TV Assistant (voice search), which hands its results to the stock launcher's home activity. */
internal const val ASSISTANT_PACKAGE: String = "com.google.android.katniss"

private const val LAUNCHERX_PACKAGE = "com.google.android.apps.tv.launcherx"

/**
 * Whether [activity] of the stock launcher opens its home on purpose. Any activity of a stock launcher does, except in
 * launcherx: there only the deep link aliases and their gateway do, as its boot mode DispatchActivity starts at every wake.
 */
internal fun opensStockHome(activity: ComponentName): Boolean =
    activity.packageName != LAUNCHERX_PACKAGE ||
        activity.className.endsWith("DeepLink") ||
        activity.className.startsWith("com.google.apps.tiktok.nav.gateway.")

/** How long after the Assistant or a stock launcher deep link its home window still counts as opened on purpose. */
internal const val DEEP_LINK_WINDOW_MS: Long = 5_000L

/** After the first stock home window opened on purpose, how long its repeats still count as the same opening. */
internal const val DEEP_LINK_BURST_MS: Long = 1_500L

/** Home between onResume and onPause. */
@Volatile
internal var homeInFront: Boolean = false

/** Home calls this from onResume (true) and onPause (false). */
public fun homeResumed(resumed: Boolean) {
    homeInFront = resumed
}

/**
 * stock_home_redirect: opens Home over the stock home, then looks again [REDIRECT_RECHECKS] times, [REDIRECT_RECHECK_MS]
 * apart. Google TV's launcherx restarts its own home a few ms after the Home key when it has been in the background a while
 * ("Background timeout reached, starting home intent"); that start can land after the redirect and before Home's window is
 * active, and then no window event comes for it (Sony XR-55X90K). A look opens Home only while Home is not in front and no
 * other window came up since the redirect; a key that reaches Home ends the looks.
 *
 * A stock home window is covered after [STOCK_HOME_DELAY_MS], unless it was opened on purpose: Google TV shows voice search
 * results in launcherx's home activity, reached through the Assistant or launcherx's own deep link activity, so a stock home
 * window within [DEEP_LINK_WINDOW_MS] of one of those stays, and so do its repeats while the page settles.
 */
internal class StockHomeRedirect(
    private val timer: Timer,
    private val now: () -> Long,
    private val homeInFront: () -> Boolean,
    private val openHome: () -> Unit,
) {
    private var rechecksLeft = 0
    private var otherWindow = false
    private var deepLinkUntil = 0L
    private val recheck =
        Runnable {
            if (homeInFront() || otherWindow || rechecksLeft <= 0) return@Runnable
            rechecksLeft--
            openHome()
            schedule()
        }
    private val stockHomeBack = Runnable { redirect() }

    fun redirect() {
        otherWindow = false
        rechecksLeft = REDIRECT_RECHECKS
        openHome()
        schedule()
    }

    /** The stock home's window came up. */
    fun stockHomeCameUp() {
        val at = now()
        timer.cancel(stockHomeBack)
        if (at < deepLinkUntil) {
            // launcherx reports its home two or three times as the results page settles; a later one is Home pressed there.
            deepLinkUntil = minOf(deepLinkUntil, at + DEEP_LINK_BURST_MS)
            otherWindow = true
        } else {
            timer.post(stockHomeBack, STOCK_HOME_DELAY_MS)
        }
    }

    /** The Assistant or a deep link of the stock launcher came up: a stock home window soon after is opened on purpose. */
    fun deepLinkCameUp() {
        deepLinkUntil = now() + DEEP_LINK_WINDOW_MS
        timer.cancel(stockHomeBack)
        otherWindow = true
    }

    /**
     * An app, a panel or the quick panel came up: the person moved on. Only an [activity] cancels a pending redirect: TV
     * Settings sends a window event for its closing pane about 100 ms after the stock home is up.
     */
    fun otherWindowCameUp(activity: Boolean) {
        otherWindow = true
        if (activity) timer.cancel(stockHomeBack)
    }

    fun cancel() {
        timer.cancel(recheck)
        timer.cancel(stockHomeBack)
    }

    private fun schedule() {
        timer.cancel(recheck)
        timer.post(recheck, REDIRECT_RECHECK_MS)
    }
}
