package dev.niltsiar.tvhome.data.wallpaper

import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File

/** How far clockwise a photo's pixels must turn to stand upright: BitmapFactory ignores the orientation a camera writes. */
@JvmInline
internal value class PhotoOrientation(
    private val degrees: Int,
) {
    /** The photo's width on screen is the height of its pixels. */
    val sideways: Boolean get() = degrees % 180 != 0

    /** [bitmap] upright; a turned one is a new bitmap, and the old one is recycled. */
    fun upright(bitmap: Bitmap): Bitmap {
        if (degrees == 0) return bitmap
        val turn = Matrix().apply { setRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, turn, false).also { bitmap.recycle() }
    }

    companion object {
        /** The orientation [file] is tagged with, none for a file without a tag. */
        fun of(file: File): PhotoOrientation {
            val tag =
                try {
                    ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                } catch (e: Exception) {
                    // A picture whose tags cannot be read still shows, as it is stored.
                    ExifInterface.ORIENTATION_NORMAL
                }
            return PhotoOrientation(
                when (tag) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                },
            )
        }
    }
}
