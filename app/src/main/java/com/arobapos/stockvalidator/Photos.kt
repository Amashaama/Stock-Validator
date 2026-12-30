package com.arobapos.stockvalidator

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Product photos taken with the phone camera. Only the file name is stored in the database. */
object Photos {
    private const val MAX_SIDE = 1280

    fun dir(ctx: Context): File = File(ctx.filesDir, "photos").apply { mkdirs() }

    fun file(ctx: Context, name: String): File = File(dir(ctx), name)

    /** A new empty file for the camera to write into. */
    fun newFile(ctx: Context, slot: String): File = File(dir(ctx), "p_${System.currentTimeMillis()}_$slot.jpg")

    private fun exifRotation(file: File): Float = runCatching {
        when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    }.getOrDefault(0f)

    /** Shrinks the camera picture to about 1280 px, applies its rotation and saves atomically via temp file. */
    fun shrink(file: File) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return
        val rotation = exifRotation(file)
        val out = if (rotation != 0f) {
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation) }, true)
        } else bmp
        val tmp = File(file.parentFile, file.name + ".tmp")
        try {
            val ok = tmp.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            if (ok && tmp.length() > 0) {
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            } else {
                tmp.delete()
            }
        } catch (_: Exception) {
            tmp.delete()
        } finally {
            if (out !== bmp) out.recycle()
            bmp.recycle()
        }
    }

    /** Decodes a small, properly rotated version for showing on screen. */
    fun thumbnail(file: File, maxSide: Int = 480): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val rotation = exifRotation(file)
        if (rotation == 0f) return bmp
        val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation) }, true)
        if (rotated !== bmp) bmp.recycle()
        return rotated
    }
}

/** Shows a photo another phone took, fetched from the POS server (with the staff login) and kept in the app's cache. */
@Composable
fun RemotePhoto(barcode: String, slot: String, modifier: Modifier = Modifier.fillMaxSize()) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(null, barcode, slot) {
        value = null
        value = withContext(Dispatchers.IO) { runCatching { SyncClient(ctx).downloadPhoto(barcode, slot)?.let { Photos.thumbnail(it) } }.getOrNull() }
    }
    bmp?.let { Image(it.asImageBitmap(), contentDescription = "Product photo", contentScale = ContentScale.Crop, modifier = modifier) }
}

/** Shows a photo saved in the app's photo folder; shows nothing while loading or if the file is missing. */
@Composable
fun LocalPhoto(name: String, modifier: Modifier = Modifier.fillMaxSize()) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(null, name) {
        value = null
        value = withContext(Dispatchers.IO) { Photos.thumbnail(Photos.file(ctx, name)) }
    }
    bmp?.let { Image(it.asImageBitmap(), contentDescription = "Product photo", contentScale = ContentScale.Crop, modifier = modifier) }
}
