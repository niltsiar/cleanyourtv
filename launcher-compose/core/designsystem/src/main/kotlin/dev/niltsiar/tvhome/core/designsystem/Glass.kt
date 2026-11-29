package dev.niltsiar.tvhome.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.niltsiar.tvhome.core.config.Look
import kotlin.math.roundToInt

/** What the chrome surfaces draw from: the [frost] behind them, stretched over the whole screen; with none they draw their tint alone. */
@Stable
public class GlassState internal constructor() {
    /** A small, blurred picture of what is behind the screen's surfaces. */
    public var frost: ImageBitmap? by mutableStateOf(null)

    /** The [frost] with its saturation held down, for the dock's glass in [Look.Glass]; null when the dock does not use it. */
    public var dockFrost: ImageBitmap? by mutableStateOf(null)

    /** The mean CIE L* (0 to 100) of the [frost] under the dock: how bright the wallpaper is where the dock sits. */
    public var dockLightness: Float by mutableStateOf(0f)

    /** The 90th-percentile CIE L* of the wallpaper, before Home's scrim, where the header's text can sit. */
    public var headerLightness: Float by mutableStateOf(0f)

    /** The same under the top-bar buttons. */
    public var topBarLightness: Float by mutableStateOf(0f)

    /** The mean relative luminance (0 to 1) of the wallpaper, before Home's scrim, in the box of the hero block's title and subtitle. */
    public var heroLuminance: Float by mutableStateOf(0f)
}

@Composable
public fun rememberGlassState(): GlassState = remember { GlassState() }

private val OverlayElevation = 24.dp

/** The shadow under a chrome surface: none, or a pill's in [TvElementColors.chromeShadow]. */
public enum class ChromeShadow(
    internal val elevation: Dp,
) {
    None(0.dp),
    Pill(8.dp),
}

/**
 * A chrome panel (the clock pill, the top-bar buttons, the library pill): the [GlassState.frost] under a tint, a
 * sheen and, with [rim], a rim, in [TvTheme.elementColors]. It casts [shadow]. In [Look.Expressive] it is an opaque house
 * container, with no frost, sheen, rim or shadow.
 */
@Composable
public fun GlassSurface(
    glass: GlassState,
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = TvTheme.shapes.chromePanel,
    shadow: ChromeShadow = ChromeShadow.None,
    rim: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val colours = TvTheme.elementColors
    val surfaces = TvTheme.surfaces
    val lookState = TvTheme.lookState
    val rimBrush = remember(colours) { chromeRim(colours) }
    val sheen = remember(colours) { Brush.verticalGradient(listOf(colours.chromeSheenTop, colours.chromeSheenBottom)) }
    val shadowColor = colours.chromeShadow
    val shadowed = if (shadow == ChromeShadow.None) modifier else modifier.shadow(shadow.elevation, shape, false, shadowColor, shadowColor)
    Box(
        modifier =
            shadowed
                .clip(shape)
                .glassFrost(glass)
                .lookFill(lookState) { if (it) scheme(surfaces.dark).surfaceContainerHigh else surfaces.chromeTint }
                .background(sheen)
                .then(if (rim) Modifier.border(1.dp, rimBrush, shape) else Modifier),
    ) {
        SurfaceContent { content() }
    }
}

/**
 * The surface of an overlay: a menu, the Inputs list, the App library. Opaque, so nothing behind it shows through; a
 * sheen over its top and the rim keep the glass look. Its text turns dark on the light one. In [Look.Expressive] it is
 * the house's high container, flat, with no shadow; a [page] (the App library, Settings) is one container lower, so a
 * menu or picker over it stands apart without a rim.
 */
@Composable
public fun OverlaySurface(
    modifier: Modifier = Modifier,
    shape: Shape = TvTheme.shapes.overlay,
    page: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val colours = TvTheme.elementColors
    val surfaces = TvTheme.surfaces
    val lookState = TvTheme.lookState
    val rimBrush = remember(colours) { chromeRim(colours) }
    val sheen = remember(colours) { Brush.verticalGradient(0f to colours.overlaySheen, 0.4f to Color.Transparent) }
    Box(
        modifier =
            modifier
                .shadow(OverlayElevation, shape, false, colours.overlayShadow, colours.overlayShadow)
                .clip(shape)
                .lookFill(lookState) {
                    when {
                        !it -> surfaces.overlay
                        page -> scheme(surfaces.dark).surfaceContainer
                        else -> scheme(surfaces.dark).surfaceContainerHigh
                    }
                }.background(sheen)
                .border(1.dp, rimBrush, shape),
    ) {
        SurfaceContent { content() }
    }
}

private fun chromeRim(colours: TvElementColors): Brush = Brush.verticalGradient(listOf(colours.chromeRimTop, colours.chromeRimBottom))

/**
 * Draws the state's frost as it lies behind this node on screen, or with [dock] its [GlassState.dockFrost] when it has
 * one; a move of the node redraws it, nothing recomposes. [Look.Expressive] draws no frost.
 */
public fun Modifier.glassFrost(
    glass: GlassState,
    dock: Boolean = false,
): Modifier = this then FrostElement(glass, dock)

private data class FrostElement(
    val glass: GlassState,
    val dock: Boolean,
) : ModifierNodeElement<FrostNode>() {
    override fun create() = FrostNode(glass, dock)

    override fun update(node: FrostNode) {
        node.glass = glass
        node.dock = dock
        node.invalidateDraw()
    }
}

private class FrostNode(
    var glass: GlassState,
    var dock: Boolean,
) : Modifier.Node(),
    DrawModifierNode,
    GlobalPositionAwareModifierNode,
    CompositionLocalConsumerModifierNode {
    private var origin = Offset.Zero
    private var screen = IntSize.Zero

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val at = coordinates.positionInRoot()
        val root = coordinates.findRootCoordinates().size
        if (at != origin || root != screen) {
            origin = at
            screen = root
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val frost =
            when {
                currentLookState().look == Look.Expressive -> null
                dock -> glass.dockFrost ?: glass.frost
                else -> glass.frost
            }
        if (frost != null && screen != IntSize.Zero) {
            drawImage(
                image = frost,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(frost.width, frost.height),
                dstOffset = IntOffset(-origin.x.roundToInt(), -origin.y.roundToInt()),
                dstSize = screen,
                filterQuality = FilterQuality.Low,
            )
        }
        drawContent()
    }
}

/**
 * Fills the node with the colour [colour] gives for the look, true in [Look.Expressive], read in the draw phase from
 * [look], so a look or seed change redraws it and recomposes nothing.
 */
internal fun Modifier.lookFill(
    look: LookState,
    colour: LookState.(expressive: Boolean) -> Color,
): Modifier = drawBehind { drawRect(look.colour(look.look == Look.Expressive)) }
