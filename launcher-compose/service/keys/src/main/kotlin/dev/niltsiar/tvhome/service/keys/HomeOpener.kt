package dev.niltsiar.tvhome.service.keys

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import dev.niltsiar.tvhome.core.model.LauncherIntents
import dev.niltsiar.tvhome.core.model.startActivitySafely

/** This app's Home activity, found the way Android finds it, so the service needs no class from the app module. */
internal fun Context.homeComponent(): ComponentName? =
    packageManager
        .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(packageName), 0)
        .firstOrNull()
        ?.activityInfo
        ?.let { ComponentName(it.packageName, it.name) }

/** An intent for Home itself with [action], addressed to its activity. Null when the app has no Home activity. */
internal fun Context.homeIntent(action: String): Intent? =
    homeComponent()?.let { Intent(action).setComponent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

/**
 * Brings this launcher to the front. With [stockPackage] (stock_home_redirect) still the resolved Home on Android 10 or
 * later, a Home intent would put this launcher in the home task and make it the home process, and the stock launcher, no
 * longer exempt from the limits on background activity starts, could not open apps for the remote's YouTube and Netflix
 * buttons (#1274). Home then starts like an app: CATEGORY_HOME without ACTION_MAIN is not a Home intent, but still sends
 * Home back to the first tile. With this launcher or Android's chooser as Home, the Home intent stays.
 */
internal class HomeOpener(
    private val context: Context,
    private val stockPackage: String?,
    private val stockActivities: Set<String>,
) {
    fun open(powerOn: Boolean) {
        val component = if (stockHomeStays()) context.homeComponent() else null
        val intent = if (component != null) Intent().setComponent(component) else Intent(Intent.ACTION_MAIN).setPackage(context.packageName)
        context.startActivitySafely(
            intent
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                .apply { if (powerOn) putExtra(LauncherIntents.EXTRA_POWER_ON, true) },
        )
    }

    private fun stockHomeStays(): Boolean {
        if (stockActivities.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val home =
            context.packageManager.resolveActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY,
            )
        return home != null && home.activityInfo.packageName == stockPackage
    }
}

/** Categories a vendor home may declare instead of CATEGORY_HOME: Coocaa OS declares only the last two (#1351). */
private val stockHomeCategories =
    listOf(Intent.CATEGORY_HOME, "android.intent.category.HOME.CC", "android.intent.category.HOME.CC_MAIN")

/**
 * The stock launcher's HOME activities, disabled ones included, by class name. Empty for no [stockPackage]. Coocaa's boot
 * home declares no home category; the firmware names it in the persist.service.homepage pair, whose class need not start
 * with the package (com.coocaa.homepage.vast.HomePageActivity in com.tianci.movieplatform), so the package property decides.
 */
@Suppress("DEPRECATION")
internal fun stockHomeActivities(
    context: Context,
    stockPackage: String?,
): Set<String> {
    if (stockPackage == null) return emptySet()
    val declared =
        stockHomeCategories.flatMap { category ->
            val home = Intent(Intent.ACTION_MAIN).addCategory(category).setPackage(stockPackage)
            context.packageManager.queryIntentActivities(home, PackageManager.MATCH_DISABLED_COMPONENTS).map { it.activityInfo.name }
        }
    val bootHome =
        systemProperty("persist.service.homepage.cls").takeIf {
            it.isNotEmpty() &&
                systemProperty("persist.service.homepage.pkg") == stockPackage
        }
    return (declared + listOfNotNull(bootHome)).toSet()
}

/** android.os.SystemProperties is hidden but readable; empty when this firmware refuses it. */
private fun systemProperty(key: String): String =
    try {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, key) as? String ?: ""
    } catch (_: ReflectiveOperationException) {
        ""
    } catch (_: RuntimeException) {
        ""
    }
