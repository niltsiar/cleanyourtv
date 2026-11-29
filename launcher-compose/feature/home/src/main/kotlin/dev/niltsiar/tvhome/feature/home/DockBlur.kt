package dev.niltsiar.tvhome.feature.home

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import dev.niltsiar.tvhome.core.config.HeaderScrim
import dev.niltsiar.tvhome.core.model.SkyPalette
import dev.niltsiar.tvhome.core.model.Wallpaper
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The dock's blur bakes the screen this many times smaller. */
internal const val DOCK_BAKE_SCALE = 8

/** The blur radius the baked band matches at full size, as a RenderEffect blur would draw it. */
private const val DOCK_BLUR_RADIUS_DP = 24f

/** RenderEffect's blur of radius r is a Gaussian of sigma r times this, plus [SIGMA_OFFSET]. */
private const val SIGMA_PER_RADIUS = 0.57735f
private const val SIGMA_OFFSET = 0.5f

/**
 * The first of the [rows] of the small screen that a band keeps: the row of the dock's [top] (a fraction of the screen),
 * less the blur's [reach] above it, so the blur at the dock's top edge takes in what lies above the dock.
 */
internal fun dockBandFirstRow(
    rows: Int,
    top: Float,
    reach: Int,
): Int = (floor(top * rows).toInt() - reach).coerceIn(0, rows - 1)

/**
 * The box radius whose [BLUR_PASSES] passes over the screen at 1/[DOCK_BAKE_SCALE] come closest to a [DOCK_BLUR_RADIUS_DP]
 * dp blur at full size on a screen of [density]: three passes of radius b have a variance of b (b + 1).
 */
internal fun dockBoxRadius(density: Float): Int {
    val sigma = (SIGMA_PER_RADIUS * DOCK_BLUR_RADIUS_DP * density + SIGMA_OFFSET) / DOCK_BAKE_SCALE
    val below = floor((sqrt(1f + 4f * sigma * sigma) - 1f) / 2f).toInt().coerceAtLeast(1)

    fun error(radius: Int) = abs(sqrt(radius * (radius + 1f)) - sigma)
    return if (error(below + 1) < error(below)) below + 1 else below
}

/** How far, in px, the blur under the dock takes in what lies above the dock's top: the baked band's rows above it. */
internal fun dockBlurReach(density: Float): Int = dockBoxRadius(density) * BLUR_PASSES * DOCK_BAKE_SCALE

/** One baked band: the blurred screen of the settled [source] (null: no app) from [top] down, drawn [width] by [height] screen px. */
internal class DockBand(
    val image: ImageBitmap,
    val top: Int,
    val width: Int,
    val height: Int,
    val source: CinematicTarget?,
)

/**
 * What the backdrop draws under the dock besides the focused app's art and glow: a change of any of it bakes every band
 * again. [picture] is the wallpaper's thumbnail, or its picture without one, and null with no picture on screen.
 */
internal data class DockBackdrop(
    val picture: ImageBitmap?,
    val sky: SkyPalette?,
    val strength: ScrimStrength,
    val scrim: ImageBitmap?,
    val calm: Boolean,
    val screen: IntSize,
)

/**
 * The [DockBackdrop] of [wallpaper] under [layout], with the header's [headerLightness], the cinematic [scrim], the calm glow
 * of [reordering] and the [screen] size.
 */
internal fun dockBackdropOf(
    wallpaper: Wallpaper,
    layout: WallpaperLayout,
    headerLightness: Float,
    scrim: ImageBitmap?,
    reordering: Boolean,
    screen: IntSize,
) = DockBackdrop(
    picture = wallpaper.picture?.let { wallpaper.thumbnail ?: it },
    sky = wallpaper.sky.takeIf { layout.skyIntensity > 0 },
    strength = if (layout.headerScrim == HeaderScrim.Auto) scrimFor(headerLightness) else ScrimStrength.Fixed,
    scrim = scrim,
    calm = reordering,
    screen = screen,
)

/**
 * The Expressive see-through dock's backdrop, blurred: small bands of the screen baked off the main thread, one with no app
 * and one per app [cinematic] settles on, which [draw] stretches under the dock and mixes in the draw phase as the cinematic
 * backdrop's own animatables move. Only the main thread changes the bands.
 */
@Stable
internal class DockBlur(
    private val cinematic: CinematicBackdrop?,
) {
    /** The dock panel's top-left in the root, set when it is placed. */
    var origin by mutableStateOf(Offset.Zero)

    private var none by mutableStateOf<DockBand?>(null)
    private val apps = mutableStateMapOf<String, DockBand>()

    /** The app keys of [apps], the least recently baked first. */
    private val order = ArrayDeque<String>()

    /** The last arriving app's band drawn, which stands in while the next app's band bakes. */
    private var held: DockBand? = null

    /** Whether the band of [target]'s settled state is baked. */
    fun holds(target: CinematicTarget): Boolean = apps[target.key]?.source == target

    /** Replaces every band with [none] and the band of the app focus is on, [current], baked for a new backdrop. */
    fun reset(
        none: DockBand,
        current: DockBand?,
    ) {
        apps.clear()
        order.clear()
        this.none = none
        held = current
        current?.let { put(it, keep = 1) }
    }

    /** Keeps [band], and the bands of the [keep] apps baked last. */
    fun put(
        band: DockBand,
        keep: Int,
    ) {
        val key = requireNotNull(band.source).key
        apps[key] = band
        order.remove(key)
        order.addLast(key)
        while (order.size > keep) apps.remove(order.removeFirst())
    }

    /**
     * Draws the bands under the dock: the no-app band, then the leaving app's and the arriving app's at the alpha the
     * cinematic backdrop shows them. Before the arriving app's band is baked, the band drawn before it stands in.
     */
    fun draw(scope: DrawScope) {
        val at = origin
        none?.let { scope.drawBand(it, at, 1f) }
        val backdrop = cinematic ?: return
        val shown = backdrop.bandShown
        if (shown <= 0f) return
        val mix = backdrop.bandMix
        val from = backdrop.bandFrom?.takeIf { mix < 1f }?.let(apps::get)
        val to = backdrop.bandTo?.let(apps::get)
        if (to == null) {
            (from ?: held)?.let { scope.drawBand(it, at, shown) }
            return
        }
        held = to
        if (from != null) {
            scope.drawBand(from, at, shown)
            scope.drawBand(to, at, shown * mix)
        } else {
            scope.drawBand(to, at, shown)
        }
    }

    private fun DrawScope.drawBand(
        band: DockBand,
        origin: Offset,
        shown: Float,
    ) = drawImage(
        band.image,
        IntOffset.Zero,
        IntSize(band.image.width, band.image.height),
        IntOffset(-origin.x.roundToInt(), band.top - origin.y.roundToInt()),
        IntSize(band.width, band.height),
        shown,
        filterQuality = FilterQuality.Low,
    )
}

/** The dock's blur when [on], following [cinematic]; null otherwise. */
@Composable
internal fun rememberDockBlur(
    on: Boolean,
    cinematic: CinematicBackdrop?,
): DockBlur? = if (on) remember(cinematic) { DockBlur(cinematic) } else null

/**
 * Bakes [blur]'s bands on [LocalBakeDispatcher]: again, all of them, on each new [DockBackdrop], and one more each time the
 * [cinematic] backdrop settles on an app whose band is not baked, keeping the bands of [keep] apps. A band holds the rows
 * from [dockTop] (a fraction of the screen, the highest the dock goes) less the blur's reach, down to the bottom.
 */
@Composable
internal fun DockBlurEffect(
    blur: DockBlur?,
    cinematic: CinematicBackdrop?,
    wallpaper: () -> Wallpaper,
    layout: WallpaperLayout,
    headerLightness: () -> Float,
    reordering: () -> Boolean,
    dockTop: Float,
    keep: () -> Int,
) {
    if (blur == null) return
    val screen by rememberUpdatedState(LocalWindowInfo.current.containerSize)
    val direction = LocalLayoutDirection.current
    val radius = dockBoxRadius(LocalDensity.current.density)
    val bakeDispatcher = LocalBakeDispatcher.current
    val currentWallpaper by rememberUpdatedState(wallpaper)
    val currentHeaderLightness by rememberUpdatedState(headerLightness)
    val currentReordering by rememberUpdatedState(reordering)
    val currentKeep by rememberUpdatedState(keep)
    LaunchedEffect(blur, cinematic, layout, dockTop, direction, radius, bakeDispatcher) {
        snapshotFlow {
            dockBackdropOf(currentWallpaper(), layout, currentHeaderLightness(), cinematic?.scrim, currentReordering(), screen)
        }.distinctUntilChanged().collectLatest { backdrop ->
            suspend fun bake(target: CinematicTarget?) =
                withContext(bakeDispatcher) { bakeDockBand(backdrop, layout, target, cinematic, dockTop, radius, direction) }
            val current = cinematic?.settled
            val none = bake(null)
            blur.reset(none, current?.let { bake(it) })
            if (cinematic == null) return@collectLatest
            snapshotFlow { cinematic.settled }.filterNotNull().collect { target ->
                if (!blur.holds(target)) blur.put(bake(target), currentKeep())
            }
        }
    }
}

/**
 * Bakes the band of the settled [target] (null: no app) over [backdrop]: the screen at 1/[DOCK_BAKE_SCALE] drawn as
 * [WallpaperBackdrop] and the [cinematic] backdrop draw it, box-blurred at [radius], from [dockTop] less the blur's reach
 * down. It allocates one small bitmap, two pixel buffers and the band; call it off the main thread.
 */
private fun bakeDockBand(
    backdrop: DockBackdrop,
    layout: WallpaperLayout,
    target: CinematicTarget?,
    cinematic: CinematicBackdrop?,
    dockTop: Float,
    radius: Int,
    direction: LayoutDirection,
): DockBand {
    val screen = backdrop.screen
    val width = max(1, screen.width / DOCK_BAKE_SCALE)
    val height = max(1, screen.height / DOCK_BAKE_SCALE)
    val image = ImageBitmap(width, height)
    CanvasDrawScope().draw(Density(1f), direction, Canvas(image), Size(width.toFloat(), height.toFloat())) {
        drawRect(layout.background)
        backdrop.picture?.let { drawCover(it, 1f) }
        backdrop.sky?.let { drawSky(it, layout.skyIntensity / 100f) }
        if (backdrop.picture != null) drawHomeScrim(backdrop.strength)
        cinematic?.drawSettled(this, target, backdrop.scrim, backdrop.calm)
    }
    val pixels = IntArray(width * height)
    image.readPixels(pixels)
    blur(pixels, width, height, radius, rounded = true)
    val first = dockBandFirstRow(height, dockTop, radius * BLUR_PASSES)
    val band = Bitmap.createBitmap(pixels, first * width, width, width, height - first, Bitmap.Config.ARGB_8888)
    band.prepareToDraw()
    val top = first * screen.height / height
    return DockBand(band.asImageBitmap(), top, screen.width, screen.height - top, target)
}
