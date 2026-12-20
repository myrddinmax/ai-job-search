package com.anahi.app.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

object Images {
    /** Archivo temporal para la cámara (expuesto por FileProvider). */
    fun newCaptureUri(ctx: Context): Uri {
        val dir = File(ctx.cacheDir, "captures").apply { mkdirs() }
        val f = File(dir, "cap_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    }

    /** Decodifica, corrige la rotación EXIF y reduce al lado máximo indicado. */
    suspend fun load(ctx: Context, uri: Uri, maxSide: Int = 1280): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val bmp = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return@runCatching null
            val rot = ctx.contentResolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f
                }
            } ?: 0f
            val scale = minOf(1f, maxSide.toFloat() / maxOf(bmp.width, bmp.height))
            if (rot == 0f && scale == 1f) bmp
            else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot); postScale(scale, scale) }, true)
        }.getOrNull()
    }

    fun toDataUrl(b: Bitmap, quality: Int = 80): String {
        val out = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    /** Guarda una foto de progreso en el almacenamiento privado de la app. */
    suspend fun saveProgressPhoto(ctx: Context, b: Bitmap): String = withContext(Dispatchers.IO) {
        val dir = File(ctx.filesDir, "photos").apply { mkdirs() }
        val name = "progreso_${System.currentTimeMillis()}.jpg"
        File(dir, name).outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        name
    }

    fun photoFile(ctx: Context, name: String) = File(File(ctx.filesDir, "photos"), name)
}
