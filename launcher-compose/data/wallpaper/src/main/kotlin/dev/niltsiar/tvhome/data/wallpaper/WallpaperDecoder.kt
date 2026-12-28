package dev.niltsiar.tvhome.data.wallpaper

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File

private const val TAG = "TvHome.Wallpaper"
private const val THUMBNAIL_WIDTH = 120
private const val OPAQUE = 0xFF shl 24
private const val CHANNEL = 0xFF

/**
 * A decoded wallpaper: the [picture] for the screen and, when asked for, its 120 pixel wide [thumbnail] and the [hue] that
 * thumbnail shows most ([WallpaperHue]).
 */
internal class DecodedPicture(
    val picture: ImageBitmap,
    val thumbnail: ImageBitmap?,
    val hue: Float? = null,
)

/**
 * Decodes wallpaper files at the size a centre crop of the screen shows: sampled, then scaled, and refused when still
 * over [WallpaperSize.MAX_PIXELS]. RGB_565 halves the memory unless [trueColor]. [dim] (percent, 0 to 90) is painted
 * into each picture, so no full-screen shade is drawn on every frame. With [thumbnails] each picture also gets an
 * 120 pixel wide thumbnail and its dominant hue. Decoding blocks: call it off the main thread.
 */
internal class WallpaperDecoder(
    private val screenWidth: Int,
    private val screenHeight: Int,
    private val trueColor: Boolean,
    dim: Int,
    private val thumbnails: Boolean,
) {
    private val dimColor = if (dim > 0) (dim * 255 / 100) shl 24 else 0

    /** The picture in GPU memory, or null when the file is unreadable or too big. */
    fun decode(file: File): DecodedPicture? {
        val decoded = decodeCover(file) ?: return null
        val pixels = if (thumbnails) thumbnailPixels(decoded) else null
        val thumbnail =
            pixels?.let { Bitmap.createBitmap(it, THUMBNAIL_WIDTH, thumbnailHeight(), Bitmap.Config.ARGB_8888).asImageBitmap() }
        val hue = pixels?.let(WallpaperHue::dominant)
        // One copy in GPU memory instead of a software bitmap plus its texture.
        val gpu = decoded.copy(Bitmap.Config.HARDWARE, false) ?: return DecodedPicture(decoded.asImageBitmap(), thumbnail, hue)
        decoded.recycle()
        return DecodedPicture(gpu.asImageBitmap(), thumbnail, hue)
    }

    /**
     * The centred part of [cover] that the screen shows, each block of pixels averaged into one, so no single bright
     * pixel decides a thumbnail pixel. One row is read at a time: the full picture is never copied.
     */
    private fun thumbnailPixels(cover: Bitmap): IntArray {
        val wide = cover.width.toLong() * screenHeight > cover.height.toLong() * screenWidth
        val cropWidth = if (wide) (cover.height.toLong() * screenWidth / screenHeight).toInt() else cover.width
        val cropHeight = if (wide) cover.height else (cover.width.toLong() * screenHeight / screenWidth).toInt()
        val left = (cover.width - cropWidth) / 2
        val top = (cover.height - cropHeight) / 2
        val width = THUMBNAIL_WIDTH
        val height = thumbnailHeight()
        val sums = IntArray(width * height * 3)
        val counts = IntArray(width * height)
        val row = IntArray(cropWidth)
        for (y in 0 until cropHeight) {
            cover.getPixels(row, 0, cropWidth, left, top + y, cropWidth, 1)
            val base = y * height / cropHeight * width
            for (x in 0 until cropWidth) {
                val cell = base + x * width / cropWidth
                val pixel = row[x]
                sums[cell * 3] += pixel shr 16 and CHANNEL
                sums[cell * 3 + 1] += pixel shr 8 and CHANNEL
                sums[cell * 3 + 2] += pixel and CHANNEL
                counts[cell]++
            }
        }
        return IntArray(width * height) { cell ->
            val n = counts[cell].coerceAtLeast(1)
            OPAQUE or (sums[cell * 3] / n shl 16) or (sums[cell * 3 + 1] / n shl 8) or (sums[cell * 3 + 2] / n)
        }
    }

    private fun thumbnailHeight(): Int = (THUMBNAIL_WIDTH * screenHeight / screenWidth).coerceAtLeast(1)

    /** The software bitmap, upright and with the dim painted in. */
    private fun decodeCover(file: File): Bitmap? =
        try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, options)
            val orientation = PhotoOrientation.of(file)
            val width = if (orientation.sideways) options.outHeight else options.outWidth
            val height = if (orientation.sideways) options.outWidth else options.outHeight
            if (width <= 0 || height <= 0) return null
            val sample = WallpaperSize.sampleSize(width, height, screenWidth, screenHeight)
            if (!WallpaperSize.accepted(width / sample, height / sample)) return null
            options.inJustDecodeBounds = false
            options.inSampleSize = sample
            WallpaperSize.coverScale(width / sample, height / sample, screenWidth, screenHeight)?.let { (density, target) ->
                options.inScaled = true
                options.inDensity = density
                options.inTargetDensity = target
            }
            options.inPreferredConfig = if (trueColor) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
            // A picture with an Adobe RGB or Display P3 profile otherwise keeps it, and the GPU converts the whole screen
            // every frame (about 90% late frames on a Mali MiTV-MOOQ1, Android 10).
            options.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
            options.inMutable = dimColor != 0
            BitmapFactory
                .decodeFile(file.path, options)
                ?.also { if (dimColor != 0) Canvas(it).drawColor(dimColor) }
                ?.let(orientation::upright)
        } catch (e: Exception) {
            Log.w(TAG, "cannot decode ${file.name}: $e")
            null
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "no memory to decode ${file.name}: $e")
            null
        }
}
