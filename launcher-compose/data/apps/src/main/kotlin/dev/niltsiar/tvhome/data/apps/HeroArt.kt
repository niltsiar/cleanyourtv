package dev.niltsiar.tvhome.data.apps

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntRect
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The size of the softened art: it is stretched over the screen, so bilinear filtering of a picture that small is the blur. */
internal const val HERO_W = 48
internal const val HERO_H = 27

/** The art is drawn this many times larger, then halved twice: each halving averages 2x2 pixels, where one 4x step skips most. */
private const val HERO_OVERSAMPLE = 4
private const val SATURATION = 1.7f
private const val BLUR_RADIUS = 2
private const val BLUR_PASSES = 3

/**
 * An app's artwork for the cinematic shelf's backdrop: drawn on black at 192x108, halved twice, saturated and blurred
 * with three box passes, so the stretched picture shows no seams. About 5 KB.
 */
internal fun heroArtFrom(art: Drawable): ImageBitmap {
    val width = HERO_W * HERO_OVERSAMPLE
    val height = HERO_H * HERO_OVERSAMPLE
    val big = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(big)
    canvas.drawColor(Color.BLACK)
    art.setBounds(0, 0, width, height)
    art.draw(canvas)
    val pixels = IntArray(width * height)
    big.getPixels(pixels, 0, width, 0, 0, width, height)
    big.recycle()
    val soft = softenHeroArt(pixels)
    return Bitmap.createBitmap(soft, HERO_W, HERO_H, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** Where art [width] x [height] px draws to cover a square [side] px across, centred: cut at its long sides. Art with no size fills it. */
internal fun coverSquare(
    width: Int,
    height: Int,
    side: Int,
): IntRect {
    if (width <= 0 || height <= 0) return IntRect(0, 0, side, side)
    val scale = max(side / width.toFloat(), side / height.toFloat())
    val w = (width * scale).roundToInt()
    val h = (height * scale).roundToInt()
    val left = (side - w) / 2
    val top = (side - h) / 2
    return IntRect(left, top, left + w, top + h)
}

/**
 * An app's [art] for the shape-shift hero, in a square [side] px across, filtered, as a HARDWARE bitmap the GPU holds:
 * side x side x 4 bytes. A banner lies whole in the [box] its width-to-height ratio gets, on the fill [fillAround] makes,
 * which shows through its clear pixels; an icon covers the square ([coverSquare]). Call it off the main thread.
 */
internal fun shapeArtFrom(
    art: Drawable,
    side: Int,
    box: (Float) -> IntRect,
): ImageBitmap {
    val soft = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(soft)
    val width = art.intrinsicWidth
    val height = art.intrinsicHeight
    if (width > 0 && height > 0 && isBannerShaped(width, height)) {
        val inside = box(width / height.toFloat())
        art.setBounds(inside.left, inside.top, inside.right, inside.bottom)
        art.draw(canvas)
        val pixels = IntArray(side * side)
        soft.getPixels(pixels, 0, side, 0, 0, side, side)
        fillAround(pixels, side, inside)
        soft.setPixels(pixels, 0, side, 0, 0, side, side)
    } else {
        val cover = coverSquare(width, height, side)
        art.setBounds(cover.left, cover.top, cover.right, cover.bottom)
        art.draw(canvas)
    }
    // A copy the GPU cannot take stays in software.
    val hardware = soft.copy(Bitmap.Config.HARDWARE, false) ?: return soft.asImageBitmap()
    soft.recycle()
    return hardware.asImageBitmap()
}

/**
 * Lays the banner in [box] of the square [pixels] ([side] px across, ARGB, not premultiplied) over a fill, so every pixel
 * is opaque. Next to the box the fill repeats the banner's edge pixels outwards, so no step shows at its edge, and it eases
 * to [borderFill] by the square's edge, so a photo's edge does not streak to the shape's rim.
 */
internal fun fillAround(
    pixels: IntArray,
    side: Int,
    box: IntRect,
) {
    val top = IntArray(box.width) { pixels[box.top * side + box.left + it] }
    val bottom = IntArray(box.width) { pixels[(box.bottom - 1) * side + box.left + it] }
    val left = IntArray(box.height) { pixels[(box.top + it) * side + box.left] }
    val right = IntArray(box.height) { pixels[(box.top + it) * side + box.right - 1] }
    val mean = borderFill(top + bottom + left + right)
    for (edge in listOf(top, bottom, left, right)) makeOpaque(edge, mean)
    val lastX = box.right - 1
    val lastY = box.bottom - 1
    for (y in 0 until side) {
        val dy = max(box.top - y, y - lastY)
        val v = if (dy > 0) dy / (if (y < box.top) box.top else side - 1 - lastY).toFloat() else 0f
        for (x in 0 until side) {
            val dx = max(box.left - x, x - lastX)
            val u = if (dx > 0) dx / (if (x < box.left) box.left else side - 1 - lastX).toFloat() else 0f
            val i = (y - box.top).coerceIn(0, box.height - 1)
            val j = (x - box.left).coerceIn(0, box.width - 1)
            val row = if (y <= box.top + (box.height - 1) / 2) top else bottom
            val column = if (x <= box.left + (box.width - 1) / 2) left else right
            val edge =
                when {
                    dx > 0 && dy > 0 -> mix(column[i], row[j], dy / (dx + dy).toFloat())

                    dy > 0 -> row[j]

                    dx > 0 -> column[i]

                    // Inside the box, behind the banner's clear pixels, the edge of the nearest side.
                    min(x - box.left, lastX - x) <= min(y - box.top, lastY - y) -> column[i]

                    else -> row[j]
                }
            val t = max(u, v)
            val index = y * side + x
            pixels[index] = over(pixels[index], mix(edge, mean, t * t * (3 - 2 * t)))
        }
    }
}

/** Each clear or partly clear pixel of [edge] laid over its nearest opaque one along the edge, or over [mean] when it has none. */
private fun makeOpaque(
    edge: IntArray,
    mean: Int,
) {
    val nearest = IntArray(edge.size) { -1 }
    var last = -1
    for (k in edge.indices) {
        if (edge[k] ushr 24 == 0xFF) last = k
        nearest[k] = last
    }
    last = -1
    for (k in edge.indices.reversed()) {
        if (edge[k] ushr 24 == 0xFF) last = k
        if (last >= 0 && (nearest[k] < 0 || last - k < k - nearest[k])) nearest[k] = last
    }
    for (k in edge.indices) edge[k] = over(edge[k], if (nearest[k] >= 0) edge[nearest[k]] else mean)
}

/** [from] moved [t] of the way to [to], per channel, opaque. */
private fun mix(
    from: Int,
    to: Int,
    t: Float,
): Int {
    fun channel(shift: Int): Int {
        val a = (from shr shift) and 0xFF
        return (a + (((to shr shift) and 0xFF) - a) * t).roundToInt()
    }
    return opaque(channel(16), channel(8), channel(0))
}

/** [p] (ARGB, not premultiplied) laid over the opaque [under]. */
private fun over(
    p: Int,
    under: Int,
): Int {
    val a = p ushr 24

    fun channel(shift: Int) = (((p shr shift) and 0xFF) * a + ((under shr shift) and 0xFF) * (255 - a) + 127) / 255
    return opaque(channel(16), channel(8), channel(0))
}

/**
 * The opaque colour the fill round a banner eases to: the mean of its [border] pixels (ARGB, not premultiplied), each weighed
 * by its alpha, so clear corners do not darken it. A border that is all clear gives black, as a tile shows behind clear art.
 */
internal fun borderFill(border: IntArray): Int {
    var weight = 0L
    var red = 0L
    var green = 0L
    var blue = 0L
    for (p in border) {
        val a = (p ushr 24).toLong()
        weight += a
        red += a * ((p shr 16) and 0xFF)
        green += a * ((p shr 8) and 0xFF)
        blue += a * (p and 0xFF)
    }
    if (weight == 0L) return opaque(0, 0, 0)
    return opaque(((red + weight / 2) / weight).toInt(), ((green + weight / 2) / weight).toInt(), ((blue + weight / 2) / weight).toInt())
}

/** The [HERO_W] by [HERO_H] pixels (ARGB, opaque) made from the 192x108 pixels of [source], which are opaque too. */
internal fun softenHeroArt(source: IntArray): IntArray {
    require(source.size == HERO_W * HERO_H * HERO_OVERSAMPLE * HERO_OVERSAMPLE) { "expected 192x108 pixels" }
    var pixels = halve(halve(source, HERO_W * HERO_OVERSAMPLE), HERO_W * HERO_OVERSAMPLE / 2)
    pixels = saturate(pixels)
    repeat(BLUR_PASSES) {
        pixels = boxBlur(pixels, HERO_W, HERO_H, BLUR_RADIUS, horizontal = true)
        pixels = boxBlur(pixels, HERO_W, HERO_H, BLUR_RADIUS, horizontal = false)
    }
    return pixels
}

/** Each pixel of the result is the rounded average of a 2x2 block of [src], which is [width] pixels wide. */
internal fun halve(
    src: IntArray,
    width: Int,
): IntArray {
    val height = src.size / width
    val w = width / 2
    val h = height / 2
    val out = IntArray(w * h)
    for (y in 0 until h) {
        for (x in 0 until w) {
            val a = src[2 * y * width + 2 * x]
            val b = src[2 * y * width + 2 * x + 1]
            val c = src[(2 * y + 1) * width + 2 * x]
            val d = src[(2 * y + 1) * width + 2 * x + 1]
            out[y * w + x] =
                opaque(
                    average4(a shr 16, b shr 16, c shr 16, d shr 16),
                    average4(a shr 8, b shr 8, c shr 8, d shr 8),
                    average4(a, b, c, d),
                )
        }
    }
    return out
}

private fun average4(
    a: Int,
    b: Int,
    c: Int,
    d: Int,
): Int = ((a and 0xFF) + (b and 0xFF) + (c and 0xFF) + (d and 0xFF) + 2) / 4

/** Every colour pushed away from its luminance by [SATURATION]. */
internal fun saturate(pixels: IntArray): IntArray =
    IntArray(pixels.size) { i ->
        val p = pixels[i]
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val luminance = 0.2126f * r + 0.7152f * g + 0.0722f * b
        opaque(
            clamp(luminance + (r - luminance) * SATURATION),
            clamp(luminance + (g - luminance) * SATURATION),
            clamp(luminance + (b - luminance) * SATURATION),
        )
    }

private fun clamp(v: Float): Int = v.roundToInt().coerceIn(0, 255)

private fun opaque(
    r: Int,
    g: Int,
    b: Int,
): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

/** One box blur pass along the rows ([horizontal]) or the columns of [src], [width] by [height], with the edges clamped. */
internal fun boxBlur(
    src: IntArray,
    width: Int,
    height: Int,
    radius: Int,
    horizontal: Boolean,
): IntArray {
    val out = IntArray(src.size)
    val lines = if (horizontal) height else width
    val length = if (horizontal) width else height
    val span = 2 * radius + 1
    for (line in 0 until lines) {
        for (i in 0 until length) {
            var r = 0
            var g = 0
            var b = 0
            for (k in -radius..radius) {
                val j = max(0, min(length - 1, i + k))
                val p = if (horizontal) src[line * width + j] else src[j * width + line]
                r += (p shr 16) and 0xFF
                g += (p shr 8) and 0xFF
                b += p and 0xFF
            }
            out[if (horizontal) line * width + i else i * width + line] = opaque(r / span, g / span, b / span)
        }
    }
    return out
}
