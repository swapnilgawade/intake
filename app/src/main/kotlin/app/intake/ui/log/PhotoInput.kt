package app.intake.ui.log

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Camera capture target and photo shrinking for plate photos. Nothing is kept after logging. */
object PhotoInput {
    /** Claude reads images up to about this long edge without resizing them itself. */
    private const val MAX_EDGE = 1568

    private fun dir(context: Context) = File(context.cacheDir, "photos").apply { mkdirs() }

    /** A fresh file in the cache that the camera app can write to. */
    fun newCaptureUri(context: Context): Uri {
        dir(context).listFiles()?.forEach { it.delete() }
        val file = File(dir(context), "plate-${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(context, "${context.packageName}.photos", file)
    }

    fun clear(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
    }

    /** Decodes [uri] (EXIF rotation applied), shrinks it and returns JPEG bytes. */
    suspend fun loadJpeg(context: Context, uri: Uri): ByteArray = withContext(Dispatchers.IO) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            val scale = MAX_EDGE.toDouble() / max(w, h)
            if (scale < 1.0) decoder.setTargetSize((w * scale).toInt(), (h * scale).toInt())
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            bitmap.recycle()
            out.toByteArray()
        }
    }
}
