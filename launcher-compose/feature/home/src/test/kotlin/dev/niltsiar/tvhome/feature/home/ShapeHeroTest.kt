package dev.niltsiar.tvhome.feature.home

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.graphics.shapes.Cubic
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.TransformResult
import de.infix.testBalloon.framework.core.testSuite
import dev.niltsiar.tvhome.core.designsystem.HeroShape
import dev.niltsiar.tvhome.core.designsystem.polygon
import io.kotest.assertions.withClue
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.floats.shouldBeLessThan
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.random.Random

/** The shape-shift hero's shapes, morphs and place on screen. */
val ShapeHeroTest by testSuite {
    val shapes = HeroShape.entries.map { it.polygon() }

    /** The owner's TV: 1080p at density 2, a 462 px hero. */
    val tvSide = 462f

    fun point(
        c: Cubic,
        t: Float,
    ): Pair<Float, Float> {
        val u = 1 - t
        val a = u * u * u
        val b = 3 * u * u * t
        val d = 3 * u * t * t
        val e = t * t * t
        return (a * c.anchor0X + b * c.control0X + d * c.control1X + e * c.anchor1X) to
            (a * c.anchor0Y + b * c.control0Y + d * c.control1Y + e * c.anchor1Y)
    }

    /** The outline as a closed polyline, [steps] segments per cubic. */
    fun polyline(
        cubics: List<Cubic>,
        steps: Int = 16,
    ): List<Pair<Float, Float>> = cubics.flatMap { c -> (0 until steps).map { point(c, it / steps.toFloat()) } }

    fun distance(
        x: Float,
        y: Float,
        line: List<Pair<Float, Float>>,
    ): Float =
        line.indices.minOf { i ->
            val (ax, ay) = line[i]
            val (bx, by) = line[(i + 1) % line.size]
            val dx = bx - ax
            val dy = by - ay
            val length = dx * dx + dy * dy
            val t = if (length == 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / length).coerceIn(0f, 1f)
            hypot(x - ax - t * dx, y - ay - t * dy)
        }

    /** How far apart, in px on the TV, the two outlines lie: two points of each cubic against the other outline. */
    fun gapPx(
        one: List<Cubic>,
        other: List<Cubic>,
    ): Float {
        fun from(
            a: List<Cubic>,
            b: List<Cubic>,
        ): Float {
            val line = polyline(b)
            return a.maxOf { c -> listOf(0f, 0.5f).maxOf { t -> point(c, t).let { (x, y) -> distance(x, y, line) } } }
        }
        return maxOf(from(one, other), from(other, one)) * tvSide
    }

    /** The angle, in degrees, between two directions given in radians. */
    fun degreesApart(
        a: Float,
        b: Float,
    ): Float {
        val turn = (2 * PI).toFloat()
        val d = abs(a - b) % turn
        return min(d, turn - d) * 180f / PI.toFloat()
    }

    /**
     * How far [morph] turns its outline: the angle each point of its start shape moves through about the centre on the way to
     * the point it becomes, at the start point and at the worst point.
     */
    fun turns(
        morph: Morph,
        start: RoundedPolygon,
        end: RoundedPolygon,
    ): Pair<Float, Float> {
        val apart =
            morph.asCubics(0f).zip(morph.asCubics(1f)).map { (a, b) ->
                degreesApart(
                    atan2(a.anchor0Y - start.centerY, a.anchor0X - start.centerX),
                    atan2(b.anchor0Y - end.centerY, b.anchor0X - end.centerX),
                )
            }
        return apart.first() to apart.max()
    }

    val progresses = listOf(0.25f, 0.5f, 0.75f)

    test("every shape builds in screen pixels at the TV's sizes") {
        // The probe's 840 px square at (984, 72), and a 462 px one at (1362, 200) as on the owner's 1080p layout.
        val failed =
            listOf(Triple(984f, 72f, 840f), Triple(1362f, 200f, tvSide)).flatMap { (left, top, side) ->
                shapes.indices.mapNotNull { i ->
                    runCatching { shapes[i].transformed { x, y -> TransformResult(left + x * side, top + y * side) } }
                        .exceptionOrNull()
                        ?.let { "${HeroShape.entries[i]} at $side px: ${it::class.simpleName}: ${it.message}" }
                }
            }
        failed.shouldBeEmpty()
    }

    test("an interrupted morph starts from the shape on screen") {
        val worst =
            shapes.indices
                .flatMap { a ->
                    shapes.indices.filter { it != a }.flatMap { b ->
                        val running = Morph(shapes[a], shapes[b])
                        listOf(0.25f, 0.75f).flatMap { at ->
                            shapes.indices.map { c ->
                                val start = shapeOnScreen(running, at, shapes[a], shapes[b], shapes[c])
                                "${HeroShape.entries[a]} to ${HeroShape.entries[b]} at $at, then to ${HeroShape.entries[c]}" to
                                    gapPx(running.asCubics(at), Morph(start, shapes[c]).asCubics(0f))
                            }
                        }
                    }
                }.maxBy { it.second }
        withClue(worst.first) { worst.second shouldBeLessThan 1f }
    }

    test("a second interruption starts from the shape on screen") {
        val worst =
            shapes.indices
                .map { a ->
                    val b = (a + 3) % shapes.size
                    val c = (a + 5) % shapes.size
                    val d = (a + 6) % shapes.size
                    val start = shapeOnScreen(Morph(shapes[a], shapes[b]), 0.5f, shapes[a], shapes[b], shapes[c])
                    val second = Morph(start, shapes[c])
                    val again = Morph(shapeOnScreen(second, 0.5f, start, shapes[c], shapes[d]), shapes[d])
                    "$a to $b, to $c, to $d" to gapPx(second.asCubics(0.5f), again.asCubics(0f))
                }.maxBy { it.second }
        withClue(worst.first) { worst.second shouldBeLessThan 1f }
    }

    test("a fast walk along the dock, each morph interrupted by the next, keeps the shape on screen") {
        val random = Random(1)
        var worst = 0f
        repeat(100) {
            var from = shapes.random(random)
            var to = shapes.random(random)
            var running = Morph(from, to)
            repeat(10) {
                val at = random.nextInt(40) / 40f
                val next = shapes.random(random)
                val start = shapeOnScreen(running, at, from, to, next)
                val made = Morph(start, next)
                worst = maxOf(worst, gapPx(running.asCubics(at), made.asCubics(0f)))
                from = start
                to = next
                running = made
            }
        }
        worst shouldBeLessThan 1f
    }

    test("an interrupted morph turns its start point under 3 degrees and its outline under 25") {
        var startWorst = "" to 0f
        var outlineWorst = "" to 0f
        for (a in shapes.indices) {
            for (b in shapes.indices.filter { it != a }) {
                val running = Morph(shapes[a], shapes[b])
                for (at in progresses) {
                    for (c in shapes.indices) {
                        val start = shapeOnScreen(running, at, shapes[a], shapes[b], shapes[c])
                        val (first, worst) = turns(Morph(start, shapes[c]), start, shapes[c])
                        val case = "${HeroShape.entries[a]} to ${HeroShape.entries[b]} at $at, then to ${HeroShape.entries[c]}"
                        if (first > startWorst.second) startWorst = case to first
                        if (worst > outlineWorst.second) outlineWorst = case to worst
                    }
                }
            }
        }
        withClue("start point, ${startWorst.first}") { startWorst.second shouldBeLessThan 3f }
        withClue("outline, ${outlineWorst.first}") { outlineWorst.second shouldBeLessThan 25f }
    }

    val tv = Density(2f)

    test("on the owner's 1080p layout the hero is the largest square between the top bar and the blurred dock") {
        // Top bar to 76 dp, so the hero starts 100 dp (200 px) down; the dock at 734 px less the blur's 72 px reach leaves
        // 462 px. The text box ends at 520 dp (1040 px), 24 dp more is 1088 px; the right margin is 48 dp (96 px).
        with(tv) { heroSquare(1920, dockTop = 734f, rtl = false, dockReach = 72f, textEnd = 1040f) } shouldBe IntRect(1362, 200, 1824, 662)
    }

    test("right to left the hero stands at the left margin") {
        with(tv) { heroSquare(1920, dockTop = 734f, rtl = true, dockReach = 72f, textEnd = 1040f) } shouldBe IntRect(96, 200, 558, 662)
    }

    test("a lower dock without the blur keeps the 24 dp clearance and gives a larger hero") {
        // 900 px less 48 px of clearance less the 200 px top: 652 px.
        with(tv) { heroSquare(1920, dockTop = 900f, rtl = false, dockReach = 0f, textEnd = 1040f) } shouldBe IntRect(1172, 200, 1824, 852)
    }

    test("on a larger screen the hero stops at 420 dp, centred in the height it has") {
        // 1800 - 72 - 200 = 1528 px of height, 840 px used: (1528 - 840) / 2 = 344 px above it.
        with(tv) { heroSquare(3840, dockTop = 1800f, rtl = false, dockReach = 72f, textEnd = 1040f) } shouldBe
            IntRect(2904, 544, 3744, 1384)
    }

    test("a screen with no room for 160 dp has no hero") {
        // 720p at density 2: 480 - 72 - 200 = 208 px of height, under 320 px; and no width beside the text either.
        with(tv) { heroSquare(1280, dockTop = 480f, rtl = false, dockReach = 72f, textEnd = 1040f) }.shouldBeNull()
        with(tv) { heroSquare(1280, dockTop = 900f, rtl = false, dockReach = 0f, textEnd = 1040f) }.shouldBeNull()
    }

    test("an app shelf cards row over the dock limits the hero's bottom to 24 dp above the row") {
        // The row's top at 600 px less 48 px of clearance, under the dock's 852 px: 552 - 200 = 352 px.
        with(tv) { heroSquare(1920, dockTop = 900f, rtl = false, dockReach = 0f, textEnd = 1040f, cardsTop = 600f) } shouldBe
            IntRect(1472, 200, 1824, 552)
    }

    test("a cards row that leaves under 160 dp has no hero") {
        // On the owner's layout a row at 450 px leaves 402 - 200 = 202 px.
        with(tv) { heroSquare(1920, dockTop = 734f, rtl = false, dockReach = 72f, textEnd = 1040f, cardsTop = 450f) }.shouldBeNull()
    }

    test("a hero text that ends past the 480 dp box narrows the hero beside it, in both directions") {
        // Text to 680 dp (1360 px): 1920 - 96 - 1360 - 48 = 416 px, centred in the 462 px of height, 23 px down.
        with(tv) { heroSquare(1920, dockTop = 734f, rtl = false, dockReach = 72f, textEnd = 1360f) } shouldBe IntRect(1408, 223, 1824, 639)
        with(tv) { heroSquare(1920, dockTop = 734f, rtl = true, dockReach = 72f, textEnd = 1360f) } shouldBe IntRect(96, 223, 512, 639)
    }

    test("the square moves with the cards row's fade, and without room over the row it holds and waits for the row to go") {
        val rest = IntRect(1362, 200, 1824, 662)
        var overCards: IntRect? = IntRect(1472, 200, 1824, 552)
        var coming = true
        var shown = 0.5f
        val room = HeroRoom({ rest }, { overCards }, { coming }, { shown })
        // Halfway: a side of 407 px, its right edge kept at the margin.
        room.square() shouldBe IntRect(1417, 200, 1824, 607)
        room.fits() shouldBe true
        overCards = null
        room.square() shouldBe rest
        room.fits() shouldBe false
        coming = false
        room.fits() shouldBe false
        shown = 0f
        room.fits() shouldBe true
    }

    test("a hero text that leaves under 160 dp beside it has no hero") {
        // Text to 740 dp (1480 px): 1920 - 96 - 1480 - 48 = 296 px.
        with(tv) { heroSquare(1920, dockTop = 734f, rtl = false, dockReach = 72f, textEnd = 1480f) }.shouldBeNull()
        with(tv) { heroSquare(1920, dockTop = 734f, rtl = true, dockReach = 72f, textEnd = 1480f) }.shouldBeNull()
    }

    /** Whether ([x], [y]) lies inside the closed [line], by the even-odd rule. */
    fun inside(
        x: Float,
        y: Float,
        line: List<Pair<Float, Float>>,
    ): Boolean {
        var odd = false
        for (i in line.indices) {
            val (ax, ay) = line[i]
            val (bx, by) = line[(i + 1) % line.size]
            if ((ay > y) != (by > y) && x < ax + (y - ay) * (bx - ax) / (by - ay)) odd = !odd
        }
        return odd
    }

    val banners = listOf("16:9" to 16f / 9f, "2:1" to 2f, "1:1" to 1f)

    /**
     * What is wrong with each shape's art box at [side] px: a banner of the wrong aspect, a corner or edge midpoint outside
     * the shape, the outline inside the box, or more than 2 px between the box and the outline all round.
     */
    fun boxFaults(side: Int): List<String> =
        HeroShape.entries.flatMap { shape ->
            val polygon = shape.polygon()
            val line = polyline(polygon.cubics, steps = 256).map { (x, y) -> x * side to y * side }
            banners.mapNotNull { (name, aspect) ->
                val box = artBox(polygon, aspect, side)
                val l = box.left.toFloat()
                val t = box.top.toFloat()
                val r = box.right.toFloat()
                val b = box.bottom.toFloat()
                val edge = listOf(l to t, r to t, r to b, l to b, (l + r) / 2 to t, r to (t + b) / 2, (l + r) / 2 to b, l to (t + b) / 2)
                when {
                    abs(box.width - box.height * aspect) > 1f -> "$shape $name: ${box.width} x ${box.height}"

                    edge.any { (x, y) -> !inside(x, y, line) } -> "$shape $name: $box leaves the shape"

                    line.any { (x, y) -> x > l && x < r && y > t && y < b } -> "$shape $name: the outline enters $box"

                    line.none { (x, y) ->
                        x > l - 2 && x < r + 2 && y > t - 2 && y < b + 2
                    } -> "$shape $name: $box does not touch the shape"

                    else -> null
                }
            }
        }

    test("a 16:9, a 2:1 and a 1:1 banner lie whole inside each shape at 420 dp on the TV, as large as the shape allows") {
        boxFaults(840).shouldBeEmpty()
    }

    test("at the least side, 160 dp at density 2, each banner still lies whole inside each shape") {
        boxFaults(320).shouldBeEmpty()
    }
}
