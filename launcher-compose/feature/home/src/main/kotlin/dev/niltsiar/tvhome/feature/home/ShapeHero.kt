package dev.niltsiar.tvhome.feature.home

import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Cubic
import androidx.graphics.shapes.Feature
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.MutableCubic
import androidx.graphics.shapes.RoundedPolygon
import dev.niltsiar.tvhome.core.designsystem.HeroShape
import dev.niltsiar.tvhome.core.designsystem.polygon
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/** The hero's largest side, the least it is drawn at, and its clearance from the top bar, the dock and the hero text. */
private val HeroMaxSide = 420.dp
private val HeroMinSide = 160.dp
private val HeroClearance = 24.dp

/** How far the hero stands from the screen's edge away from the text. */
private val HeroEdgeMargin = 48.dp

/** The morph progress is quantised to this many steps, so the path is written again only when a step changes. */
private const val MORPH_STEPS = 40
private const val HERO_IN_MS = 420
private const val HERO_OUT_MS = 300

/** The shape the app [key] shows its art in, from a hash of the key. */
private fun heroShapeOf(key: String): HeroShape = HeroShape.entries[Math.floorMod(key.hashCode(), HeroShape.entries.size)]

/**
 * Where the hero's square goes on a screen [screenWidth] px wide whose dock panel starts [dockTop] px down, or null when no
 * square of [HeroMinSide] fits. It is the largest square up to [HeroMaxSide] that stays [HeroClearance] below the top bar,
 * [HeroClearance] or the dock blur's [dockReach] (px, 0 without the blur), whichever is more, above the dock,
 * [HeroClearance] above an app shelf cards row whose top is [cardsTop] px down, and [HeroClearance] clear of the hero text,
 * which ends [textEnd] px from the screen's edge on its side; [HeroEdgeMargin] from the edge away from the text ([rtl]: the
 * left edge), centred in the height it has.
 */
internal fun Density.heroSquare(
    screenWidth: Int,
    dockTop: Float,
    rtl: Boolean,
    dockReach: Float,
    textEnd: Float,
    cardsTop: Float = Float.POSITIVE_INFINITY,
): IntRect? {
    val clearance = HeroClearance.toPx()
    val top = (TopBarTop + TopBarHeight).toPx() + clearance
    val bottom = minOf(dockTop - maxOf(clearance, dockReach), cardsTop - clearance)
    val width = screenWidth - HeroEdgeMargin.toPx() - textEnd - clearance
    val side = minOf(HeroMaxSide.toPx(), bottom - top, width).toInt()
    if (side < HeroMinSide.toPx()) return null
    val left = if (rtl) HeroEdgeMargin.roundToPx() else screenWidth - HeroEdgeMargin.roundToPx() - side
    val y = (top + (bottom - top - side) / 2f).toInt()
    return IntRect(left, y, left + side, y + side)
}

/**
 * Where the shape-shift hero goes. [rest] is its square clear of the dock and of the hero text, null for no room;
 * [overCards] is the square also clear of the app shelf cards row as last laid out, null when none fits over it and [rest]
 * before a row is laid out. [cardsComing] says whether the row shows, arrives or is expected, and [cardsShown] how far it
 * has faded in. Read them in draw lambdas and snapshot flows.
 */
@Stable
internal class HeroRoom(
    private val rest: () -> IntRect?,
    private val overCards: () -> IntRect?,
    private val cardsComing: () -> Boolean,
    private val cardsShown: () -> Float,
) {
    /**
     * Whether the hero fits where it comes to rest; when not, it fades out and the square stays where it was. Beside a row
     * that leaves it no room it shows only once the row has faded out, so it never draws under the row.
     */
    fun fits(): Boolean = rest() != null && (overCards() != null || (!cardsComing() && cardsShown() <= 0f))

    /** The side of the square without the cards row, the size the art is made at. */
    fun side(): Int? = rest()?.width

    /** The square drawn now: it moves from [rest] to [overCards] as the cards row fades in, and back as it fades out. */
    fun square(): IntRect? {
        val from = rest() ?: return null
        val to = overCards() ?: return from
        val shown = cardsShown()
        if (shown <= 0f) return from
        if (shown >= 1f) return to
        val side = (from.width + (to.width - from.width) * shown).roundToInt()
        val left = (from.left + (to.left - from.left) * shown).roundToInt()
        val top = (from.top + (to.top - from.top) * shown).roundToInt()
        return IntRect(left, top, left + side, top + side)
    }
}

/**
 * The shape-shift hero of Expressive's cinematic Home: the focused dock app's art in one large shape, the app's own from
 * [heroShapeOf]. [show] morphs the shape on screen into the next app's on the [morphSpec] spring (a jump when null) while
 * the art cross-fades in [cinematicTween] ([fades] false: at once), and [hide] fades it out. The square comes from [bounds],
 * read in the draw phase, null for no room. Shapes and morphs stay in the unit square: [draw] writes the morph into one
 * reused path, scaled into the square, only when the quantised progress or the square changes, and fills it with the art's
 * brush, one antialiased fill, two during the cross-fade, with no clip and no layer. [loadArt] makes an app's art at
 * [side], the square's side at rest, off the main thread, a banner whole in the [artBox] of the app's shape; it is kept for
 * the [keep] apps shown last, with its brush.
 * Morphs are built on [dispatcher]; one coroutine at a time may call [show] and [hide], and a new call starts from what is
 * on screen.
 */
@Stable
internal class ShapeHero(
    private val bounds: () -> IntRect?,
    private val side: () -> Int?,
    private val loadArt: suspend (String, Int, (Float) -> IntRect) -> ImageBitmap?,
    private val keep: () -> Int,
    private val morphSpec: FiniteAnimationSpec<Float>?,
    private val fades: Boolean,
    private val dispatcher: CoroutineDispatcher,
) {
    /** An app's art at [side] px, with the brush that draws it into the square it was last [place]d in. */
    private class Art(
        image: ImageBitmap,
        val side: Int,
    ) {
        private val shader = BitmapShader(image.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        private val matrix = Matrix()
        private var placed: IntRect? = null
        val brush = ShaderBrush(shader)

        fun place(square: IntRect) {
            if (square == placed) return
            val scale = square.width / side.toFloat()
            matrix.setScale(scale, scale)
            matrix.postTranslate(square.left.toFloat(), square.top.toFloat())
            shader.setLocalMatrix(matrix)
            placed = square
        }
    }

    private val arts = LinkedHashMap<String, Art>(16, 0.75f, true)
    private val polygons = arrayOfNulls<RoundedPolygon>(HeroShape.entries.size)
    private val pairs = HashMap<Int, Morph>()

    private var morph by mutableStateOf<Morph?>(null)
    private var morphFrom: RoundedPolygon? = null
    private var morphTo: RoundedPolygon? = null
    private var shown = -1
    private var art by mutableStateOf<Art?>(null)
    private var fromArt by mutableStateOf<Art?>(null)
    private val progress = Animatable(1f)
    private val mix = Animatable(1f)
    private val alpha = Animatable(0f)

    private val path = Path()
    private val cubic = MutableCubic()
    private var pathStep = -1
    private var pathMorph: Morph? = null
    private var pathSquare: IntRect? = null
    private var writing = IntRect.Zero
    private var first = true
    private val write: (MutableCubic) -> Unit = { c ->
        if (first) {
            path.moveTo(x(c.anchor0X), y(c.anchor0Y))
            first = false
        }
        path.cubicTo(x(c.control0X), y(c.control0Y), x(c.control1X), y(c.control1Y), x(c.anchor1X), y(c.anchor1Y))
    }

    private fun x(unit: Float) = writing.left + unit * writing.width

    private fun y(unit: Float) = writing.top + unit * writing.height

    fun draw(scope: DrawScope) {
        val shownAlpha = alpha.value
        if (shownAlpha <= 0f) return
        val square = bounds() ?: return
        val current = morph ?: return
        val step = (progress.value * MORPH_STEPS).roundToInt()
        if (step != pathStep || current !== pathMorph || square != pathSquare) {
            path.rewind()
            writing = square
            first = true
            current.forEachCubic(step / MORPH_STEPS.toFloat(), cubic, write)
            path.close()
            pathStep = step
            pathMorph = current
            pathSquare = square
        }
        val m = mix.value
        val to = art
        val from = fromArt?.takeIf { m < 1f }
        if (from != null) {
            from.place(square)
            // The old art under the new at the mix, so the mix is an exact lerp; with no new art the old fades out.
            scope.drawPath(path, from.brush, if (to == null) shownAlpha * (1f - m) else shownAlpha)
        }
        if (to != null) {
            to.place(square)
            scope.drawPath(path, to.brush, if (from == null) shownAlpha else shownAlpha * m)
        }
    }

    /** Focus is on the dock tile [key]: the shape morphs into its shape and its art fades in. */
    suspend fun show(key: String) {
        val artSide = side()
        if (artSide == null) {
            hide()
            return
        }
        val index = heroShapeOf(key).ordinal
        val next = artOf(key, artSide, index)
        val target = polygon(index)
        val visible = alpha.value > 0f
        progress.stop()
        val onScreen = (progress.value * MORPH_STEPS).roundToInt() / MORPH_STEPS.toFloat()
        val running = morph
        val from = morphFrom
        val to = morphTo
        val fromIndex = if (visible && shown >= 0) shown else index
        val interrupted: Boolean
        val start: RoundedPolygon
        val made: Morph
        if (visible && running != null && from != null && to != null && onScreen < 1f) {
            interrupted = true
            val (shape, built) =
                withContext(
                    dispatcher,
                ) { shapeOnScreen(running, onScreen, from, to, target).let { it to Morph(it, target) } }
            start = shape
            made = built
        } else {
            interrupted = false
            start = polygon(fromIndex)
            made = morphOf(fromIndex, index)
        }
        morph = made
        morphFrom = start
        morphTo = target
        shown = index
        val blend = fades && visible && art != null && next !== art
        fromArt = if (blend) art else null
        art = next
        mix.snapTo(if (blend) 0f else 1f)
        progress.snapTo(if (interrupted || fromIndex != index) 0f else 1f)
        coroutineScope {
            if (alpha.value < 1f) launch { fade(1f, HERO_IN_MS) }
            if (progress.value < 1f) {
                launch {
                    val spec = morphSpec
                    if (spec != null) progress.animateTo(1f, spec) else progress.snapTo(1f)
                }
            }
            if (mix.value < 1f) {
                mix.animateTo(1f, cinematicTween())
                fromArt = null
            }
        }
    }

    /** Focus left the dock: the shape fades out. */
    suspend fun hide() = fade(0f, HERO_OUT_MS)

    private suspend fun fade(
        target: Float,
        millis: Int,
    ) {
        if (fades) alpha.animateTo(target, tween(millis, easing = LinearEasing)) else alpha.snapTo(target)
    }

    private suspend fun artOf(
        key: String,
        side: Int,
        shape: Int,
    ): Art? {
        arts[key]?.takeIf { it.side == side }?.let { return it }
        val outline = polygon(shape)
        val made = loadArt(key, side) { aspect -> artBox(outline, aspect, side) }?.let { Art(it, side) } ?: return null
        arts[key] = made
        arts.keys.take((arts.size - keep()).coerceAtLeast(0)).forEach(arts::remove)
        return made
    }

    private suspend fun morphOf(
        from: Int,
        to: Int,
    ): Morph {
        pairs[from * HeroShape.entries.size + to]?.let { return it }
        val one = polygon(from)
        val other = polygon(to)
        return withContext(dispatcher) { Morph(one, other) }.also { pairs[from * HeroShape.entries.size + to] = it }
    }

    private fun polygon(index: Int): RoundedPolygon = polygons[index] ?: HeroShape.entries[index].polygon().also { polygons[index] = it }
}

/** The steps per cubic of the search for the point where an interrupted morph's next outline starts, and of its refinement. */
private const val START_SEARCH_STEPS = 16

/** How close to a cubic's end the start point may fall before the cubic is not cut there. */
private const val CUT_MARGIN = 1e-3f

/**
 * The shape [morph] shows at [progress], as a polygon a new [Morph] toward [next] can start from; its centre moves from
 * [from]'s to [to]'s with the progress. A morph of a polygon without corners pairs the two outlines from their starts, by
 * length, so the outline is cut where it points the way [next]'s outline starts, seen from each centre: the morph then
 * turns its start point by about a degree, and no point of the outline far.
 */
internal fun shapeOnScreen(
    morph: Morph,
    progress: Float,
    from: RoundedPolygon,
    to: RoundedPolygon,
    next: RoundedPolygon,
): RoundedPolygon {
    val cubics = morph.asCubics(progress)
    val centerX = from.centerX + (to.centerX - from.centerX) * progress
    val centerY = from.centerY + (to.centerY - from.centerY) * progress
    val goal =
        next.features
            .first()
            .cubics
            .first()
            .let { atan2(it.anchor0Y - next.centerY, it.anchor0X - next.centerX) }

    fun gap(
        c: Cubic,
        t: Float,
    ): Float {
        val u = 1 - t
        val x = u * u * u * c.anchor0X + 3 * u * u * t * c.control0X + 3 * u * t * t * c.control1X + t * t * t * c.anchor1X
        val y = u * u * u * c.anchor0Y + 3 * u * u * t * c.control0Y + 3 * u * t * t * c.control1Y + t * t * t * c.anchor1Y
        val apart = abs(atan2(y - centerY, x - centerX) - goal)
        return min(apart, FULL_TURN - apart)
    }
    var index = 0
    var at = 0f
    var nearest = Float.MAX_VALUE
    cubics.forEachIndexed { i, c ->
        for (k in 0..START_SEARCH_STEPS) {
            val t = k / START_SEARCH_STEPS.toFloat()
            val g = gap(c, t)
            if (g < nearest) {
                nearest = g
                index = i
                at = t
            }
        }
    }
    val coarse = at
    for (k in -START_SEARCH_STEPS..START_SEARCH_STEPS) {
        val t = (coarse + k / (START_SEARCH_STEPS * START_SEARCH_STEPS).toFloat()).coerceIn(0f, 1f)
        val g = gap(cubics[index], t)
        if (g < nearest) {
            nearest = g
            at = t
        }
    }
    val ordered =
        when {
            at < CUT_MARGIN -> cubics.drop(index) + cubics.take(index)
            at > 1f - CUT_MARGIN -> cubics.drop(index + 1) + cubics.take(index + 1)
            else -> cubics[index].split(at).let { (before, after) -> listOf(after) + cubics.drop(index + 1) + cubics.take(index) + before }
        }
    // RoundedPolygon refuses a gap over 1e-4 between two cubics, and the rounding gaps grow with each interrupted morph.
    val closed =
        ordered.mapIndexed { i, c ->
            val next = ordered[(i + 1) % ordered.size]
            Cubic(
                c.anchor0X,
                c.anchor0Y,
                c.control0X,
                c.control0Y,
                c.control1X,
                c.control1Y,
                next.anchor0X,
                next.anchor0Y,
            )
        }
    return RoundedPolygon(closed.map(Feature::buildEdge), centerX, centerY)
}

private const val FULL_TURN = (2 * PI).toFloat()

/** The outline points [artBox] tests per unit of length along the outline. */
private const val BOX_SAMPLES_PER_UNIT = 4096

/**
 * The largest box of width-to-height [aspect], centred in a square [side] px across, that lies whole inside [shape] drawn
 * in that square: where the hero draws an app's art, so a wide banner shows whole. The box is the largest one no point of
 * the outline enters, less the most the outline can reach between the points sampled, rounded inwards to whole px.
 */
internal fun artBox(
    shape: RoundedPolygon,
    aspect: Float,
    side: Int,
): IntRect {
    // A centred box with half-height h and half-width h * aspect holds the point (dx, dy) when max(|dx| / aspect, |dy|) < h.
    var half = Float.MAX_VALUE
    for (c in shape.cubics) {
        val leg =
            maxOf(
                hypot(c.control0X - c.anchor0X, c.control0Y - c.anchor0Y),
                hypot(c.control1X - c.control0X, c.control1Y - c.control0Y),
                hypot(c.anchor1X - c.control1X, c.anchor1Y - c.control1Y),
            )
        // The curve moves at most 3 x its longest leg per unit of t, so points stay 1 / BOX_SAMPLES_PER_UNIT apart at most.
        val steps = ceil(3 * leg * BOX_SAMPLES_PER_UNIT).toInt().coerceAtLeast(1)
        for (k in 0..steps) {
            val t = k / steps.toFloat()
            val u = 1 - t
            val x = u * u * u * c.anchor0X + 3 * u * u * t * c.control0X + 3 * u * t * t * c.control1X + t * t * t * c.anchor1X
            val y = u * u * u * c.anchor0Y + 3 * u * u * t * c.control0Y + 3 * u * t * t * c.control1Y + t * t * t * c.anchor1Y
            half = minOf(half, maxOf(abs(x - 0.5f) / aspect, abs(y - 0.5f)))
        }
    }
    // Between two points the outline is at most half their distance from one; the box edge moves max(1, 1 / aspect) as fast.
    half -= maxOf(1f, 1f / aspect) / (2 * BOX_SAMPLES_PER_UNIT)
    val halfHeight = half * side
    val halfWidth = halfHeight * aspect
    var width = span(side, halfWidth)
    var height = span(side, halfHeight)
    // The longer side follows the shorter, so the box keeps the aspect within a px.
    if (aspect >= 1f) {
        while (floor(height * aspect) > width) height--
        width = floor(height * aspect).toInt()
    } else {
        while (floor(width / aspect) > height) width--
        height = floor(width / aspect).toInt()
    }
    val left = start(side, halfWidth, width)
    val top = start(side, halfHeight, height)
    return IntRect(left, top, left + width, top + height)
}

/** The most whole px that fit between [side] / 2 - [half] and [side] / 2 + [half]. */
private fun span(
    side: Int,
    half: Float,
) = floor(side / 2f + half).toInt() - ceil(side / 2f - half).toInt()

/** Where a run of [length] whole px starts between [side] / 2 - [half] and [side] / 2 + [half], as near centred as it can. */
private fun start(
    side: Int,
    half: Float,
    length: Int,
) = ((side - length) / 2).coerceIn(ceil(side / 2f - half).toInt(), floor(side / 2f + half).toInt() - length)
