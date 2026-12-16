package dev.continoid.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.util.Base64
import java.io.ByteArrayOutputStream

/** Encode a small square thumbnail without copying the original into a second full-size bitmap. */
internal fun smallPhonePhoto(source: Bitmap, edge: Int, maxBase64: Int): String? = runCatching {
    val thumbnail = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
    try {
        val side = minOf(source.width, source.height)
        val left = (source.width - side) / 2
        val top = (source.height - side) / 2
        Canvas(thumbnail).drawBitmap(source, Rect(left, top, left + side, top + side),
            Rect(0, 0, edge, edge), Paint(Paint.FILTER_BITMAP_FLAG))
        for (quality in listOf(60, 35, 20)) {
            val bytes = ByteArrayOutputStream()
            if (!thumbnail.compress(Bitmap.CompressFormat.JPEG, quality, bytes)) return null
            val photo = Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
            if (photo.length <= maxBase64) return photo
        }
        null
    } finally {
        thumbnail.recycle()
    }
}.getOrNull()


internal fun smallPhonePhoto(source: Drawable, edge: Int, maxBase64: Int): String? {
    val bitmap = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
    return try {
        source.setBounds(0, 0, edge, edge)
        source.draw(Canvas(bitmap))
        smallPhonePhoto(bitmap, edge, maxBase64)
    } finally { bitmap.recycle() }
}
