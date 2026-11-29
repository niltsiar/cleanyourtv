package dev.niltsiar.tvhome.service.keys

/** stock_home_redirect: how long after a redirect the service looks again, and how many times at most. */
internal const val REDIRECT_RECHECK_MS: Long = 1200L
internal const val REDIRECT_RECHECKS: Int = 2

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
 */
internal class StockHomeRedirect(
    private val timer: Timer,
    private val homeInFront: () -> Boolean,
    private val openHome: () -> Unit,
) {
    private var rechecksLeft = 0
    private var otherWindow = false
    private val recheck =
        Runnable {
            if (homeInFront() || otherWindow || rechecksLeft <= 0) return@Runnable
            rechecksLeft--
            openHome()
            schedule()
        }

    fun redirect() {
        otherWindow = false
        rechecksLeft = REDIRECT_RECHECKS
        openHome()
        schedule()
    }

    /** An app, a panel or the quick panel came up: the person moved on. */
    fun otherWindowCameUp() {
        otherWindow = true
    }

    fun cancel() {
        timer.cancel(recheck)
    }

    private fun schedule() {
        timer.cancel(recheck)
        timer.post(recheck, REDIRECT_RECHECK_MS)
    }
}
