package dev.niltsiar.tvhome.data.apps

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.util.DisplayMetrics
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val DESIGN_WIDTH_DP = 180f
private const val MIN_WIDTH_DP = 80f
private const val FOCUS_SCALE = 1.10f
private const val FOCUS_ROOM_DP = 12f
private const val ICON_FILL = 0.7f

/**
 * The width a tile needs for a grid of [columns] across [innerWidthPx]: the cell, less room for the focus zoom, up to
 * the design size and not under the smallest size. Banners are decoded at this size.
 */
internal fun tileWidthPx(
    innerWidthPx: Int,
    columns: Int,
    density: Float,
): Int {
    val design = (DESIGN_WIDTH_DP * density).roundToInt()
    if (innerWidthPx <= 0 || columns <= 0) return design
    val fit = ((innerWidthPx / columns - FOCUS_ROOM_DP * density) / FOCUS_SCALE).toInt()
    return max((MIN_WIDTH_DP * density).roundToInt(), min(design, fit))
}

/**
 * Some apps declare a small square image as their banner. Cropped over a 16:9 tile it is a blur, so it counts as
 * no banner. A drawable with no size (a colour, a shape) still fills the tile.
 */
internal fun isBannerShaped(
    width: Int,
    height: Int,
): Boolean = width <= 0 || height <= 0 || width >= height * 1.4f

/**
 * What one tile shows: its [image] (null when the app has no art) and the [accent] colour picked from the art, as ARGB.
 * [fromIcon] is true when the image is the app's icon in the middle of the tile, not a banner. [light] is true for a banner
 * that [isLightArt] finds light. [edge] is the banner's [edgeColor], as ARGB; null for an icon, whose tile is the theme's.
 */
internal class TileArt(
    val image: ImageBitmap?,
    val accent: Int,
    val fromIcon: Boolean = false,
    val light: Boolean = false,
    val edge: Int? = null,
)

/** Draws the artwork of one tile: the app's banner, or its icon. */
internal class TileImages(
    private val context: Context,
    private val widthPx: Int,
    private val heightPx: Int,
) {
    fun load(
        activity: ActivityInfo,
        icon: () -> Drawable?,
    ): TileArt {
        val banner = banner(activity)
        if (banner != null) {
            val pixels = reduced(banner, VIVID_SIDE)
            return TileArt(
                banner.toBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888).asImageBitmap(),
                vividColor(reduced(banner, ACCENT_SIDE)),
                light = isLightArt(pixels),
                edge = edgeColor(pixels),
            )
        }
        val drawable = icon() ?: return TileArt(null, NO_ART_ACCENT)
        return TileArt(drawable.centeredOnTile().asImageBitmap(), vividColor(reduced(drawable, ACCENT_SIDE)), fromIcon = true)
    }

    /** The art the cinematic shelf softens: the tile's banner, else its icon. */
    fun artwork(
        activity: ActivityInfo,
        icon: () -> Drawable?,
    ): Drawable? = banner(activity) ?: icon()

    /** The art the shape-shift hero shows large: the tile's banner at the largest density the app ships, else its icon. */
    fun largestArtwork(
        activity: ActivityInfo,
        icon: () -> Drawable?,
    ): Drawable? = banner(activity, DisplayMetrics.DENSITY_XXXHIGH) ?: icon()

    private fun reduced(
        art: Drawable,
        side: Int,
    ): IntArray {
        val pixels = IntArray(side * side)
        art.toBitmap(side, side, Bitmap.Config.ARGB_8888).getPixels(pixels, 0, side, 0, 0, side, side)
        return pixels
    }

    /** The banner at [least] density or the screen's, whichever is higher; null when the app has none or it is not banner shaped. */
    private fun banner(
        activity: ActivityInfo,
        least: Int = DisplayMetrics.DENSITY_XHIGH,
    ): Drawable? {
        val pm = context.packageManager
        val id = activity.banner.takeIf { it != 0 } ?: activity.applicationInfo.banner
        var banner: Drawable? = null
        if (id != 0) {
            try {
                // At least xhdpi detail, rather than downsampling artwork before the focus zoom.
                val density = max(least, context.resources.displayMetrics.densityDpi)
                banner = pm.getResourcesForApplication(activity.applicationInfo).getDrawableForDensity(id, density, null)
            } catch (_: PackageManager.NameNotFoundException) {
            } catch (_: Resources.NotFoundException) {
            }
        }
        banner = banner ?: activity.loadBanner(pm)
        return banner?.takeIf { isBannerShaped(it.intrinsicWidth, it.intrinsicHeight) }
    }

    /** A square icon would stretch on a 16:9 tile, so draw it at tile height in the middle. */
    private fun Drawable.centeredOnTile(): Bitmap {
        val bitmap = createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val side = (heightPx * ICON_FILL).toInt()
        val left = (widthPx - side) / 2
        val top = (heightPx - side) / 2
        setBounds(left, top, left + side, top + side)
        draw(Canvas(bitmap))
        return bitmap
    }
}
